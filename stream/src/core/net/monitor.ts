/**
 * Continuous network intelligence.
 *
 * Every byte the app downloads for playback (probes, HLS/DASH segments, progressive
 * buffer growth) is reported here as a sample. Two exponentially-weighted moving
 * averages with different half-lives give a fast and a slow view of throughput; the
 * conservative estimate is the minimum of the two, which reacts quickly to drops and
 * slowly to recoveries — the right bias when the goal is "never stall".
 *
 * Nothing here can make a connection faster. It only lets the player make better
 * decisions about how much to ask for.
 */

class Ewma {
  private estimate = 0;
  private totalWeight = 0;
  private readonly alpha: number;
  constructor(halfLife: number) {
    this.alpha = Math.exp(Math.log(0.5) / halfLife);
  }
  sample(weight: number, value: number) {
    const adj = Math.pow(this.alpha, weight);
    this.estimate = value * (1 - adj) + adj * this.estimate;
    this.totalWeight += weight;
  }
  get value(): number {
    const zeroFactor = 1 - Math.pow(this.alpha, this.totalWeight);
    return zeroFactor > 0 ? this.estimate / zeroFactor : 0;
  }
  get weight() {
    return this.totalWeight;
  }
}

export type NetQuality = 'offline' | 'very-poor' | 'poor' | 'fair' | 'good' | 'excellent';

export interface NetSnapshot {
  /** Conservative throughput estimate, bits per second. 0 when unknown. */
  bandwidthBps: number;
  fastBps: number;
  slowBps: number;
  /** Median recent round-trip / time-to-first-byte, ms. */
  rttMs: number;
  /** 0 (chaotic) .. 1 (perfectly steady). */
  stability: number;
  quality: NetQuality;
  online: boolean;
  saveData: boolean;
  samples: number;
  /** True for a few seconds after the fast average falls well below the slow one. */
  suddenDrop: boolean;
  failures: number;
}

type Listener = (s: NetSnapshot) => void;

interface Sample {
  t: number;
  bps: number;
}

const MIN_SAMPLE_BYTES = 16_000; // tiny responses measure latency, not bandwidth
const MIN_SAMPLE_MS = 20;

export class NetworkMonitor {
  private fast = new Ewma(2);
  private slow = new Ewma(5);
  private recent: Sample[] = [];
  private rtts: number[] = [];
  private failures: { t: number }[] = [];
  private listeners = new Set<Listener>();
  private dropUntil = 0;
  private online = typeof navigator === 'undefined' ? true : navigator.onLine !== false;

  constructor(private now: () => number = () => Date.now()) {
    if (typeof window !== 'undefined') {
      window.addEventListener('online', () => this.setOnline(true));
      window.addEventListener('offline', () => this.setOnline(false));
    }
  }

  private setOnline(v: boolean) {
    this.online = v;
    this.emit();
  }

  /** Report a completed transfer. */
  addTransfer(bytes: number, durationMs: number, ttfbMs?: number) {
    if (ttfbMs != null && ttfbMs >= 0) this.addRtt(ttfbMs);
    if (bytes < MIN_SAMPLE_BYTES || durationMs < MIN_SAMPLE_MS) {
      this.emit();
      return;
    }
    const bps = (bytes * 8 * 1000) / durationMs;
    const seconds = durationMs / 1000;
    const prevSlow = this.slow.value;
    this.fast.sample(seconds, bps);
    this.slow.sample(seconds, bps);
    const t = this.now();
    this.recent.push({ t, bps });
    if (this.recent.length > 30) this.recent.shift();
    // Sudden drop: the last two transfers average under half the long-run rate.
    const last = this.recent.slice(-2);
    const lastMean = last.reduce((a, b) => a + b.bps, 0) / last.length;
    if (prevSlow > 0 && last.length === 2 && lastMean < prevSlow * 0.5 && this.slow.weight > 3) {
      this.dropUntil = t + 8000;
    }
    this.emit();
  }

  addRtt(ms: number) {
    this.rtts.push(ms);
    if (this.rtts.length > 20) this.rtts.shift();
  }

  addFailure() {
    const t = this.now();
    this.failures.push({ t });
    this.failures = this.failures.filter((f) => t - f.t < 60_000);
    this.emit();
  }

  /** Coefficient-of-variation based stability over the recent window. */
  private stability(): number {
    const xs = this.recent.filter((s) => this.now() - s.t < 60_000).map((s) => s.bps);
    if (xs.length < 3) return 0.5;
    const mean = xs.reduce((a, b) => a + b, 0) / xs.length;
    const variance = xs.reduce((a, b) => a + (b - mean) ** 2, 0) / xs.length;
    const cv = Math.sqrt(variance) / (mean || 1);
    const failurePenalty = Math.min(0.5, this.failures.length * 0.1);
    return Math.max(0, Math.min(1, 1 - cv / 1.5 - failurePenalty));
  }

  private priorBps(): number {
    const c = typeof navigator !== 'undefined' ? (navigator as any).connection : undefined;
    if (c && typeof c.downlink === 'number' && c.downlink > 0) return c.downlink * 1e6 * 0.7;
    return 0;
  }

  snapshot(): NetSnapshot {
    const fastBps = this.fast.value;
    const slowBps = this.slow.value;
    const measured = this.fast.weight > 0.5 ? Math.min(fastBps, slowBps || fastBps) : 0;
    const bandwidthBps = measured || this.priorBps();
    const sorted = [...this.rtts].sort((a, b) => a - b);
    const rttMs = sorted.length ? sorted[Math.floor(sorted.length / 2)] : 0;
    const c = typeof navigator !== 'undefined' ? (navigator as any).connection : undefined;
    return {
      bandwidthBps,
      fastBps,
      slowBps,
      rttMs,
      stability: this.stability(),
      quality: classify(this.online, bandwidthBps, rttMs),
      online: this.online,
      saveData: !!c?.saveData,
      samples: this.recent.length,
      suddenDrop: this.now() < this.dropUntil,
      failures: this.failures.length,
    };
  }

  subscribe(fn: Listener): () => void {
    this.listeners.add(fn);
    return () => this.listeners.delete(fn);
  }

  private emit() {
    if (!this.listeners.size) return;
    const s = this.snapshot();
    this.listeners.forEach((l) => l(s));
  }
}

export function classify(online: boolean, bps: number, rttMs: number): NetQuality {
  if (!online) return 'offline';
  if (bps === 0) return rttMs > 1500 ? 'poor' : 'fair';
  if (bps < 400_000 || rttMs > 2000) return 'very-poor';
  if (bps < 1_200_000 || rttMs > 800) return 'poor';
  if (bps < 3_000_000) return 'fair';
  if (bps < 10_000_000) return 'good';
  return 'excellent';
}

/** Shared singleton used by the app; tests construct their own. */
export const networkMonitor = new NetworkMonitor();
