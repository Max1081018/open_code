/**
 * Quality profiles: one place that turns "how much data am I willing to use" plus
 * the measured connection into concrete caps for every layer — rendition choice,
 * bitrate ceiling, forward buffer, ABR safety margin, server-side transcode
 * targets (Jellyfin) and even artwork size.
 *
 * Lowering resolution alone wastes the budget: the levers are bitrate ceiling,
 * audio bitrate, codec efficiency, buffer depth and switch hysteresis together.
 */
import type { NetSnapshot } from '../net/monitor';

export type ProfileName = 'auto' | 'data-saver' | 'very-slow' | 'balanced' | 'high' | 'max';

export interface ProfileParams {
  name: Exclude<ProfileName, 'auto'>;
  /** Highest video height worth fetching (undefined = no cap). */
  maxHeight?: number;
  /** Video bitrate ceiling in bits/s (undefined = no cap). */
  maxBitrate?: number;
  /** Fraction of the conservative throughput estimate we allow ourselves to use. */
  safety: number;
  /** Seconds the estimate must stay above the next rung before stepping up. */
  upHoldSec: number;
  forwardSec: number;
  maxForwardSec: number;
  /** Audio bitrate to request from transcoding servers. */
  audioBitrate: number;
  /** Shorter segments react faster on bad links; longer ones cost less overhead. */
  segmentSec: number;
  /** Smaller artwork, ask before probing sources. */
  saveData: boolean;
}

export const PROFILES: Record<Exclude<ProfileName, 'auto'>, ProfileParams> = {
  'data-saver': { name: 'data-saver', maxHeight: 480, maxBitrate: 700_000, safety: 0.7, upHoldSec: 30, forwardSec: 20, maxForwardSec: 30, audioBitrate: 64_000, segmentSec: 6, saveData: true },
  'very-slow': { name: 'very-slow', maxHeight: 360, maxBitrate: 450_000, safety: 0.6, upHoldSec: 40, forwardSec: 60, maxForwardSec: 90, audioBitrate: 48_000, segmentSec: 4, saveData: true },
  balanced: { name: 'balanced', maxHeight: 720, maxBitrate: 2_500_000, safety: 0.75, upHoldSec: 15, forwardSec: 30, maxForwardSec: 60, audioBitrate: 96_000, segmentSec: 6, saveData: false },
  high: { name: 'high', maxHeight: 1080, maxBitrate: 8_000_000, safety: 0.85, upHoldSec: 10, forwardSec: 40, maxForwardSec: 60, audioBitrate: 128_000, segmentSec: 6, saveData: false },
  max: { name: 'max', safety: 0.9, upHoldSec: 8, forwardSec: 60, maxForwardSec: 120, audioBitrate: 192_000, segmentSec: 6, saveData: false },
};

export const PROFILE_LABELS: Record<ProfileName, { label: string; hint: string }> = {
  auto: { label: 'Automatic', hint: 'Adapts to your connection, screen and data-saver setting.' },
  'data-saver': { label: 'Data saver', hint: 'Up to 480p and ~0.7 Mb/s. About 0.35 GB per hour.' },
  'very-slow': { label: 'Very slow connection', hint: 'Up to 360p, deep buffer, low-bitrate audio. Built for ~50–150 KB/s.' },
  balanced: { label: 'Balanced', hint: 'Up to 720p when the connection sustains it.' },
  high: { label: 'High quality', hint: 'Up to 1080p when sustainable.' },
  max: { label: 'Maximum', hint: 'Best available quality the connection can carry.' },
};

export interface ScreenInfo {
  /** Device pixels of the longer edge actually available for video. */
  pixels: number;
}

export function screenInfo(): ScreenInfo {
  if (typeof window === 'undefined') return { pixels: 1920 };
  const dpr = Math.min(window.devicePixelRatio || 1, 3);
  return { pixels: Math.max(window.screen?.width || 0, window.screen?.height || 0, window.innerWidth) * dpr };
}

/**
 * Automatic: choose by measured quality and the browser's Save-Data hint, then
 * cap by screen — a 720-px-wide phone gets nothing from 1080p in portrait, but
 * we keep 1080p available for its landscape 2340 px.
 */
export function resolveProfile(name: ProfileName, net: NetSnapshot, screen: ScreenInfo = screenInfo()): ProfileParams {
  let p: ProfileParams;
  if (name !== 'auto') p = PROFILES[name];
  else if (net.saveData) p = PROFILES['data-saver'];
  else if (net.quality === 'very-poor' || net.quality === 'offline') p = PROFILES['very-slow'];
  else if (net.quality === 'poor') p = { ...PROFILES.balanced, maxHeight: 480, maxBitrate: 1_200_000, forwardSec: 45, safety: 0.65, upHoldSec: 25 };
  else if (net.quality === 'excellent' || net.quality === 'good') p = PROFILES.high;
  else p = PROFILES.balanced;
  if (name === 'auto' || name === 'balanced' || name === 'high') {
    const screenCap = screen.pixels >= 2400 ? 1440 : screen.pixels >= 1700 ? 1080 : screen.pixels >= 1100 ? 720 : 480;
    if (!p.maxHeight || p.maxHeight > screenCap) p = { ...p, maxHeight: screenCap };
  }
  return p;
}

/** Highest index in a bitrate-sorted ladder allowed by the profile caps. */
export function capIndex(ladder: { bitrate: number; height?: number }[], p: ProfileParams): number {
  let cap = 0;
  ladder.forEach((l, i) => {
    if ((!p.maxHeight || !l.height || l.height <= p.maxHeight) && (!p.maxBitrate || l.bitrate <= p.maxBitrate * 1.15)) cap = i;
  });
  return cap;
}

/**
 * Sustainable-bitrate governor with hysteresis. Given the ladder, the current
 * conservative estimate and buffer health, returns the highest level we are
 * willing to let the ABR use right now.
 *
 *  - Down: immediately, as soon as the estimate cannot sustain the current cap
 *    (or the buffer is draining), so quality drops BEFORE a stall.
 *  - Up: one rung at a time, only after the estimate has held above the next
 *    rung (with margin) for `upHoldSec` and the buffer is healthy.
 */
export class Governor {
  private cap = -1;
  private upSince = 0;
  private lastChange = 0;

  constructor(private now: () => number = () => Date.now()) {}

  update(a: { ladder: { bitrate: number; height?: number }[]; estimateBps: number; bufferSec: number; profile: ProfileParams }): number {
    const { ladder, profile } = a;
    if (!ladder.length) return -1;
    const hardCap = capIndex(ladder, profile);
    const usable = a.estimateBps * profile.safety;
    // Highest rung the estimate can carry (never below 0).
    let fit = 0;
    ladder.forEach((l, i) => {
      if (l.bitrate <= usable) fit = i;
    });
    fit = Math.min(fit, hardCap);
    const t = this.now();
    if (this.cap < 0) {
      this.cap = a.estimateBps ? fit : 0;
      this.lastChange = t;
      return this.cap;
    }
    const draining = a.bufferSec < 6;
    if (fit < this.cap || (draining && this.cap > 0 && ladder[this.cap].bitrate > usable)) {
      this.cap = draining ? Math.max(0, Math.min(fit, this.cap - 1)) : fit;
      this.upSince = 0;
      this.lastChange = t;
    } else if (fit > this.cap && this.cap < hardCap) {
      const next = ladder[this.cap + 1];
      const healthy = a.bufferSec >= Math.min(15, profile.forwardSec * 0.5);
      if (usable >= next.bitrate * 1.1 && healthy) {
        if (!this.upSince) this.upSince = t;
        if (t - this.upSince >= profile.upHoldSec * 1000 && t - this.lastChange >= profile.upHoldSec * 1000) {
          this.cap += 1;
          this.upSince = 0;
          this.lastChange = t;
        }
      } else this.upSince = 0;
    } else if (this.cap > hardCap) {
      this.cap = hardCap;
      this.lastChange = t;
    }
    return this.cap;
  }

  get current() {
    return this.cap;
  }
}
