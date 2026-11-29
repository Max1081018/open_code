/**
 * The multi-source engine.
 *
 *   1. Ask every enabled, configured provider for candidates — concurrently, each
 *      with its own timeout, so one dead provider never blocks the rest.
 *   2. Verify each candidate with a small real download (probe.ts), with probe
 *      concurrency capped by network quality so verification does not choke a
 *      slow link.
 *   3. Score with measured numbers + remembered reliability (scoring.ts).
 *   4. Hand the player the best verified source as soon as it is reasonably
 *      certain no better one is about to arrive, and keep the rest ranked for
 *      instant failover.
 */
import type { ContentRef, StreamCandidate } from '../types';
import { ProviderError } from '../types';
import type { ProviderAdapter } from '../providers/types';
import { probe, type ProbeResult } from './probe';
import { score, type ScoreBreakdown } from './scoring';
import { combinedReliability, recordOutcome } from './stats';
import { NetworkMonitor, networkMonitor } from '../net/monitor';
import { RequestScheduler, Priority, concurrencyFor } from '../net/scheduler';
import { isAbort, TimeoutError } from '../net/http';

export type ProviderStatus = 'pending' | 'ok' | 'empty' | 'error' | 'skipped';

export interface ProviderState {
  id: string;
  name: string;
  status: ProviderStatus;
  message?: string;
  count: number;
  ms?: number;
}

export interface RankedSource {
  candidate: StreamCandidate;
  status: 'queued' | 'probing' | 'ok' | 'failed';
  probe?: ProbeResult;
  score?: ScoreBreakdown;
  /** Failed during actual playback (excluded from automatic selection). */
  runtimeFailed?: boolean;
}

export interface SessionState {
  providers: ProviderState[];
  sources: RankedSource[];
  done: boolean;
}

export interface SessionOpts {
  providers: ProviderAdapter[];
  monitor?: NetworkMonitor;
  maxHeight?: number;
  profile?: ProfileParams;
  preferredSubLang?: string;
  /** How long to keep waiting for a better source after the first good one, ms. */
  graceMs?: number;
}

export class SourceSession {
  private ctrl = new AbortController();
  private state: SessionState;
  private listeners = new Set<(s: SessionState) => void>();
  private probeScheduler: RequestScheduler;
  private monitor: NetworkMonitor;
  private pendingProviders = 0;
  private pendingProbes = 0;
  private firstOkAt = 0;
  readonly startedAt = Date.now();
  onProviderDone?: (id: string, ok: boolean, ms: number, error?: string) => void;

  constructor(
    readonly ref: ContentRef,
    private opts: SessionOpts,
  ) {
    this.monitor = opts.monitor ?? networkMonitor;
    const q = this.monitor.snapshot().quality;
    // On poor links verify one or two sources at a time: parallel probes would
    // split the bandwidth and make every measurement (and startup) worse.
    this.probeScheduler = new RequestScheduler(Math.min(3, Math.max(1, concurrencyFor(q) - 1)));
    this.state = {
      providers: opts.providers.map((p) => ({ id: p.id, name: p.name, status: 'pending', count: 0 })),
      sources: [],
      done: false,
    };
  }

  get snapshot(): SessionState {
    return this.state;
  }

  subscribe(fn: (s: SessionState) => void) {
    this.listeners.add(fn);
    fn(this.state);
    return () => this.listeners.delete(fn);
  }

  private emit() {
    this.state = { ...this.state, sources: [...this.state.sources], providers: [...this.state.providers] };
    this.listeners.forEach((l) => l(this.state));
  }

  private setProvider(id: string, patch: Partial<ProviderState>) {
    this.state.providers = this.state.providers.map((p) => (p.id === id ? { ...p, ...patch } : p));
  }

  start(): this {
    const net = this.monitor.snapshot();
    for (const p of this.opts.providers) {
      if (!p.isConfigured()) {
        this.setProvider(p.id, { status: 'skipped', message: 'Not configured' });
        continue;
      }
      if (this.ref.kind === 'tv' && !p.capabilities.tv) {
        this.setProvider(p.id, { status: 'skipped', message: 'No TV support' });
        continue;
      }
      this.pendingProviders++;
      const t0 = Date.now();
      const pc = new AbortController();
      const onAbort = () => pc.abort();
      this.ctrl.signal.addEventListener('abort', onAbort, { once: true });
      const timer = setTimeout(() => pc.abort(new TimeoutError(p.id, p.timeoutMs)), p.timeoutMs);
      // Race against the abort too: a misbehaving adapter that ignores its signal
      // must not be able to hold the whole session open.
      const aborted = new Promise<never>((_, rej) => pc.signal.addEventListener('abort', () => rej(pc.signal.reason), { once: true }));
      Promise.race([p.resolve(this.ref, { signal: pc.signal, bandwidthBps: net.bandwidthBps, maxHeight: this.opts.maxHeight, profile: this.opts.profile }), aborted])
        .then((cands) => {
          this.setProvider(p.id, { status: cands.length ? 'ok' : 'empty', count: cands.length, ms: Date.now() - t0, message: cands.length ? undefined : 'No sources' });
          this.onProviderDone?.(p.id, true, Date.now() - t0);
          // Only one source in total: there is nothing to choose between, so skip
          // pre-verification (which would download the same bytes the player is
          // about to fetch) and let playback itself be the check.
          const solo = this.pendingProviders === 1 && this.state.sources.length === 0 && cands.length === 1;
          for (const c of cands) this.addCandidate(c, solo);
        })
        .catch((err) => {
          if (this.ctrl.signal.aborted) return;
          const msg =
            pc.signal.aborted && !this.ctrl.signal.aborted
              ? `Timed out after ${p.timeoutMs / 1000}s`
              : err instanceof ProviderError
                ? err.message
                : err instanceof Error
                  ? err.message
                  : String(err);
          const notFound = err instanceof ProviderError && (err.code === 'not-found' || err.code === 'unsupported');
          this.setProvider(p.id, { status: notFound ? 'empty' : 'error', message: msg, ms: Date.now() - t0 });
          // "Not in this library" is a healthy answer; only real failures count against it.
          this.onProviderDone?.(p.id, notFound, Date.now() - t0, notFound ? undefined : msg);
        })
        .finally(() => {
          clearTimeout(timer);
          this.ctrl.signal.removeEventListener('abort', onAbort);
          this.pendingProviders--;
          this.checkDone();
          this.emit();
        });
    }
    this.checkDone();
    this.emit();
    return this;
  }

  addCandidate(c: StreamCandidate, skipProbe = false) {
    if (this.state.sources.some((s) => s.candidate.id === c.id)) return;
    if (skipProbe) {
      this.state.sources.push({ candidate: c, status: 'ok', probe: { ok: true, verified: 'none', ttfbMs: 0, throughputBps: 0, bytes: 0, totalMs: 0 } });
      if (!this.firstOkAt) this.firstOkAt = Date.now();
      this.rescore();
      return;
    }
    const entry: RankedSource = { candidate: c, status: 'queued' };
    this.state.sources.push(entry);
    this.pendingProbes++;
    // Probe size: enough to identify the media and sample throughput, no more. When
    // the link is unmeasured or slow, every extra KB here is startup delay.
    const net = this.monitor.snapshot();
    const sampleBytes = net.samples === 0 || net.quality === 'very-poor' ? 48 * 1024 : net.quality === 'poor' ? 96 * 1024 : 256 * 1024;
    this.probeScheduler
      .schedule(
        async () => {
          this.update(c.id, { status: 'probing' });
          this.emit();
          const run = () => probe(c, { signal: this.ctrl.signal, timeoutMs: 12_000, sampleBytes, monitor: this.monitor });
          const first = await run();
          // One retry for transient failures (cut connection, timeout, 5xx).
          return !first.ok && isTransient(first.error) ? run() : first;
        },
        Priority.Playback,
        this.ctrl.signal,
      )
      .then((pr) => {
        if (!pr.ok) recordOutcome(c.providerId, c.url, { attempts: 1, failures: 1 });
        this.update(c.id, { status: pr.ok ? 'ok' : 'failed', probe: pr });
        if (pr.ok && !this.firstOkAt) this.firstOkAt = Date.now();
        this.rescore();
      })
      .catch((err) => {
        if (!isAbort(err)) this.update(c.id, { status: 'failed', probe: { ok: false, verified: 'none', ttfbMs: 0, throughputBps: 0, bytes: 0, totalMs: 0, error: String(err) } });
      })
      .finally(() => {
        this.pendingProbes--;
        this.checkDone();
        this.emit();
      });
  }

  private update(id: string, patch: Partial<RankedSource>) {
    this.state.sources = this.state.sources.map((s) => (s.candidate.id === id ? { ...s, ...patch } : s));
  }

  /** Re-score everything with the latest network picture and sort best-first. */
  rescore() {
    const net = this.monitor.snapshot();
    this.state.sources = this.state.sources
      .map((s) =>
        s.probe
          ? {
              ...s,
              score: score({
                candidate: s.candidate,
                probe: s.probe,
                networkBps: net.bandwidthBps,
                stability: net.stability,
                reliability: combinedReliability(s.candidate.providerId, s.candidate.url),
                preferredSubLang: this.opts.preferredSubLang,
                maxHeight: this.opts.maxHeight,
              }),
            }
          : s,
      )
      .sort((a, b) => rank(b) - rank(a));
  }

  private checkDone() {
    if (this.pendingProviders === 0 && this.pendingProbes === 0 && !this.state.done) {
      this.state.done = true;
    }
  }

  best(exclude: Set<string> = new Set()): RankedSource | undefined {
    const ok = this.state.sources.find((s) => s.status === 'ok' && !s.runtimeFailed && !exclude.has(s.candidate.id));
    if (ok || !this.state.done) return ok;
    // Last resort: a source whose probe failed only for network reasons may still
    // play (the player retries segments); one that served the wrong content won't.
    return this.state.sources.find((s) => s.status === 'failed' && !s.runtimeFailed && !exclude.has(s.candidate.id) && isTransient(s.probe?.error));
  }

  /**
   * Resolve with the best playable source as early as sensible:
   *  - immediately if a source scores very well,
   *  - otherwise `graceMs` after the first verified source,
   *  - or when everything has finished.
   */
  waitForPlayable(): Promise<RankedSource | undefined> {
    // Waiting for a possibly-better source is cheap on a fast link and expensive on
    // a slow one, where it simply adds to time-to-first-frame.
    const q = this.monitor.snapshot().quality;
    const grace = this.opts.graceMs ?? (q === 'very-poor' || q === 'poor' ? 300 : 1200);
    return new Promise((resolve) => {
      let timer: ReturnType<typeof setTimeout> | undefined;
      const check = (s: SessionState) => {
        const b = this.best();
        if (b && (b.score?.total ?? 0) >= 0.78) return finish(b);
        if (s.done) return finish(b);
        if (b && !timer) timer = setTimeout(() => finish(this.best()), Math.max(0, grace - (Date.now() - this.firstOkAt)));
      };
      let unsub: (() => void) | undefined;
      let finished = false;
      const finish = (b?: RankedSource) => {
        if (finished) return;
        finished = true;
        if (timer) clearTimeout(timer);
        unsub?.();
        resolve(b);
      };
      unsub = this.subscribe((s) => !finished && check(s));
      // subscribe() calls back synchronously; if that already finished, unsubscribe now.
      if (finished) unsub();
      this.ctrl.signal.addEventListener('abort', () => finish(undefined), { once: true });
    });
  }

  markRuntimeFailure(id: string) {
    this.update(id, { runtimeFailed: true });
    this.rescore();
    this.emit();
  }

  abort() {
    this.ctrl.abort();
  }
}

export function isTransient(err?: string): boolean {
  if (!err) return false;
  return /timed out|failed to fetch|fetch failed|network|terminated|reset|aborted|HTTP 5\d\d|Media element error 2/i.test(err);
}

function rank(s: RankedSource): number {
  if (s.status === 'ok' && !s.runtimeFailed) return 10 + (s.score?.total ?? 0);
  if (s.status === 'probing' || s.status === 'queued') return 5;
  if (s.runtimeFailed) return 2;
  return s.score?.total ?? 0;
}

// ---------- sessions over the provider registry (core/providers/registry.ts) ----------

import { directProvider } from '../providers/direct';
import { offlineProvider } from '../providers/offline';
import { enabledProviders, recordHealth } from '../providers/registry';
import { settings } from '../store/state';
import { activeProfile } from '../quality';
import type { ProfileParams } from '../playback/profiles';

export { enabledProviders };

export function openSession(ref: ContentRef, extra: Partial<SessionOpts> = {}): SourceSession {
  const s = settings.get();
  const providers = ref.url ? [offlineProvider, directProvider] : enabledProviders();
  const session = new SourceSession(ref, {
    providers,
    maxHeight: activeProfile().maxHeight,
    profile: activeProfile(),
    preferredSubLang: s.subtitleLanguage,
    ...extra,
  });
  // Every resolution doubles as a health sample for the provider.
  session.onProviderDone = (id, ok, ms, err) => recordHealth(id, ok, ms, err);
  return session.start();
}
