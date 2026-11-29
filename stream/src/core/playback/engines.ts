/**
 * Engine adapters. Only the engine a source actually needs is downloaded:
 * hls.js (~150 KB gz) for HLS where MSE exists, dash.js for DASH, and nothing at
 * all for progressive files or Safari's native HLS.
 */
import type { StreamCandidate } from '../types';
import type { NetworkMonitor } from '../net/monitor';
import { bufferPlan, deviceProfile, startLevelIndex } from './policy';
import { Governor, type ProfileParams } from './profiles';
import { codecFamily, decodeInfo, renditionUsable, markCodecBad } from './capabilities';

export interface Level {
  index: number;
  height?: number;
  bitrate: number;
  label: string;
}

export interface AudioTrackInfo {
  index: number;
  label: string;
  lang?: string;
}

export type FatalHandler = (reason: string) => void;

export interface Engine {
  readonly kind: 'hls.js' | 'dash.js' | 'native';
  load(c: StreamCandidate, startAt: number): Promise<void>;
  destroy(): void;
  levels(): Level[];
  /** -1 = automatic */
  setLevel(i: number): void;
  currentLevel(): number;
  autoLevel(): boolean;
  audioTracks(): AudioTrackInfo[];
  setAudioTrack(i: number): void;
  currentAudioTrack(): number;
  /** Re-start loading after a network interruption. */
  resumeLoading(): void;
  capHeight(h?: number): void;
  /** Called once a second by the controller with fresh measurements. */
  tick?(a: { estimateBps: number; bufferSec: number }): void;
}

export interface EngineDeps {
  video: HTMLVideoElement;
  monitor: NetworkMonitor;
  /** Current quality profile (re-evaluated as the network changes). */
  profile: () => ProfileParams;
  /** Bytes of media actually downloaded (for data-usage accounting). */
  onBytes?: (n: number) => void;
  onFatal: FatalHandler;
  onLevels: () => void;
  log: (msg: string) => void;
  /** Non-fatal segment failure (the engine is still retrying). */
  onSoftError?: (detail: string) => void;
}

export function hasMSE(): boolean {
  return typeof window !== 'undefined' && !!((window as any).ManagedMediaSource || (window as any).MediaSource);
}

export function nativeHls(video: HTMLVideoElement): boolean {
  return !!video.canPlayType('application/vnd.apple.mpegurl');
}

function levelLabel(height: number | undefined, bitrate: number) {
  return height ? `${height}p` : `${Math.round(bitrate / 1000)} kb/s`;
}

// ---------------- hls.js ----------------

export class HlsEngine implements Engine {
  readonly kind = 'hls.js' as const;
  private hls: any = null;
  private networkRetries = 0;
  private mediaRecoveries = 0;
  private governor = new Governor();
  private manual = false;

  constructor(private d: EngineDeps) {}

  async load(c: StreamCandidate, startAt: number) {
    const { default: Hls } = await import('hls.js');
    const net = this.d.monitor.snapshot();
    const profile = this.d.profile();
    const plan = bufferPlan(net, deviceProfile(), profile);
    const headers = c.headers || {};
    const retry = (n: number) => ({ maxNumRetry: n, retryDelayMs: 500, maxRetryDelayMs: 8000, backoff: 'exponential' as const });
    const policy = (ttfb: number, load: number, n: number) => ({
      default: { maxTimeToFirstByteMs: ttfb, maxLoadTimeMs: load, timeoutRetry: retry(n), errorRetry: retry(n) },
    });
    const hls = new Hls({
      enableWorker: true, // transmux off the main thread: keeps UI responsive on weak CPUs
      lowLatencyMode: false,
      startPosition: startAt > 0 ? startAt : -1,
      // Start loading only after unusable renditions (codec/decoder) are removed.
      autoStartLoad: false,
      // Judge renditions by the bitrate segments actually have, not the (often
      // inflated) declared BANDWIDTH: lets VBR streams use a higher rung safely.
      abrMaxWithRealBitrate: true,
      capLevelToPlayerSize: true, // never fetch 1080p for a 360px-wide phone player
      capLevelOnFPSDrop: true, // drop rendition if the device cannot decode it in time
      abrEwmaDefaultEstimate: net.bandwidthBps || 500_000,
      abrBandWidthFactor: plan.bwFactor,
      abrBandWidthUpFactor: plan.bwUpFactor,
      maxBufferLength: plan.forwardSec,
      maxMaxBufferLength: plan.maxForwardSec,
      maxBufferSize: plan.maxBytes,
      backBufferLength: plan.backSec,
      testBandwidth: !net.bandwidthBps,
      startFragPrefetch: true,
      fragLoadPolicy: policy(plan.ttfbTimeoutMs, plan.loadTimeoutMs, 6),
      playlistLoadPolicy: policy(plan.ttfbTimeoutMs, 15_000, 4),
      manifestLoadPolicy: policy(plan.ttfbTimeoutMs, 15_000, 3),
      keyLoadPolicy: policy(plan.ttfbTimeoutMs, 15_000, 3),
      xhrSetup: (xhr: XMLHttpRequest) => {
        for (const [k, v] of Object.entries(headers)) xhr.setRequestHeader(k, v);
      },
      fetchSetup: (ctx: any, init: RequestInit) => {
        init.headers = { ...(init.headers as any), ...headers };
        return new Request(ctx.url, init);
      },
    });
    this.hls = hls;

    hls.on(Hls.Events.FRAG_LOADED, (_: unknown, data: any) => {
      const st = data.frag?.stats || data.stats;
      if (!st?.loading) return;
      const body = st.loading.end - st.loading.first;
      this.d.monitor.addTransfer(st.total || st.loaded, Math.max(1, body), st.loading.first - st.loading.start);
      this.d.onBytes?.(st.total || st.loaded || 0);
      this.networkRetries = 0;
    });
    hls.on(Hls.Events.MANIFEST_PARSED, async () => {
      await this.pruneLevels(hls);
      const p = this.d.profile();
      const ladder = hls.levels.map((l: any) => ({ bandwidth: l.bitrate, height: l.height }));
      const idx = startLevelIndex(ladder, this.d.monitor.snapshot(), p.maxHeight, p.maxBitrate);
      if (idx >= 0) hls.startLevel = idx;
      this.governor = new Governor();
      this.tick({ estimateBps: this.d.monitor.snapshot().bandwidthBps, bufferSec: 0 });
      this.d.log(`HLS: ${hls.levels.length} renditions, starting at ${ladder[idx] ? levelLabel(ladder[idx].height, ladder[idx].bandwidth) : 'auto'} (profile ${p.name})`);
      hls.startLoad(startAt > 0 ? startAt : -1);
      this.d.onLevels();
    });
    hls.on(Hls.Events.LEVEL_SWITCHED, (_: unknown, data: any) => {
      const l = hls.levels[data.level];
      if (l) this.d.log(`Quality → ${levelLabel(l.height, l.bitrate)}`);
      this.d.onLevels();
    });
    hls.on(Hls.Events.AUDIO_TRACKS_UPDATED, () => this.d.onLevels());
    hls.on(Hls.Events.ERROR, (_: unknown, data: any) => {
      if (data.details === 'fragLoadError' || data.details === 'fragLoadTimeOut' || data.details === 'levelLoadError') {
        this.d.monitor.addFailure();
        if (!data.fatal) this.d.onSoftError?.(`${data.details}${data.response?.code ? ` HTTP ${data.response.code}` : ''}`);
      }
      if (!data.fatal) return;
      if (data.type === Hls.ErrorTypes.NETWORK_ERROR) {
        if (this.networkRetries++ < 3) {
          this.d.log(`Network error (${data.details}); retrying ${this.networkRetries}/3`);
          setTimeout(() => this.hls?.startLoad(), 1000 * 2 ** this.networkRetries);
          return;
        }
        this.d.onFatal(`network: ${data.details}`);
      } else if (data.type === Hls.ErrorTypes.MEDIA_ERROR) {
        if (this.mediaRecoveries++ === 0) {
          this.d.log('Media error; recovering decoder');
          hls.recoverMediaError();
        } else if (this.mediaRecoveries === 2) {
          hls.swapAudioCodec();
          hls.recoverMediaError();
        } else {
          // Remember that this codec failed on this device so it is avoided next time.
          const lv = hls.levels[hls.currentLevel];
          if (lv?.videoCodec) markCodecBad(codecFamily(lv.videoCodec), data.details);
          this.d.onFatal(`media: ${data.details}`);
        }
      } else {
        this.d.onFatal(`${data.type}: ${data.details}`);
      }
    });

    await new Promise<void>((resolve, reject) => {
      const onParsed = () => {
        cleanup();
        resolve();
      };
      const onErr = (_: unknown, data: any) => {
        if (data.fatal) {
          cleanup();
          reject(new Error(data.details));
        }
      };
      const cleanup = () => {
        hls.off(Hls.Events.MANIFEST_PARSED, onParsed);
        hls.off(Hls.Events.ERROR, onErr);
      };
      hls.on(Hls.Events.MANIFEST_PARSED, onParsed);
      hls.on(Hls.Events.ERROR, onErr);
      hls.attachMedia(this.d.video);
      hls.loadSource(c.url);
    });
  }

  /** Drop renditions the device cannot decode smoothly (or only in software on low-end hardware). */
  private async pruneLevels(hls: any) {
    const levels: any[] = hls.levels || [];
    if (levels.length < 2) return;
    const lowEnd = deviceProfile().lowEnd;
    const infos = await Promise.all(levels.map((l) => decodeInfo(l.videoCodec || l.codecSet, l.width || 1280, l.height || 720, l.bitrate, l.frameRate || 30)));
    const hasH264 = levels.some((l, i) => codecFamily(l.videoCodec) === 'h264' && infos[i].supported && infos[i].smooth);
    const drop: number[] = [];
    levels.forEach((l, i) => {
      if (!renditionUsable(infos[i], codecFamily(l.videoCodec), lowEnd, hasH264)) drop.push(i);
    });
    if (drop.length && drop.length < levels.length && typeof hls.removeLevel === 'function') {
      for (const i of drop.reverse()) {
        this.d.log(`Skipping ${levelLabel(levels[i].height, levels[i].bitrate)} ${levels[i].videoCodec || ''}: not smoothly decodable here`);
        hls.removeLevel(i);
      }
    }
  }

  /** Sustainable-bitrate governor: caps what hls.js's ABR may pick, with hysteresis. */
  tick(a: { estimateBps: number; bufferSec: number }) {
    const hls = this.hls;
    if (!hls?.levels?.length || this.manual) return;
    const ladder = hls.levels.map((l: any) => ({ bitrate: l.realBitrate || l.bitrate, height: l.height }));
    const before = this.governor.current;
    const cap = this.governor.update({ ladder, estimateBps: a.estimateBps, bufferSec: a.bufferSec, profile: this.d.profile() });
    if (cap >= 0 && hls.autoLevelCapping !== cap) {
      hls.autoLevelCapping = cap;
      if (before >= 0 && cap !== before) this.d.log(`Bitrate cap → ${levelLabel(ladder[cap].height, ladder[cap].bitrate)} (estimate ${(a.estimateBps / 1e6).toFixed(2)} Mb/s, buffer ${a.bufferSec.toFixed(0)}s)`);
    }
  }

  destroy() {
    this.hls?.destroy();
    this.hls = null;
  }
  levels(): Level[] {
    return (this.hls?.levels || []).map((l: any, index: number) => ({ index, height: l.height, bitrate: l.bitrate, label: levelLabel(l.height, l.bitrate) }));
  }
  setLevel(i: number) {
    if (!this.hls) return;
    this.manual = i >= 0;
    if (i >= 0) this.hls.autoLevelCapping = -1;
    // currentLevel flushes the buffer for an immediate switch; nextLevel would wait.
    this.hls.currentLevel = i;
  }
  currentLevel() {
    return this.hls?.currentLevel ?? -1;
  }
  autoLevel() {
    return this.hls?.autoLevelEnabled ?? true;
  }
  audioTracks(): AudioTrackInfo[] {
    return (this.hls?.audioTracks || []).map((t: any, index: number) => ({ index, label: t.name || t.lang || `Track ${index + 1}`, lang: t.lang }));
  }
  setAudioTrack(i: number) {
    if (this.hls) this.hls.audioTrack = i;
  }
  currentAudioTrack() {
    return this.hls?.audioTrack ?? -1;
  }
  resumeLoading() {
    this.networkRetries = 0;
    this.hls?.startLoad(this.d.video.currentTime);
  }
  /** Profile changed: restart the governor so the new caps apply immediately. */
  capHeight() {
    if (!this.hls) return;
    this.governor = new Governor();
    this.tick({ estimateBps: this.d.monitor.snapshot().bandwidthBps, bufferSec: 30 });
  }
}

// ---------------- dash.js ----------------

export class DashEngine implements Engine {
  readonly kind = 'dash.js' as const;
  private player: any = null;
  constructor(private d: EngineDeps) {}

  async load(c: StreamCandidate, startAt: number) {
    const dashjs: any = await import('dashjs');
    const plan = bufferPlan(this.d.monitor.snapshot(), deviceProfile(), this.d.profile());
    const p = (dashjs.MediaPlayer || dashjs.default.MediaPlayer)().create();
    this.player = p;
    p.updateSettings({
      streaming: {
        buffer: { bufferTimeAtTopQuality: plan.forwardSec, bufferTimeAtTopQualityLongForm: plan.maxForwardSec, stableBufferTime: Math.min(20, plan.forwardSec), bufferToKeep: plan.backSec },
        abr: {
          limitBitrateByPortal: true,
          usePixelRatioInLimitBitrateByPortal: false,
          autoSwitchBitrate: { video: true, audio: true },
          maxBitrate: { video: this.d.profile().maxBitrate ? Math.round((this.d.profile().maxBitrate! * 1.15) / 1000) : -1 },
          bandwidthSafetyFactor: this.d.profile().safety,
        },
        retryAttempts: { MediaSegment: 5, InitializationSegment: 4, MPD: 3 },
      },
    });
    if (c.headers && Object.keys(c.headers).length) {
      p.extend(
        'RequestModifier',
        () => ({
          modifyRequestHeader: (xhr: XMLHttpRequest) => {
            for (const [k, v] of Object.entries(c.headers!)) xhr.setRequestHeader(k, v);
            return xhr;
          },
          modifyRequestURL: (u: string) => u,
        }),
        true,
      );
    }
    p.on(dashjs.MediaPlayer.events.FRAGMENT_LOADING_COMPLETED, (e: any) => {
      const r = e.request;
      if (r?.bytesLoaded && r.requestStartDate && r.requestEndDate) {
        const first = r.firstByteDate ? r.firstByteDate.getTime() : r.requestStartDate.getTime();
        this.d.monitor.addTransfer(r.bytesLoaded, Math.max(1, r.requestEndDate.getTime() - first), first - r.requestStartDate.getTime());
        this.d.onBytes?.(r.bytesLoaded);
      }
    });
    p.on(dashjs.MediaPlayer.events.QUALITY_CHANGE_RENDERED, () => this.d.onLevels());
    p.on(dashjs.MediaPlayer.events.ERROR, (e: any) => this.d.onFatal(`dash: ${e.error?.message || e.error?.code || 'error'}`));
    await new Promise<void>((resolve, reject) => {
      p.on(dashjs.MediaPlayer.events.STREAM_INITIALIZED, () => {
        this.d.onLevels();
        resolve();
      });
      p.on(dashjs.MediaPlayer.events.ERROR, (e: any) => reject(new Error(e.error?.message || 'DASH error')));
      p.initialize(this.d.video, c.url, false, startAt > 0 ? startAt : undefined);
    });
  }
  destroy() {
    try {
      this.player?.reset();
    } catch {
      /* ignore */
    }
    this.player = null;
  }
  levels(): Level[] {
    const list = this.player?.getBitrateInfoListFor?.('video') || [];
    return list.map((b: any) => ({ index: b.qualityIndex, height: b.height, bitrate: b.bitrate, label: levelLabel(b.height, b.bitrate) }));
  }
  setLevel(i: number) {
    if (!this.player) return;
    const auto = i < 0;
    this.player.updateSettings({ streaming: { abr: { autoSwitchBitrate: { video: auto } } } });
    if (!auto) this.player.setQualityFor('video', i, true);
  }
  currentLevel() {
    return this.player?.getQualityFor?.('video') ?? -1;
  }
  autoLevel() {
    return this.player?.getSettings?.().streaming.abr.autoSwitchBitrate.video ?? true;
  }
  audioTracks(): AudioTrackInfo[] {
    return (this.player?.getTracksFor?.('audio') || []).map((t: any, index: number) => ({ index, label: t.labels?.[0]?.text || t.lang || `Track ${index + 1}`, lang: t.lang }));
  }
  setAudioTrack(i: number) {
    const t = this.player?.getTracksFor?.('audio')?.[i];
    if (t) this.player.setCurrentTrack(t);
  }
  currentAudioTrack() {
    const cur = this.player?.getCurrentTrackFor?.('audio');
    return cur ? (this.player.getTracksFor('audio') as any[]).indexOf(cur) : -1;
  }
  resumeLoading() {
    /* dash.js retries segment loads on its own */
  }
  capHeight(h?: number) {
    if (!this.player) return;
    // dash.js caps by bitrate, not height: find the richest representation within the cap.
    const list: any[] = this.player.getBitrateInfoListFor?.('video') || [];
    const within = list.filter((b) => !h || !b.height || b.height <= h);
    const maxKbps = h && within.length ? Math.max(...within.map((b) => b.bitrate)) / 1000 : -1;
    this.player.updateSettings({ streaming: { abr: { maxBitrate: { video: maxKbps } } } });
  }
}

// ---------------- native ----------------

export class NativeEngine implements Engine {
  readonly kind = 'native' as const;
  private onError: (() => void) | null = null;
  constructor(private d: EngineDeps) {}

  async load(c: StreamCandidate, startAt: number) {
    const v = this.d.video;
    v.preload = 'auto';
    v.src = c.url;
    this.onError = () => {
      const code = v.error?.code;
      // 2 = network, 3 = decode, 4 = src not supported
      this.d.onFatal(code === 2 ? 'network: media download failed' : code === 3 ? 'media: decode error' : `media error ${code ?? '?'}`);
    };
    v.addEventListener('error', this.onError);
    await new Promise<void>((resolve, reject) => {
      const ok = () => {
        cleanup();
        if (startAt > 0) v.currentTime = startAt;
        resolve();
      };
      const bad = () => {
        cleanup();
        reject(new Error(`Cannot load (${v.error?.message || v.error?.code || 'error'})`));
      };
      const cleanup = () => {
        v.removeEventListener('loadedmetadata', ok);
        v.removeEventListener('error', bad);
      };
      v.addEventListener('loadedmetadata', ok);
      v.addEventListener('error', bad);
      v.load();
    });
  }
  destroy() {
    const v = this.d.video;
    if (this.onError) v.removeEventListener('error', this.onError);
    v.removeAttribute('src');
    v.load();
  }
  levels(): Level[] {
    return [];
  }
  setLevel() {}
  currentLevel() {
    return -1;
  }
  autoLevel() {
    return true;
  }
  audioTracks(): AudioTrackInfo[] {
    const at = (this.d.video as any).audioTracks;
    if (!at) return [];
    return Array.from({ length: at.length }, (_, i) => ({ index: i, label: at[i].label || at[i].language || `Track ${i + 1}`, lang: at[i].language }));
  }
  setAudioTrack(i: number) {
    const at = (this.d.video as any).audioTracks;
    if (!at) return;
    for (let k = 0; k < at.length; k++) at[k].enabled = k === i;
  }
  currentAudioTrack() {
    const at = (this.d.video as any).audioTracks;
    if (!at) return -1;
    for (let k = 0; k < at.length; k++) if (at[k].enabled) return k;
    return -1;
  }
  resumeLoading() {
    const v = this.d.video;
    const t = v.currentTime;
    const playing = !v.paused;
    v.load();
    v.addEventListener(
      'loadedmetadata',
      () => {
        v.currentTime = t;
        if (playing) v.play().catch(() => {});
      },
      { once: true },
    );
  }
  capHeight() {}
}

export function engineFor(c: StreamCandidate, d: EngineDeps): Engine {
  if (c.protocol === 'hls') return hasMSE() ? new HlsEngine(d) : nativeHls(d.video) ? new NativeEngine(d) : new HlsEngine(d);
  if (c.protocol === 'dash') return new DashEngine(d);
  return new NativeEngine(d);
}
