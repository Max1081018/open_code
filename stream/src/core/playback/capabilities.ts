/**
 * Codec capability detection.
 *
 * `MediaSource.isTypeSupported` only says a codec can be parsed; it says nothing
 * about whether the phone can decode it smoothly or in hardware. We ask
 * MediaCapabilities.decodingInfo for {supported, smooth, powerEfficient} at the
 * actual resolution/bitrate, cache the answer, and also remember codecs that
 * failed or dropped frames in real playback on this device.
 */
import { readJson, writeJson } from '../store/kv';

export interface DecodeInfo {
  supported: boolean;
  smooth: boolean;
  powerEfficient: boolean;
}

export type CodecFamily = 'av1' | 'hevc' | 'vp9' | 'h264' | 'other';

export function codecFamily(codecs?: string): CodecFamily {
  const c = (codecs || '').toLowerCase();
  if (/av01/.test(c)) return 'av1';
  if (/hvc1|hev1|hevc/.test(c)) return 'hevc';
  if (/vp09|vp9/.test(c)) return 'vp9';
  if (/avc1|avc3|h264/.test(c)) return 'h264';
  return c ? 'other' : 'h264';
}

/** Rough bitrate needed for the same visual quality relative to H.264. */
export const EFFICIENCY: Record<CodecFamily, number> = { av1: 0.55, hevc: 0.6, vp9: 0.65, h264: 1, other: 1 };

const cache = new Map<string, DecodeInfo>();
const BAD_KEY = 'os.badCodecs';

export function markCodecBad(family: CodecFamily, reason: string) {
  const bad = readJson<Record<string, string>>(BAD_KEY, {});
  bad[family] = reason;
  writeJson(BAD_KEY, bad);
}

export function isCodecBad(family: CodecFamily): boolean {
  return !!readJson<Record<string, string>>(BAD_KEY, {})[family];
}

function videoCodecOnly(codecs: string) {
  return codecs
    .split(',')
    .map((s) => s.trim())
    .filter((s) => !/^(mp4a|ac-3|ec-3|opus|flac|mp3)/i.test(s))
    .join(',');
}

export async function decodeInfo(codecs: string | undefined, width = 1280, height = 720, bitrate = 2_000_000, framerate = 30): Promise<DecodeInfo> {
  const v = videoCodecOnly(codecs || 'avc1.4d401f') || 'avc1.4d401f';
  const key = `${v}|${height}|${Math.round(bitrate / 250_000)}`;
  const hit = cache.get(key);
  if (hit) return hit;
  let info: DecodeInfo = { supported: true, smooth: true, powerEfficient: codecFamily(v) === 'h264' };
  const mc = typeof navigator !== 'undefined' ? (navigator as any).mediaCapabilities : undefined;
  try {
    if (mc?.decodingInfo) {
      const container = /vp09|vp8/.test(v) ? 'video/webm' : 'video/mp4';
      const r = await mc.decodingInfo({
        type: 'media-source',
        video: { contentType: `${container}; codecs="${v}"`, width, height, bitrate, framerate },
      });
      info = { supported: !!r.supported, smooth: !!r.smooth, powerEfficient: !!r.powerEfficient };
    } else if (typeof MediaSource !== 'undefined') {
      info = { supported: MediaSource.isTypeSupported(`video/mp4; codecs="${v}"`), smooth: true, powerEfficient: codecFamily(v) === 'h264' };
    }
  } catch {
    /* unknown: keep optimistic H.264-only default */
  }
  if (isCodecBad(codecFamily(v))) info = { ...info, smooth: false, powerEfficient: false };
  cache.set(key, info);
  return info;
}

/** Synchronous lookup of a previously computed answer (for hot paths). */
export function cachedDecodeInfo(codecs: string | undefined, height = 720, bitrate = 2_000_000): DecodeInfo | undefined {
  const v = videoCodecOnly(codecs || 'avc1.4d401f') || 'avc1.4d401f';
  return cache.get(`${v}|${height}|${Math.round(bitrate / 250_000)}`);
}

/**
 * Should a rendition be used at all on this device? Unsupported or not-smooth
 * renditions are dropped; software-decoded efficient codecs are dropped on
 * low-end devices when an H.264 alternative exists (decoding AV1 in software on a
 * 2019 phone costs battery and frames, not just bandwidth).
 */
export function renditionUsable(info: DecodeInfo | undefined, family: CodecFamily, lowEnd: boolean, hasH264Alternative: boolean): boolean {
  if (!info) return true;
  if (!info.supported || !info.smooth) return false;
  if (family !== 'h264' && !info.powerEfficient && lowEnd && hasH264Alternative) return false;
  return true;
}

/** Codecs worth asking a transcoding server for, most efficient first. */
export async function preferredTranscodeCodecs(): Promise<{ video: string[]; container: 'ts' | 'mp4' }> {
  const hevc = await decodeInfo('hvc1.1.6.L93.B0', 1280, 720, 1_500_000);
  // HEVC in HLS requires fMP4 segments; only ask for it when decoded in hardware.
  if (hevc.supported && hevc.smooth && hevc.powerEfficient && !isCodecBad('hevc')) return { video: ['hevc', 'h264'], container: 'mp4' };
  return { video: ['h264'], container: 'ts' };
}
