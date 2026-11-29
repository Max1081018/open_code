/**
 * PlaybackController: one <video>, any source.
 *
 * Responsibilities beyond "set src and play":
 *  - pick and lazily load the right engine,
 *  - watch buffer health once a second (stall detection, throughput sampling for
 *    progressive files, rendition switching for progressive ladders),
 *  - ride out offline periods and resume at the same position,
 *  - decide when a source is beyond saving and ask for failover — with the
 *    current position, so the next source starts where this one stopped,
 *  - feed real outcomes (startup time, stalls, failures) back into source stats.
 */
import type { StreamCandidate } from '../types';
import { networkMonitor, type NetworkMonitor } from '../net/monitor';
import { recordOutcome } from '../sources/stats';
import { engineFor, type Engine, type Level, type AudioTrackInfo } from './engines';
import { progressiveAdvice, progressiveStartIndex } from './policy';
import { resolveProfile, type ProfileName, type ProfileParams } from './profiles';

export type PlayerPhase = 'idle' | 'loading' | 'playing' | 'paused' | 'buffering' | 'offline' | 'error' | 'ended';

export interface PlayerStats {
  phase: PlayerPhase;
  engine?: string;
  source?: string;
  rendition?: string;
  bufferAheadSec: number;
  stalls: number;
  stallSeconds: number;
  startupMs?: number;
  droppedFrames?: number;
  totalFrames?: number;
  bandwidthBps: number;
  stability: number;
  /** Media bytes downloaded for the current title (all sources). */
  bytes: number;
  /** Average media bitrate actually consumed while playing, bits/s. */
  avgBitrate: number;
  profile: string;
  log: string[];
}

export interface ControllerEvents {
  onPhase?: (p: PlayerPhase) => void;
  onStats?: (s: PlayerStats) => void;
  onTracks?: () => void;
  /** The current source cannot continue; position is where to resume. */
  onFailover?: (reason: string, position: number) => void;
  onEnded?: () => void;
  onAutoplayMuted?: () => void;
}

export interface ControllerOpts {
  monitor?: NetworkMonitor;
  /** Quality profile; 'auto' adapts to the measured connection. */
  profile?: ProfileName;
  /** Continuous stall long enough to give up on a source, ms. */
  stallTimeoutMs?: number;
  /** Whether another verified source exists; enables early, pre-emptive failover. */
  hasAlternative?: () => boolean;
}

export class PlaybackController {
  private engine: Engine | null = null;
  private candidate: StreamCandidate | null = null;
  private ladderIndex = 0; // progressive renditions
  private phase: PlayerPhase = 'idle';
  private monitor: NetworkMonitor;
  private tick: ReturnType<typeof setInterval> | null = null;
  private stallStart = 0;
  private stallTimes: number[] = [];
  private softErrors: { t: number; detail: string }[] = [];
  private stalls = 0;
  private stallSeconds = 0;
  private loadStartedAt = 0;
  private startupMs?: number;
  private watchSecs = 0;
  private lastSwitch = 0;
  private lastBuffered = { t: 0, end: 0 };
  private logLines: string[] = [];
  private loadToken = 0;
  private failedOver = false;
  private ac = new AbortController();
  private bytes = 0;
  private bytesSecs = 0;
  private retargetDown = 0;
  private retargetUpSince = 0;

  /** Current profile parameters (re-resolved, so 'auto' follows the network). */
  profile(): ProfileParams {
    return resolveProfile(this.opts.profile ?? 'auto', this.monitor.snapshot());
  }

  constructor(
    readonly video: HTMLVideoElement,
    private ev: ControllerEvents = {},
    private opts: ControllerOpts = {},
  ) {
    this.monitor = opts.monitor ?? networkMonitor;
    const sig = { signal: this.ac.signal };
    video.addEventListener('waiting', () => this.onWaiting(), sig);
    video.addEventListener('playing', () => this.onPlaying(), sig);
    video.addEventListener('pause', () => !video.ended && this.setPhase(this.phase === 'buffering' ? 'buffering' : 'paused'), sig);
    video.addEventListener('ended', () => {
      this.setPhase('ended');
      this.ev.onEnded?.();
    }, sig);
    video.addEventListener('seeking', () => (this.stallStart = 0), sig);
    if (typeof window !== 'undefined') {
      window.addEventListener('offline', () => this.setPhase('offline'), sig);
      window.addEventListener('online', () => this.onOnline(), sig);
    }
  }

  log(msg: string) {
    const line = `${new Date().toLocaleTimeString()} ${msg}`;
    this.logLines = [...this.logLines.slice(-40), line];
  }

  get current() {
    return this.candidate;
  }

  /** The progressive rendition actually playing (may differ from the candidate). */
  private playing(): StreamCandidate | null {
    const c = this.candidate;
    if (!c) return null;
    return c.variants?.length ? c.variants[this.ladderIndex] ?? c : c;
  }

  async load(c: StreamCandidate, startAt = 0, autoplay = true): Promise<void> {
    const token = ++this.loadToken;
    this.teardownEngine();
    this.candidate = c;
    this.failedOver = false;
    this.stallStart = 0;
    this.stallTimes = [];
    this.softErrors = [];
    this.loadStartedAt = performance.now();
    this.startupMs = undefined;
    this.setPhase('loading');
    let target = c;
    if (c.protocol === 'progressive' && c.variants && c.variants.length > 1) {
      const net = this.monitor.snapshot();
      this.ladderIndex = progressiveStartIndex(
        c.variants.map((v) => v.bitrate || 0),
        net.bandwidthBps,
        c.variants.map((v) => v.height),
        this.profile().maxHeight,
      );
      target = c.variants[this.ladderIndex];
      this.log(`Progressive ladder: starting at ${target.label} for ~${(net.bandwidthBps / 1e6).toFixed(2)} Mb/s`);
    } else this.ladderIndex = 0;
    const engine = engineFor(target, {
      video: this.video,
      monitor: this.monitor,
      profile: () => this.profile(),
      onBytes: (n) => (this.bytes += n),
      onFatal: (r) => token === this.loadToken && this.fail(r),
      onLevels: () => this.ev.onTracks?.(),
      log: (m) => this.log(m),
      onSoftError: (detail) => token === this.loadToken && this.onSoftError(detail),
    });
    this.engine = engine;
    this.log(`Loading ${c.providerName}: ${target.label} via ${engine.kind}`);
    recordOutcome(c.providerId, c.url, { attempts: 1 });
    try {
      await engine.load(target, startAt);
    } catch (err) {
      if (token !== this.loadToken) return;
      this.fail(`load: ${err instanceof Error ? err.message : err}`);
      return;
    }
    if (token !== this.loadToken) return;
    this.startTick();
    this.ev.onTracks?.();
    if (autoplay) {
      this.video.play().catch((e) => {
        if (token !== this.loadToken) return;
        if (e?.name !== 'NotAllowedError') return this.log(`play() failed: ${e?.name || e}`);
        // Browsers block autoplay with sound without a recent tap. Start muted rather
        // than waiting: the picture is the slow part; unmuting is instant.
        this.log('Autoplay with sound blocked; starting muted');
        this.video.muted = true;
        this.video.play().then(
          () => this.ev.onAutoplayMuted?.(),
          () => this.setPhase('paused'),
        );
      });
    }
  }

  private teardownEngine() {
    if (this.tick) clearInterval(this.tick);
    this.tick = null;
    this.flushWatchStats();
    this.engine?.destroy();
    this.engine = null;
  }

  private setPhase(p: PlayerPhase) {
    if (this.phase === p) return;
    this.phase = p;
    this.ev.onPhase?.(p);
    this.emitStats();
  }

  private onWaiting() {
    if (this.video.seeking || this.phase === 'loading') {
      this.setPhase('buffering');
      return;
    }
    if (!this.stallStart) {
      this.stallStart = performance.now();
      this.stalls++;
      this.stallTimes.push(Date.now());
      this.log(`Stall #${this.stalls} at ${this.video.currentTime.toFixed(1)}s (buffer ${this.bufferAhead().toFixed(1)}s)`);
    }
    this.setPhase('buffering');
  }

  private onPlaying() {
    if (this.startupMs == null && this.candidate) {
      this.startupMs = performance.now() - this.loadStartedAt;
      this.log(`First frame after ${Math.round(this.startupMs)} ms`);
      recordOutcome(this.candidate.providerId, this.candidate.url, { successes: 1, startupMsTotal: this.startupMs });
    }
    if (this.stallStart) {
      const s = (performance.now() - this.stallStart) / 1000;
      this.stallSeconds += s;
      if (this.candidate) recordOutcome(this.candidate.providerId, this.candidate.url, { stalls: 1, stallSeconds: s });
      this.stallStart = 0;
    }
    this.setPhase('playing');
  }

  /**
   * The engine keeps retrying failed segments, which is right for a blip. But if
   * the source keeps failing and the buffer is draining, waiting for a stall only
   * guarantees one. Switch while there is still buffer — the new source starts at
   * the same position.
   */
  private onSoftError(detail: string) {
    this.softErrors = [...this.softErrors, { t: Date.now(), detail }];
    this.log(`Segment error: ${detail}`);
    this.checkFailing();
  }

  /** Runs on every error AND every tick: engines back off between retries for many
   *  seconds, so waiting for the next error event can let the buffer run dry. */
  private checkFailing() {
    const now = Date.now();
    this.softErrors = this.softErrors.filter((e) => now - e.t < 30_000);
    const offline = typeof navigator !== 'undefined' && navigator.onLine === false;
    if (offline || this.softErrors.length < 3 || this.failedOver || !this.opts.hasAlternative?.()) return;
    if (this.bufferAhead() < 12) this.fail(`source keeps failing (${this.softErrors[this.softErrors.length - 1].detail})`);
  }

  private onOnline() {
    this.log('Back online: resuming downloads');
    this.engine?.resumeLoading();
    this.setPhase(this.video.paused ? 'paused' : 'buffering');
  }

  bufferAhead(): number {
    const v = this.video;
    const t = v.currentTime;
    for (let i = 0; i < v.buffered.length; i++) {
      if (v.buffered.start(i) <= t + 0.25 && v.buffered.end(i) >= t) return v.buffered.end(i) - t;
    }
    return 0;
  }

  private startTick() {
    if (this.tick) clearInterval(this.tick);
    this.lastBuffered = { t: performance.now(), end: 0 };
    this.tick = setInterval(() => this.onTick(), 1000);
  }

  private onTick() {
    const v = this.video;
    if (!v.paused && !this.stallStart && this.phase === 'playing') this.watchSecs += 1;
    const now = performance.now();
    const ahead = this.bufferAhead();
    const playing = this.playing();

    // Progressive throughput estimate from buffer growth (no segment events exist).
    if (playing && playing.protocol === 'progressive' && playing.bitrate) {
      const end = v.currentTime + ahead;
      const dt = (now - this.lastBuffered.t) / 1000;
      const grew = end - this.lastBuffered.end;
      // Only meaningful while the browser is actively filling a small buffer.
      if (this.lastBuffered.end > 0 && grew > 0 && grew < 120 && dt > 0.5 && ahead < 60 && !v.seeking) {
        const bytes = (grew * playing.bitrate) / 8;
        this.monitor.addTransfer(bytes, dt * 1000);
        this.bytes += bytes;
      }
      this.lastBuffered = { t: now, end };
      this.maybeSwitchProgressive(ahead);
    }

    if (!v.paused) this.bytesSecs += 1;
    if (this.softErrors.length) this.checkFailing();
    this.maybeRetarget(ahead);
    this.engine?.tick?.({ estimateBps: this.monitor.snapshot().bandwidthBps, bufferSec: ahead });

    // Stall watchdog.
    if (this.stallStart && !v.paused) {
      const stalledMs = now - this.stallStart;
      const offline = typeof navigator !== 'undefined' && navigator.onLine === false;
      const limit = this.opts.stallTimeoutMs ?? (this.monitor.snapshot().quality === 'very-poor' ? 25_000 : 15_000);
      if (offline) this.setPhase('offline');
      else if (stalledMs > limit) this.fail(`stalled for ${Math.round(stalledMs / 1000)}s`);
    }
    // Repeated stalls with nothing lower to fall back to: this source is not working.
    const recent = this.stallTimes.filter((t) => Date.now() - t < 90_000).length;
    const canGoLower = (playing?.protocol === 'progressive' && this.ladderIndex > 0) || (this.engine?.levels().length ?? 0) > 1;
    if (recent >= 5 && !canGoLower && !this.failedOver) this.fail(`${recent} stalls in 90s`);
    this.emitStats();
  }

  private recentStalls(windowMs = 60_000) {
    return this.stallTimes.filter((t) => Date.now() - t < windowMs).length;
  }

  private maybeSwitchProgressive(ahead: number) {
    const c = this.candidate;
    if (!c?.variants || c.variants.length < 2) return;
    const net = this.monitor.snapshot();
    const advice = progressiveAdvice({
      ladderBitrates: c.variants.map((v) => v.bitrate || 0),
      currentIndex: this.ladderIndex,
      bandwidthBps: net.bandwidthBps,
      stability: net.stability,
      recentStalls: this.recentStalls(),
      bufferAheadSec: ahead,
      secondsSinceSwitch: (Date.now() - this.lastSwitch) / 1000,
    });
    if (advice === 'stay') return;
    const nextIdx = this.ladderIndex + (advice === 'up' ? 1 : -1);
    const maxH = this.profile().maxHeight;
    if (advice === 'up' && maxH && (c.variants[nextIdx].height || 0) > maxH) return;
    this.switchProgressive(nextIdx, advice === 'up' ? 'connection improved' : 'stalling');
  }

  /**
   * Server-transcoded streams (one rendition) can't ABR inside the player, but the
   * server can re-encode. Step the transcode down quickly when the link can't carry
   * it (before the buffer runs out) and up slowly when it clearly can.
   */
  private maybeRetarget(ahead: number) {
    const c = this.candidate;
    if (!c?.retarget || !c.targetBitrate || this.video.paused || this.phase === 'loading') return;
    const p = this.profile();
    const net = this.monitor.snapshot();
    if (!net.bandwidthBps || net.samples < 3) return;
    const sustainable = net.bandwidthBps * p.safety;
    const since = (Date.now() - this.lastSwitch) / 1000;
    if (sustainable < c.targetBitrate * 0.85 && (ahead < 20 || this.recentStalls() > 0)) {
      if (++this.retargetDown >= 4 && since > 8) {
        const next = c.retarget(sustainable);
        if ((next.targetBitrate || 0) < c.targetBitrate) return this.retargetTo(next, `link ~${(net.bandwidthBps / 1e6).toFixed(2)} Mb/s can't sustain ${(c.targetBitrate / 1e6).toFixed(2)} Mb/s`);
      }
    } else this.retargetDown = 0;
    if (sustainable > c.targetBitrate * 1.8 && ahead > 20 && net.stability > 0.5 && this.recentStalls() === 0 && (!p.maxBitrate || c.targetBitrate < p.maxBitrate)) {
      if (!this.retargetUpSince) this.retargetUpSince = Date.now();
      if (Date.now() - this.retargetUpSince > p.upHoldSec * 2000 && since > 60) {
        const next = c.retarget(sustainable);
        if ((next.targetBitrate || 0) > c.targetBitrate) return this.retargetTo(next, 'connection improved');
      }
    } else this.retargetUpSince = 0;
  }

  private retargetTo(next: StreamCandidate, why: string) {
    this.retargetDown = 0;
    this.retargetUpSince = 0;
    this.lastSwitch = Date.now();
    this.log(`Re-encoding at ${((next.targetBitrate || 0) / 1e6).toFixed(2)} Mb/s (${why})`);
    void this.load(next, this.video.currentTime, !this.video.paused);
  }

  private switchProgressive(idx: number, why: string) {
    const c = this.candidate;
    if (!c?.variants?.[idx]) return;
    const t = this.video.currentTime;
    const wasPlaying = !this.video.paused;
    this.ladderIndex = idx;
    this.lastSwitch = Date.now();
    this.stallTimes = [];
    this.log(`Switching to ${c.variants[idx].label} (${why})`);
    const v = this.video;
    v.src = c.variants[idx].url;
    v.addEventListener(
      'loadedmetadata',
      () => {
        v.currentTime = t;
        if (wasPlaying) v.play().catch(() => {});
      },
      { once: true },
    );
    v.load();
    this.ev.onTracks?.();
  }

  private fail(reason: string) {
    if (this.failedOver) return;
    this.failedOver = true;
    const pos = this.video.currentTime || 0;
    this.log(`Source failed: ${reason}`);
    this.monitor.addFailure();
    if (this.candidate) recordOutcome(this.candidate.providerId, this.candidate.url, { failures: 1 });
    this.setPhase('error');
    this.ev.onFailover?.(reason, pos);
  }

  private flushWatchStats() {
    if (this.candidate && this.watchSecs > 0) recordOutcome(this.candidate.providerId, this.candidate.url, { watchSeconds: this.watchSecs });
    this.watchSecs = 0;
  }

  // ---- track / quality API for the UI ----

  levels(): Level[] {
    const c = this.candidate;
    if (c?.protocol === 'progressive' && c.variants && c.variants.length > 1)
      return c.variants.map((v, index) => ({ index, height: v.height, bitrate: v.bitrate || 0, label: v.label }));
    return this.engine?.levels() ?? [];
  }
  currentLevel(): number {
    const c = this.candidate;
    if (c?.protocol === 'progressive' && c.variants && c.variants.length > 1) return this.ladderIndex;
    return this.engine?.currentLevel() ?? -1;
  }
  isAutoLevel() {
    return this.engine?.autoLevel() ?? true;
  }
  setLevel(i: number) {
    const c = this.candidate;
    if (c?.protocol === 'progressive' && c.variants && c.variants.length > 1) {
      if (i >= 0 && i !== this.ladderIndex) this.switchProgressive(i, 'manual');
      return;
    }
    this.engine?.setLevel(i);
  }
  setProfile(name: ProfileName) {
    this.opts.profile = name;
    this.engine?.capHeight(this.profile().maxHeight);
    this.log(`Quality profile → ${name}`);
  }
  audioTracks(): AudioTrackInfo[] {
    return this.engine?.audioTracks() ?? [];
  }
  currentAudioTrack() {
    return this.engine?.currentAudioTrack() ?? -1;
  }
  setAudioTrack(i: number) {
    this.engine?.setAudioTrack(i);
  }

  stats(): PlayerStats {
    const q = (this.video as any).getVideoPlaybackQuality?.();
    const net = this.monitor.snapshot();
    const lv = this.levels()[this.currentLevel()];
    return {
      phase: this.phase,
      engine: this.engine?.kind,
      source: this.candidate ? `${this.candidate.providerName} · ${this.candidate.label}` : undefined,
      rendition: lv?.label ?? (this.video.videoHeight ? `${this.video.videoHeight}p` : undefined),
      bufferAheadSec: this.bufferAhead(),
      stalls: this.stalls,
      stallSeconds: this.stallSeconds + (this.stallStart ? (performance.now() - this.stallStart) / 1000 : 0),
      startupMs: this.startupMs,
      droppedFrames: q?.droppedVideoFrames,
      totalFrames: q?.totalVideoFrames,
      bandwidthBps: net.bandwidthBps,
      stability: net.stability,
      bytes: this.bytes,
      avgBitrate: this.bytesSecs ? (this.bytes * 8) / this.bytesSecs : 0,
      profile: this.profile().name,
      log: this.logLines,
    };
  }

  private emitStats() {
    this.ev.onStats?.(this.stats());
  }

  destroy() {
    this.loadToken++;
    this.teardownEngine();
    this.ac.abort();
  }
}
