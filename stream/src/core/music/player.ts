/**
 * Audio player: one <audio> element for the whole app, independent of the video
 * player. Queue, repeat, shuffle, speed, per-track resume for long recordings,
 * recently played, Media Session (lock-screen / notification controls, headset
 * buttons) and network-error recovery that resumes at the same position.
 *
 * A plain <audio> element keeps playing when the screen is off or the app is in
 * the background on Android Chrome / installed PWAs; Media Session gives the
 * system notification controls.
 */
import type { Track } from './types';
import { pickRendition, radioClick } from './providers';
import { activeProfile } from '../quality';
import { settings, played } from '../store/state';
import { readJson, writeJson } from '../store/kv';
import { downloadedUrl } from '../offline/downloads';

export type Repeat = 'off' | 'all' | 'one';

export interface PlayerState {
  queue: Track[];
  index: number;
  playing: boolean;
  buffering: boolean;
  position: number;
  duration: number;
  repeat: Repeat;
  shuffle: boolean;
  speed: number;
  error?: string;
  rendition?: string;
}

export { played };

type L = (s: PlayerState) => void;

class AudioPlayer {
  private el: HTMLAudioElement | null = null;
  private hls: any = null;
  private order: number[] = [];
  private listeners = new Set<L>();
  private retries = 0;
  private lastSave = 0;
  state: PlayerState;

  constructor() {
    const saved = readJson<Partial<PlayerState> | null>('os.music.session', null);
    this.state = { queue: saved?.queue || [], index: saved?.index ?? 0, playing: false, buffering: false, position: saved?.position || 0, duration: 0, repeat: saved?.repeat || 'off', shuffle: !!saved?.shuffle, speed: saved?.speed || 1 };
    this.order = this.state.queue.map((_, i) => i);
    // A video starting pauses music (one thing playing at a time, like a native app).
    if (typeof window !== 'undefined') window.addEventListener('os-video-start', () => this.pause());
  }

  private audio(): HTMLAudioElement {
    if (this.el) return this.el;
    const a = document.createElement('audio');
    a.preload = 'auto';
    a.setAttribute('playsinline', '');
    a.addEventListener('timeupdate', () => this.onTime());
    a.addEventListener('durationchange', () => this.set({ duration: isFinite(a.duration) ? a.duration : 0 }));
    a.addEventListener('playing', () => {
      this.retries = 0;
      this.set({ playing: true, buffering: false, error: undefined });
    });
    a.addEventListener('pause', () => {
      this.set({ playing: false });
      this.persist(true);
    });
    a.addEventListener('waiting', () => this.set({ buffering: true }));
    a.addEventListener('ended', () => this.onEnded());
    a.addEventListener('error', () => this.onError());
    document.body.appendChild(a);
    this.el = a;
    this.bindMediaSession();
    window.addEventListener('online', () => {
      if (this.state.error && this.current) this.load(this.state.position, true);
    });
    return a;
  }

  get current(): Track | undefined {
    return this.state.queue[this.order[this.state.index] ?? this.state.index];
  }

  subscribe(l: L) {
    this.listeners.add(l);
    l(this.state);
    return () => this.listeners.delete(l);
  }

  private set(p: Partial<PlayerState>) {
    this.state = { ...this.state, ...p };
    this.listeners.forEach((l) => l(this.state));
  }

  /** Replace the queue and start at `index`. */
  playQueue(tracks: Track[], index = 0) {
    this.set({ queue: tracks, index: 0 });
    this.order = tracks.map((_, i) => i);
    if (this.state.shuffle) this.reshuffle(index);
    else this.state.index = index;
    this.set({ index: this.state.index });
    this.load(this.resumeFor(this.current), true);
  }

  enqueue(t: Track, next = false) {
    const q = [...this.state.queue, t];
    const pos = next ? this.state.index + 1 : this.order.length;
    this.order.splice(pos, 0, q.length - 1);
    this.set({ queue: q });
    if (q.length === 1) this.playQueue(q, 0);
    this.persist(true);
  }

  removeAt(orderIndex: number) {
    if (orderIndex === this.state.index) return;
    const qi = this.order[orderIndex];
    const queue = this.state.queue.filter((_, i) => i !== qi);
    this.order = this.order.filter((_, i) => i !== orderIndex).map((i) => (i > qi ? i - 1 : i));
    this.set({ queue, index: orderIndex < this.state.index ? this.state.index - 1 : this.state.index });
    this.persist(true);
  }

  move(orderIndex: number, delta: number) {
    const to = orderIndex + delta;
    if (to < 0 || to >= this.order.length) return;
    [this.order[orderIndex], this.order[to]] = [this.order[to], this.order[orderIndex]];
    let index = this.state.index;
    if (orderIndex === index) index = to;
    else if (to === index) index = orderIndex;
    this.set({ index });
    this.persist(true);
  }

  /** Tracks in play order. */
  upcoming(): Track[] {
    return this.order.map((i) => this.state.queue[i]);
  }

  private reshuffle(keepFirst: number) {
    const rest = this.order.filter((i) => i !== keepFirst);
    for (let i = rest.length - 1; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      [rest[i], rest[j]] = [rest[j], rest[i]];
    }
    this.order = [keepFirst, ...rest];
    this.state.index = 0;
  }

  private resumeFor(t?: Track): number {
    if (!t || t.live) return 0;
    const p = played.value(t.id);
    // Resume long recordings (concerts, talks); restart songs.
    return p && (t.durationSec ?? 0) > 600 && p.position > 15 && p.position < (t.durationSec ?? Infinity) - 30 ? p.position : 0;
  }

  private async load(at = 0, autoplay = true) {
    const t = this.current;
    if (!t) return;
    const a = this.audio();
    // A downloaded copy plays from the device (offline, no data used).
    const local = await downloadedUrl(`audio:${t.id}`);
    const r = local ? { url: local, mime: 'audio/mpeg', label: 'On this device' } : pickRendition(t, activeProfile());
    this.hls?.destroy();
    this.hls = null;
    this.set({ buffering: true, error: undefined, rendition: r.label, position: at });
    const isHls = /mpegurl/i.test(r.mime) || /\.m3u8(\?|$)/.test(r.url);
    if (isHls && !a.canPlayType('application/vnd.apple.mpegurl')) {
      const { default: Hls } = await import('hls.js');
      this.hls = new Hls({ enableWorker: true, maxBufferLength: 30 });
      this.hls.attachMedia(a);
      this.hls.loadSource(r.url);
    } else {
      a.src = r.url;
    }
    a.playbackRate = this.state.speed;
    if (at > 0)
      a.addEventListener(
        'loadedmetadata',
        () => {
          a.currentTime = at;
        },
        { once: true },
      );
    this.updateMetadata(t);
    if (t.provider === 'radio') void radioClick(t.id);
    if (autoplay) a.play().catch((e) => this.set({ playing: false, buffering: false, error: e?.name === 'NotAllowedError' ? undefined : String(e?.message || e) }));
    this.persist(true);
  }

  toggle() {
    const a = this.audio();
    if (!a.src && !this.hls) return this.load(this.state.position, true);
    if (a.paused) a.play().catch(() => {});
    else a.pause();
  }

  pause() {
    this.el?.pause();
  }

  seek(sec: number) {
    if (!this.el || this.current?.live) return;
    this.el.currentTime = Math.max(0, Math.min(sec, (this.el.duration || Infinity) - 0.25));
  }

  next(auto = false) {
    const last = this.state.index >= this.order.length - 1;
    if (last && this.state.repeat !== 'all') {
      if (!auto) return;
      this.set({ playing: false });
      return;
    }
    this.set({ index: last ? 0 : this.state.index + 1 });
    this.load(this.resumeFor(this.current), true);
  }

  prev() {
    if ((this.el?.currentTime || 0) > 4 || this.state.index === 0) return this.seek(0);
    this.set({ index: this.state.index - 1 });
    this.load(0, true);
  }

  jump(orderIndex: number) {
    this.set({ index: orderIndex });
    this.load(this.resumeFor(this.current), true);
  }

  setRepeat(r: Repeat) {
    this.set({ repeat: r });
    this.persist(true);
  }

  setShuffle(on: boolean) {
    const curQ = this.order[this.state.index];
    if (on) this.reshuffle(curQ);
    else {
      this.order = this.state.queue.map((_, i) => i);
      this.state.index = curQ;
    }
    this.set({ shuffle: on, index: this.state.index });
    this.persist(true);
  }

  setSpeed(s: number) {
    if (this.el) this.el.playbackRate = s;
    this.set({ speed: s });
    settings.update((x) => ({ ...x, playbackSpeed: s }));
  }

  private onTime() {
    const a = this.el!;
    this.set({ position: a.currentTime, buffering: false });
    this.persist(false);
    if ('mediaSession' in navigator && !this.current?.live && isFinite(a.duration) && a.duration > 0) {
      try {
        navigator.mediaSession.setPositionState({ duration: a.duration, position: Math.min(a.currentTime, a.duration), playbackRate: a.playbackRate });
      } catch {
        /* ignore */
      }
    }
  }

  private onEnded() {
    const t = this.current;
    if (t) played.set(t.id, { track: t, position: 0, at: Date.now() });
    if (this.state.repeat === 'one') return this.load(0, true);
    this.next(true);
  }

  /** Network errors: retry the same position with backoff; decode errors: skip. */
  private onError() {
    const a = this.el!;
    const code = a.error?.code;
    const offline = navigator.onLine === false;
    if ((code === 2 || offline) && this.retries < 6) {
      const delay = Math.min(15_000, 1000 * 2 ** this.retries++);
      this.set({ buffering: true, error: offline ? 'Offline — will resume when the connection returns' : `Connection problem, retrying in ${Math.round(delay / 1000)}s` });
      setTimeout(() => !offline && this.load(this.state.position, !a.paused || true), delay);
      return;
    }
    this.set({ playing: false, buffering: false, error: `Can't play “${this.current?.title}” (${code === 4 ? 'format not supported' : 'error'})` });
    if (this.state.index < this.order.length - 1) setTimeout(() => this.next(true), 1500);
  }

  private persist(force: boolean) {
    const now = Date.now();
    if (!force && now - this.lastSave < 10_000) return;
    this.lastSave = now;
    const { queue, index, position, repeat, shuffle, speed } = this.state;
    writeJson('os.music.session', { queue: queue.slice(0, 200), index, position, repeat, shuffle, speed });
    const t = this.current;
    if (t && this.state.position > 5) played.set(t.id, { track: t, position: t.live ? 0 : this.state.position, at: now });
  }

  private updateMetadata(t: Track) {
    if (!('mediaSession' in navigator)) return;
    navigator.mediaSession.metadata = new MediaMetadata({
      title: t.title,
      artist: t.artist || '',
      album: t.album || (t.live ? 'Live radio' : ''),
      artwork: t.artwork ? [{ src: t.artwork, sizes: '300x300' }] : [{ src: './icons/icon-512.png', sizes: '512x512', type: 'image/png' }],
    });
  }

  private bindMediaSession() {
    if (!('mediaSession' in navigator)) return;
    const ms = navigator.mediaSession;
    const h = (a: MediaSessionAction, fn: MediaSessionActionHandler) => {
      try {
        ms.setActionHandler(a, fn);
      } catch {
        /* unsupported action */
      }
    };
    h('play', () => this.el?.play());
    h('pause', () => this.el?.pause());
    h('nexttrack', () => this.next());
    h('previoustrack', () => this.prev());
    h('seekto', (d) => d.seekTime != null && this.seek(d.seekTime));
    h('seekbackward', (d) => this.seek((this.el?.currentTime || 0) - (d.seekOffset || 10)));
    h('seekforward', (d) => this.seek((this.el?.currentTime || 0) + (d.seekOffset || 30)));
  }
}

export const audioPlayer = new AudioPlayer();
