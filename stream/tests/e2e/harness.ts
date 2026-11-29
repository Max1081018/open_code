/**
 * Test-only harness: drives the real engine modules (SourceSession, probe,
 * scoring, PlaybackController) against fixture sources, and a baseline player
 * (stock hls.js / plain <video>) for comparison. Not part of the app bundle.
 */
import { SourceSession } from '../../src/core/sources/engine';
import { PlaybackController } from '../../src/core/playback/controller';
import { NetworkMonitor } from '../../src/core/net/monitor';
import { SubtitleRenderer, loadSubtitles } from '../../src/core/playback/subtitles';
import type { ProviderAdapter } from '../../src/core/providers/types';
import type { StreamCandidate } from '../../src/core/types';

const video = document.getElementById('v') as HTMLVideoElement;

interface Metrics {
  mode: string;
  ttffMs?: number;
  stalls: number;
  stallMs: number;
  played: number;
  wall: number;
  heights: number[];
  levelSwitches: number;
  chosen?: string;
  ranking?: { id: string; status: string; score?: number; error?: string }[];
  failovers: { reason: string; from: string; to?: string; posBefore: number; posAfter?: number; recoverMs?: number }[];
  log: string[];
  cues?: number;
  bandwidthEstimate?: number;
  error?: string;
}

function fixtureProvider(cands: StreamCandidate[]): ProviderAdapter {
  return {
    id: 'fixture',
    name: 'Fixture',
    description: 'test',
    legal: 'test fixtures',
    capabilities: { movies: true, tv: true, search: false, subtitles: true, adaptive: true },
    timeoutMs: 5000,
    isConfigured: () => true,
    resolve: async () => cands,
  };
}

function track(m: Metrics, start: number) {
  let stallAt = 0;
  let firstFrame = false;
  let lastH = 0;
  video.addEventListener('playing', () => {
    if (!firstFrame) {
      firstFrame = true;
      m.ttffMs = performance.now() - start;
    }
    if (stallAt) {
      m.stallMs += performance.now() - stallAt;
      stallAt = 0;
    }
  });
  video.addEventListener('waiting', () => {
    if (firstFrame && !video.seeking && !stallAt) {
      stallAt = performance.now();
      m.stalls++;
    }
  });
  const iv = setInterval(() => {
    const h = video.videoHeight;
    if (h && h !== lastH) {
      if (lastH) m.levelSwitches++;
      lastH = h;
      m.heights.push(h);
    }
  }, 250);
  return () => {
    clearInterval(iv);
    if (stallAt) m.stallMs += performance.now() - stallAt;
  };
}

(window as any).runEngine = async (opts: {
  candidates: StreamCandidate[];
  durationMs: number;
  killAtMs?: number;
  killUrl?: string;
  subtitles?: boolean;
  dataSaver?: boolean;
  profile?: 'auto' | 'data-saver' | 'very-slow' | 'balanced' | 'high' | 'max';
}) => {
  const start = performance.now();
  const m: Metrics = { mode: 'engine', stalls: 0, stallMs: 0, played: 0, wall: 0, heights: [], levelSwitches: 0, failovers: [], log: [] };
  const monitor = new NetworkMonitor();
  const stop = track(m, start);
  const session = new SourceSession({ kind: 'movie', title: 'fixture' }, { providers: [fixtureProvider(opts.candidates)], monitor }).start();
  const tried = new Set<string>();
  let ctl!: PlaybackController;
  const play = async (c: StreamCandidate, at: number) => {
    tried.add(c.id);
    m.chosen = m.chosen ?? c.id;
    await ctl.load(c, at);
  };
  ctl = new PlaybackController(
    video,
    {
      onFailover: async (reason, pos) => {
        const from = ctl.current?.id || '?';
        const t0 = performance.now();
        session.markRuntimeFailure(from);
        const next = session.best(tried);
        const f: Metrics['failovers'][number] = { reason, from, to: next?.candidate.id, posBefore: pos };
        m.failovers.push(f);
        if (!next) return;
        await play(next.candidate, pos);
        video.addEventListener(
          'playing',
          () => {
            f.recoverMs = performance.now() - t0;
            f.posAfter = video.currentTime;
          },
          { once: true },
        );
      },
    },
    { monitor, profile: opts.profile ?? 'auto', stallTimeoutMs: 8000, hasAlternative: () => !!session.best(tried) } as any,
  );
  const best = await session.waitForPlayable();
  m.ranking = session.snapshot.sources.map((s) => ({ id: s.candidate.id, status: s.status, score: s.score?.total, error: s.probe?.error }));
  if (!best) {
    m.error = 'no playable source';
    stop();
    return m;
  }
  // Furthest position reached (a source switch briefly resets currentTime).
  let maxPos = 0;
  video.addEventListener('timeupdate', () => (maxPos = Math.max(maxPos, video.currentTime)));
  await play(best.candidate, 0);
  if (opts.subtitles && best.candidate.subtitles[0]) {
    const r = new SubtitleRenderer(video);
    r.show(await loadSubtitles(best.candidate.subtitles[0]), 'test');
    r.setOffset(0.5);
    m.cues = video.textTracks[0]?.cues?.length ?? 0;
  }
  if (opts.killAtMs) {
    setTimeout(() => fetch(opts.killUrl!, { method: 'POST' }), opts.killAtMs);
  }
  await new Promise((r) => setTimeout(r, opts.durationMs));
  stop();
  m.played = Math.max(video.currentTime, maxPos);
  m.wall = (performance.now() - start) / 1000;
  m.log = ctl.stats().log;
  m.bandwidthEstimate = monitor.snapshot().bandwidthBps;
  ctl.destroy();
  return m;
};

/** Baseline: what a straightforward player does — stock hls.js defaults or <video src>. */
(window as any).runBaseline = async (opts: { url: string; protocol: 'hls' | 'progressive'; durationMs: number }) => {
  const start = performance.now();
  const m: Metrics = { mode: 'baseline', stalls: 0, stallMs: 0, played: 0, wall: 0, heights: [], levelSwitches: 0, failovers: [], log: [] };
  const stop = track(m, start);
  let destroy = () => {};
  if (opts.protocol === 'hls') {
    const { default: Hls } = await import('hls.js');
    const hls = new Hls();
    hls.attachMedia(video);
    hls.loadSource(opts.url);
    destroy = () => hls.destroy();
  } else {
    video.src = opts.url;
  }
  video.play().catch(() => {});
  await new Promise((r) => setTimeout(r, opts.durationMs));
  stop();
  m.played = video.currentTime;
  m.wall = (performance.now() - start) / 1000;
  destroy();
  return m;
};

// The real app ships these as cached, minified chunks (service worker); preload
// them before throttling so both players are measured on media, not on dev-server JS.
(window as any).preload = () => Promise.all([import('hls.js'), import('dashjs')]);
(window as any).harnessReady = true;
