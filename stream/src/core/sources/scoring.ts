/**
 * Source scoring.
 *
 * Inputs are measurements, not promises: the probe's time-to-first-byte and
 * throughput, the stream's own bitrate ladder, the network monitor's long-run
 * estimate, and remembered playback outcomes for that provider/host.
 *
 * The key question is "can this source sustain playback on THIS connection?",
 * so sustainability and reliability outweigh raw responsiveness. A server that
 * answers in 40 ms but cannot deliver the bitrate loses to one that answers in
 * 400 ms and can.
 */
import type { StreamCandidate } from '../types';
import type { ProbeResult } from './probe';

export interface ScoreInput {
  candidate: StreamCandidate;
  probe: ProbeResult;
  /** Network monitor's conservative estimate, bits/s (0 = unknown). */
  networkBps: number;
  /** 0..1 network stability. */
  stability: number;
  reliability: number;
  preferredSubLang?: string;
  maxHeight?: number;
}

export interface ScoreBreakdown {
  total: number;
  startup: number;
  sustain: number;
  quality: number;
  reliability: number;
  subtitles: number;
  adaptivity: number;
  estStartupMs: number;
  /** The bitrate we expect to actually play at. */
  playBitrate: number;
  playHeight?: number;
  reasons: string[];
}

const clamp = (x: number, a = 0, b = 1) => Math.max(a, Math.min(b, x));

export function heightScore(h?: number): number {
  if (!h) return 0.4;
  if (h >= 1080) return 1;
  if (h >= 720) return 0.8;
  if (h >= 480) return 0.6;
  if (h >= 360) return 0.45;
  return 0.3;
}

/** Bits per second we would choose to play given a ladder and usable bandwidth. */
export function pickRendition(
  ladder: { bandwidth: number; height?: number }[],
  usableBps: number,
  maxHeight?: number,
): { bandwidth: number; height?: number } | undefined {
  const allowed = ladder.filter((v) => !maxHeight || !v.height || v.height <= maxHeight);
  const pool = allowed.length ? allowed : ladder;
  if (!pool.length) return undefined;
  const fitting = pool.filter((v) => v.bandwidth <= usableBps);
  return fitting.length ? fitting[fitting.length - 1] : pool[0];
}

export function score(i: ScoreInput): ScoreBreakdown {
  const { candidate: c, probe: p } = i;
  const reasons: string[] = [];
  // Use the better informed of probe vs long-run estimate, but never trust a single
  // tiny probe more than 2x the long-run figure.
  const measured = p.throughputBps;
  let bw = measured && i.networkBps ? Math.min(Math.max(measured, i.networkBps), i.networkBps * 2) : measured || i.networkBps;
  if (!bw) bw = 1_500_000; // unknown: assume a modest connection
  const usable = bw * (0.55 + 0.25 * i.stability); // headroom shrinks on unstable links

  const adaptive = c.protocol !== 'progressive' && (p.variants?.length ?? 0) > 1;
  const ladder =
    p.variants && p.variants.length
      ? p.variants.map((v) => ({ bandwidth: v.bandwidth, height: v.height }))
      : (c.variants && c.variants.length ? c.variants : [c]).map((v) => ({ bandwidth: v.bitrate || 1_200_000, height: v.height }));
  const pick = pickRendition(ladder, usable, i.maxHeight) || { bandwidth: c.bitrate || 1_200_000, height: c.height };
  const lowest = ladder.reduce((a, b) => (b.bandwidth < a.bandwidth ? b : a), ladder[0]);

  // Startup: ttfb + time to fetch ~3 s of the starting rendition.
  const startBitrate = adaptive ? lowest.bandwidth : pick.bandwidth;
  const estStartupMs = p.ttfbMs * (c.protocol === 'hls' ? 2.5 : 1) + ((startBitrate * 3) / bw) * 1000;
  const startup = clamp(1 - estStartupMs / 10_000);

  // Sustainability: can the link carry what we will play (lowest rung for ABR).
  const needed = adaptive ? lowest.bandwidth : pick.bandwidth;
  const ratio = bw / Math.max(needed, 1);
  const sustain = clamp((ratio - 0.9) / 1.6);
  if (ratio < 1) reasons.push(`needs ${(needed / 1e6).toFixed(2)} Mb/s, link ~${(bw / 1e6).toFixed(2)} Mb/s`);

  const quality = heightScore(pick.height);
  const subtitles = c.subtitles.length ? (i.preferredSubLang && c.subtitles.some((s) => s.lang === i.preferredSubLang) ? 1 : 0.6) : 0;
  const adaptivity = adaptive ? 1 : c.variants && c.variants.length > 1 ? 0.5 : 0;

  // Weighting shifts toward uninterrupted playback as the link gets worse.
  const poor = bw < 1_500_000 || i.stability < 0.4;
  const w = poor
    ? { startup: 0.2, sustain: 0.35, quality: 0.05, reliability: 0.25, subtitles: 0.05, adaptivity: 0.1 }
    : { startup: 0.2, sustain: 0.25, quality: 0.2, reliability: 0.2, subtitles: 0.07, adaptivity: 0.08 };
  let total =
    w.startup * startup + w.sustain * sustain + w.quality * quality + w.reliability * i.reliability + w.subtitles * subtitles + w.adaptivity * adaptivity;

  if (!p.ok) {
    total *= 0.05;
    reasons.push(p.error || 'failed verification');
  } else if (p.verified === 'manifest') {
    total *= 0.85;
    reasons.push('manifest verified, media not yet');
  }
  if (c.protocol === 'progressive' && p.rangeSupport === false) {
    total *= 0.7;
    reasons.push('no range requests: seeking will be slow');
  }
  return { total, startup, sustain, quality, reliability: i.reliability, subtitles, adaptivity, estStartupMs, playBitrate: pick.bandwidth, playHeight: pick.height, reasons };
}
