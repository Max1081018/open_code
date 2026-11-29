/**
 * Buffer and bitrate policy, as pure functions so they can be unit-tested and
 * reasoned about. These numbers trade a little startup quality for far fewer
 * stalls, which is the right trade on weak connections.
 */
import type { NetSnapshot } from '../net/monitor';
import { pickRendition } from '../sources/scoring';
import type { ProfileParams } from './profiles';

export interface DeviceProfile {
  memoryGb: number;
  cores: number;
  lowEnd: boolean;
}

export function deviceProfile(): DeviceProfile {
  const nav: any = typeof navigator !== 'undefined' ? navigator : {};
  const memoryGb = typeof nav.deviceMemory === 'number' ? nav.deviceMemory : 4;
  const cores = typeof nav.hardwareConcurrency === 'number' ? nav.hardwareConcurrency : 4;
  return { memoryGb, cores, lowEnd: memoryGb <= 2 || cores <= 2 };
}

export interface BufferPlan {
  forwardSec: number;
  maxForwardSec: number;
  backSec: number;
  maxBytes: number;
  bwFactor: number;
  bwUpFactor: number;
  ttfbTimeoutMs: number;
  loadTimeoutMs: number;
}

export function bufferPlan(net: NetSnapshot, dev: DeviceProfile, profile: ProfileParams): BufferPlan {
  const unstable = net.stability < 0.5 || net.suddenDrop;
  const slow = net.quality === 'very-poor' || net.quality === 'poor';
  const dataSaver = profile.name === 'data-saver';
  // Deeper forward buffer where the link is unreliable: it is what rides out dips.
  // Data saver keeps it short: bytes buffered past where you stop watching are wasted.
  let forwardSec = Math.max(profile.forwardSec, unstable ? 45 : slow ? 40 : 0);
  if (dataSaver) forwardSec = profile.forwardSec;
  // Memory, not bandwidth, is the hard ceiling on low-end phones.
  const maxBytes = dev.memoryGb <= 1 ? 12e6 : dev.memoryGb <= 2 ? 25e6 : dev.memoryGb <= 4 ? 45e6 : 60e6;
  const backSec = dev.lowEnd ? 8 : 30;
  const rtt = net.rttMs || 300;
  return {
    forwardSec,
    maxForwardSec: dataSaver ? profile.maxForwardSec : Math.max(profile.maxForwardSec, unstable ? 90 : 60),
    backSec,
    maxBytes,
    bwFactor: Math.min(profile.safety + 0.1, unstable ? 0.7 : 0.85),
    // The governor (profiles.ts) already provides hysteresis, so on a stable link hls.js
    // may step up at the profile's own safety factor.
    bwUpFactor: unstable ? Math.min(profile.safety - 0.2, 0.55) : Math.min(profile.safety, 0.85),
    ttfbTimeoutMs: Math.max(4000, Math.min(15000, rtt * 6)),
    loadTimeoutMs: slow ? 25_000 : 15_000,
  };
}

/** Start rendition index: highest that fits comfortably; lowest when unknown. */
export function startLevelIndex(ladder: { bandwidth: number; height?: number }[], net: NetSnapshot, maxHeight?: number, maxBitrate?: number): number {
  if (!ladder.length) return -1;
  if (!net.bandwidthBps) return 0; // first frame fast beats first frame pretty
  let usable = net.bandwidthBps * (net.stability < 0.5 ? 0.5 : 0.65);
  if (maxBitrate) usable = Math.min(usable, maxBitrate * 1.15);
  const pick = pickRendition(ladder, usable, maxHeight);
  return pick ? ladder.indexOf(pick as any) : 0;
}

export type Advice = 'down' | 'up' | 'stay';

/**
 * For progressive files (no ABR inside the file) we can still switch between
 * whole-file renditions, seeking to the same position. Downswitch eagerly when
 * stalling; upswitch only with lots of buffer and lots of headroom, because each
 * switch costs a short rebuffer.
 */
export function progressiveAdvice(a: {
  ladderBitrates: number[];
  currentIndex: number;
  bandwidthBps: number;
  stability: number;
  recentStalls: number;
  bufferAheadSec: number;
  secondsSinceSwitch: number;
}): Advice {
  const cur = a.ladderBitrates[a.currentIndex];
  if (cur == null) return 'stay';
  if (a.currentIndex > 0) {
    if (a.recentStalls >= 2) return 'down';
    if (a.bandwidthBps && a.bandwidthBps < cur * 0.9 && a.bufferAheadSec < 8 && a.secondsSinceSwitch > 10) return 'down';
  }
  const next = a.ladderBitrates[a.currentIndex + 1];
  if (
    next != null &&
    a.recentStalls === 0 &&
    a.secondsSinceSwitch > 60 &&
    a.bufferAheadSec > 25 &&
    a.stability > 0.6 &&
    a.bandwidthBps > next * 1.8
  )
    return 'up';
  return 'stay';
}

/** Initial progressive rendition: highest whose bitrate fits ~60% of bandwidth. */
export function progressiveStartIndex(bitrates: number[], bandwidthBps: number, heights: (number | undefined)[], maxHeight?: number): number {
  if (!bitrates.length) return 0;
  if (!bandwidthBps) return 0;
  let idx = 0;
  bitrates.forEach((b, i) => {
    if (b <= bandwidthBps * 0.6 && (!maxHeight || !heights[i] || heights[i]! <= maxHeight)) idx = i;
  });
  return idx;
}
