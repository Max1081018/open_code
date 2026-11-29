import { describe, it, expect } from 'vitest';
import { Governor, resolveProfile, capIndex, PROFILES } from '../../src/core/playback/profiles';
import { codecFamily, renditionUsable } from '../../src/core/playback/capabilities';
import { snapTarget, heightForBitrate } from '../../src/core/providers/jellyfin';

const net = (o: any = {}) => ({ bandwidthBps: 2e6, fastBps: 2e6, slowBps: 2e6, rttMs: 100, stability: 0.8, quality: 'fair', online: true, saveData: false, samples: 5, suddenDrop: false, failures: 0, ...o });
const ladder = [
  { bitrate: 330_000, height: 240 },
  { bitrate: 1_050_000, height: 480 },
  { bitrate: 2_450_000, height: 720 },
];

describe('quality profiles', () => {
  it('auto follows the measured connection and the Save-Data hint', () => {
    expect(resolveProfile('auto', net({ quality: 'very-poor' }) as any).name).toBe('very-slow');
    expect(resolveProfile('auto', net({ saveData: true }) as any).name).toBe('data-saver');
    expect(resolveProfile('auto', net({ quality: 'good' }) as any, { pixels: 2400 }).maxHeight).toBe(1080);
  });
  it('caps by screen so phones never fetch pixels they cannot show', () => {
    expect(resolveProfile('high', net() as any, { pixels: 1000 }).maxHeight).toBe(480);
    expect(resolveProfile('max', net() as any, { pixels: 1000 }).maxHeight).toBeUndefined();
  });
  it('capIndex honours height and bitrate ceilings', () => {
    expect(capIndex(ladder, PROFILES['very-slow'])).toBe(0);
    expect(capIndex(ladder, PROFILES['data-saver'])).toBe(0); // 1.05 Mb/s > 0.7 Mb/s cap
    expect(capIndex(ladder, PROFILES.balanced)).toBe(2);
  });
});

describe('governor', () => {
  it('drops immediately when the estimate falls, rises only after a sustained hold', () => {
    let t = 0;
    const g = new Governor(() => t);
    const p = PROFILES.balanced; // safety 0.75, upHold 15 s
    expect(g.update({ ladder, estimateBps: 4e6, bufferSec: 20, profile: p })).toBe(2);
    t += 1000;
    expect(g.update({ ladder, estimateBps: 1e6, bufferSec: 20, profile: p })).toBe(0); // 0.75 Mb/s usable
    // Bandwidth returns: no immediate jump.
    for (let i = 0; i < 10; i++) {
      t += 1000;
      expect(g.update({ ladder, estimateBps: 4e6, bufferSec: 20, profile: p })).toBe(0);
    }
    for (let i = 0; i < 10; i++) {
      t += 1000;
      g.update({ ladder, estimateBps: 4e6, bufferSec: 20, profile: p });
    }
    expect(g.current).toBe(1); // one rung at a time
  });
  it('steps down one rung when the buffer drains even if the estimate looks fine', () => {
    let t = 0;
    const g = new Governor(() => t);
    g.update({ ladder, estimateBps: 3.4e6, bufferSec: 30, profile: PROFILES.balanced });
    t += 1000;
    expect(g.update({ ladder, estimateBps: 3.0e6, bufferSec: 3, profile: PROFILES.balanced })).toBe(1);
  });
  it('does not oscillate around a threshold', () => {
    let t = 0;
    const g = new Governor(() => t);
    const seen = new Set<number>();
    for (let i = 0; i < 120; i++) {
      t += 1000;
      seen.add(g.update({ ladder, estimateBps: i % 2 ? 1.5e6 : 1.3e6, bufferSec: 25, profile: PROFILES.balanced }));
    }
    expect(seen.size).toBeLessThanOrEqual(2);
  });
});

describe('codecs and transcode targets', () => {
  it('identifies codec families', () => {
    expect(codecFamily('avc1.4d401e,mp4a.40.2')).toBe('h264');
    expect(codecFamily('hvc1.1.6.L93.B0')).toBe('hevc');
    expect(codecFamily('av01.0.05M.08')).toBe('av1');
  });
  it('drops software-decoded efficient codecs on low-end devices when H.264 exists', () => {
    const sw = { supported: true, smooth: true, powerEfficient: false };
    expect(renditionUsable(sw, 'av1', true, true)).toBe(false);
    expect(renditionUsable(sw, 'av1', false, true)).toBe(true);
    expect(renditionUsable({ supported: true, smooth: false, powerEfficient: false }, 'h264', false, false)).toBe(false);
  });
  it('snaps transcode targets to coarse steps and picks matching resolutions', () => {
    expect(snapTarget(450_000)).toBe(320_000);
    expect(snapTarget(50_000)).toBe(200_000);
    expect(heightForBitrate(320_000)).toBe(360);
    expect(heightForBitrate(1_200_000)).toBe(480);
  });
});
