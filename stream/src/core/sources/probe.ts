/**
 * Source verification. A candidate is only "playable" after we have downloaded
 * real media bytes from it and recognised the container — a fast HTTP 200 that
 * turns out to be an HTML error page does not count.
 *
 * Probes are deliberately small (a few hundred KB) so verifying three sources on
 * a 500 kb/s link costs seconds, not minutes, and the measured transfer doubles as
 * a throughput sample for the network monitor.
 */
import type { StreamCandidate } from '../types';
import { fetchWithTimeout, anySignal, TimeoutError, isAbort } from '../net/http';
import type { NetworkMonitor } from '../net/monitor';
import { parseM3u8, parseMpd, sniffContainer, type Variant } from './hlsParse';

export interface ProbeResult {
  ok: boolean;
  /** How deep verification went. */
  verified: 'media' | 'manifest' | 'none';
  ttfbMs: number;
  /** Measured throughput on the probe transfer, bits/s (0 if too small to tell). */
  throughputBps: number;
  bytes: number;
  totalMs: number;
  container?: string;
  rangeSupport?: boolean;
  variants?: Variant[];
  codecsSupported?: boolean;
  error?: string;
}

export interface ProbeOpts {
  signal?: AbortSignal;
  timeoutMs?: number;
  /** Bytes of media to pull; scaled down on slow links by the caller. */
  sampleBytes?: number;
  monitor?: NetworkMonitor;
  now?: () => number;
}

const perfNow = () => (typeof performance !== 'undefined' ? performance.now() : Date.now());

interface Read {
  bytes: Uint8Array;
  ttfbMs: number;
  totalMs: number;
  status: number;
  headers: Headers;
  /** Time spent on body bytes after the first chunk. */
  bodyMs: number;
}

/** GET a URL but stop reading after `max` bytes. */
export async function readCapped(url: string, max: number, opts: { headers?: Record<string, string>; range?: [number, number]; signal?: AbortSignal; timeoutMs: number; now?: () => number }): Promise<Read> {
  const now = opts.now ?? perfNow;
  const t0 = now();
  const ctrl = new AbortController();
  const merged = anySignal([opts.signal, ctrl.signal]);
  const headers: Record<string, string> = { ...(opts.headers || {}) };
  if (opts.range) headers.Range = `bytes=${opts.range[0]}-${opts.range[1]}`;
  // Hard deadline for the whole read (headers + body), not just the headers.
  const deadline = setTimeout(() => ctrl.abort(new TimeoutError(url, opts.timeoutMs)), opts.timeoutMs);
  try {
    const res = await fetchWithTimeout(url, { headers, signal: merged.signal, timeoutMs: opts.timeoutMs, cache: 'no-store' });
    const ttfbMs = now() - t0;
    const chunks: Uint8Array[] = [];
    let got = 0;
    let firstChunkAt = 0;
    if (res.body && typeof res.body.getReader === 'function') {
      const reader = res.body.getReader();
      while (got < max) {
        const { done, value } = await reader.read();
        if (done) break;
        if (!firstChunkAt) firstChunkAt = now();
        chunks.push(value);
        got += value.byteLength;
      }
      reader.cancel().catch(() => {});
    } else {
      const buf = new Uint8Array(await res.arrayBuffer());
      firstChunkAt = now();
      chunks.push(buf.slice(0, max));
      got = Math.min(buf.byteLength, max);
    }
    const end = now();
    const bytes = new Uint8Array(got);
    let o = 0;
    for (const c of chunks) {
      const take = Math.min(c.byteLength, got - o);
      bytes.set(c.subarray(0, take), o);
      o += take;
      if (o >= got) break;
    }
    return { bytes, ttfbMs, totalMs: end - t0, status: res.status, headers: res.headers, bodyMs: end - (firstChunkAt || end) };
  } catch (err) {
    if (ctrl.signal.aborted && !opts.signal?.aborted) throw new TimeoutError(url, opts.timeoutMs);
    throw err;
  } finally {
    clearTimeout(deadline);
    merged.dispose();
  }
}

function throughput(bytes: number, ms: number): number {
  return bytes >= 16_000 && ms > 0 ? (bytes * 8 * 1000) / ms : 0;
}

export function mseSupports(codecs?: string): boolean {
  if (!codecs) return true;
  const MS = typeof window !== 'undefined' ? (window as any).ManagedMediaSource || (window as any).MediaSource : undefined;
  if (!MS?.isTypeSupported) return true; // cannot tell (tests / node): assume yes
  const video = codecs.split(',').map((c) => c.trim()).filter((c) => !/^mp4a|^ac-3|^ec-3|^opus/.test(c));
  const audio = codecs.split(',').map((c) => c.trim()).filter((c) => /^mp4a|^ac-3|^ec-3|^opus/.test(c));
  const v = video.length ? MS.isTypeSupported(`video/mp4; codecs="${video.join(',')}"`) : true;
  const a = audio.length ? MS.isTypeSupported(`audio/mp4; codecs="${audio[0]}"`) : true;
  return v && a;
}

export async function probe(c: StreamCandidate, opts: ProbeOpts = {}): Promise<ProbeResult> {
  const timeoutMs = opts.timeoutMs ?? 10_000;
  const sample = opts.sampleBytes ?? 256 * 1024;
  const base = { signal: opts.signal, headers: c.headers, timeoutMs, now: opts.now };
  const fail = (error: string, partial: Partial<ProbeResult> = {}): ProbeResult => ({
    ok: false,
    verified: 'none',
    ttfbMs: 0,
    throughputBps: 0,
    bytes: 0,
    totalMs: 0,
    error,
    ...partial,
  });
  try {
    if (c.protocol === 'progressive') {
      let r: Read;
      try {
        r = await readCapped(c.url, sample, { ...base, range: [0, sample - 1] });
      } catch (err) {
        // fetch() is subject to CORS but <video> is not. Many file hosts (including
        // some Internet Archive data nodes) omit CORS headers on GET, so verify by
        // actually loading the file in a throwaway media element instead.
        if (err instanceof TypeError && typeof document !== 'undefined' && !c.headers) return await probeMediaElement(c, timeoutMs, opts);
        throw err;
      }
      if (r.status >= 400) {
        opts.monitor?.addFailure();
        return fail(`HTTP ${r.status}`, { ttfbMs: r.ttfbMs });
      }
      const container = sniffContainer(r.bytes);
      const rangeSupport = r.status === 206 || /bytes/.test(r.headers.get('accept-ranges') || '');
      const tp = throughput(r.bytes.byteLength, r.bodyMs || r.totalMs - r.ttfbMs);
      opts.monitor?.addTransfer(r.bytes.byteLength, Math.max(1, r.bodyMs || r.totalMs - r.ttfbMs), r.ttfbMs);
      const ok = ['mp4', 'webm', 'ogg'].includes(container);
      return {
        ok,
        verified: ok ? 'media' : 'none',
        ttfbMs: r.ttfbMs,
        throughputBps: tp,
        bytes: r.bytes.byteLength,
        totalMs: r.totalMs,
        container,
        rangeSupport,
        error: ok ? undefined : `Not a video file (looks like ${container})`,
      };
    }

    if (c.protocol === 'hls') {
      const m = await readCapped(c.url, 512 * 1024, base);
      if (m.status >= 400) {
        opts.monitor?.addFailure();
        return fail(`Manifest HTTP ${m.status}`, { ttfbMs: m.ttfbMs });
      }
      opts.monitor?.addRtt(m.ttfbMs);
      const text = new TextDecoder().decode(m.bytes);
      let pl = parseM3u8(text, c.url);
      let variants: Variant[] | undefined;
      let mediaUrl = c.url;
      let codecsSupported = true;
      if (pl.type === 'master') {
        variants = pl.variants;
        const playable = variants.filter((v) => mseSupports(v.codecs));
        codecsSupported = playable.length > 0;
        if (!codecsSupported) return fail('No variant uses a codec this device can decode', { verified: 'manifest', variants, ttfbMs: m.ttfbMs, codecsSupported });
        // Verify with the cheapest variant: that is what playback will start on.
        mediaUrl = playable[0].uri;
        const mp = await readCapped(mediaUrl, 512 * 1024, base);
        if (mp.status >= 400) return fail(`Variant playlist HTTP ${mp.status}`, { verified: 'manifest', variants, ttfbMs: m.ttfbMs });
        pl = parseM3u8(new TextDecoder().decode(mp.bytes), mediaUrl);
      }
      if (pl.type !== 'media' || !pl.segments.length) return fail('Playlist has no segments', { verified: 'manifest', variants, ttfbMs: m.ttfbMs });
      const seg = pl.segments[0];
      const range: [number, number] | undefined = seg.byterange ? [seg.byterange.offset, seg.byterange.offset + Math.min(seg.byterange.length, sample) - 1] : undefined;
      // A segment's first 128 KB is enough to identify the container and sample
      // throughput; hls.js downloads the segment again, so keep this small.
      // On slow/unmeasured links (small sample budget) 16 KB still identifies TS/fMP4.
      const segSample = sample <= 48 * 1024 ? 16 * 1024 : Math.min(sample, 128 * 1024);
      const s = await readCapped(pl.initUri && !range ? pl.initUri : seg.uri, segSample, { ...base, range });
      if (s.status >= 400) return fail(`Segment HTTP ${s.status}`, { verified: 'manifest', variants, ttfbMs: m.ttfbMs });
      const container = sniffContainer(s.bytes);
      const ok = container === 'ts' || container === 'mp4';
      const bodyMs = s.bodyMs || s.totalMs - s.ttfbMs;
      opts.monitor?.addTransfer(s.bytes.byteLength, Math.max(1, bodyMs), s.ttfbMs);
      return {
        ok,
        verified: ok ? 'media' : 'manifest',
        ttfbMs: m.ttfbMs,
        throughputBps: throughput(s.bytes.byteLength, bodyMs),
        bytes: s.bytes.byteLength,
        totalMs: m.totalMs + s.totalMs,
        container,
        variants,
        codecsSupported,
        error: ok ? undefined : `Segment is not media (${container})`,
      };
    }

    // DASH: segment addressing varies wildly (templates, SegmentBase, lists), so we
    // verify the manifest and codecs here and let dash.js prove the media.
    const m = await readCapped(c.url, 1024 * 1024, base);
    if (m.status >= 400) return fail(`Manifest HTTP ${m.status}`, { ttfbMs: m.ttfbMs });
    const info = parseMpd(new TextDecoder().decode(m.bytes));
    const variants = info.representations
      .filter((r) => !r.mimeType || r.mimeType.startsWith('video'))
      .map((r) => ({ bandwidth: r.bandwidth, height: r.height, codecs: r.codecs, uri: c.url }));
    const supported = variants.some((v) => mseSupports(v.codecs));
    return {
      ok: variants.length > 0 && supported,
      verified: 'manifest',
      ttfbMs: m.ttfbMs,
      throughputBps: 0,
      bytes: m.bytes.byteLength,
      totalMs: m.totalMs,
      container: 'dash',
      variants,
      codecsSupported: supported,
      error: variants.length ? (supported ? undefined : 'Unsupported codecs') : 'No video representations',
    };
  } catch (err) {
    if (isAbort(err)) throw err;
    opts.monitor?.addFailure();
    if (err instanceof TimeoutError) return fail(`Timed out after ${err.ms} ms`);
    return fail(err instanceof Error ? err.message : String(err));
  }
}

/** Verify a progressive file by decoding its first frame in a detached <video>. */
export function probeMediaElement(c: StreamCandidate, timeoutMs: number, opts: ProbeOpts = {}): Promise<ProbeResult> {
  const now = opts.now ?? perfNow;
  return new Promise((resolve, reject) => {
    const v = document.createElement('video');
    v.muted = true;
    v.preload = 'auto';
    v.playsInline = true;
    const t0 = now();
    let metaAt = 0;
    const done = (r: ProbeResult) => {
      clearTimeout(timer);
      opts.signal?.removeEventListener('abort', onAbort);
      v.removeAttribute('src');
      v.load(); // stop the download and release the decoder
      resolve(r);
    };
    const onAbort = () => {
      clearTimeout(timer);
      v.removeAttribute('src');
      v.load();
      reject(opts.signal?.reason ?? new DOMException('Aborted', 'AbortError'));
    };
    opts.signal?.addEventListener('abort', onAbort, { once: true });
    const timer = setTimeout(() => {
      opts.monitor?.addFailure();
      done({ ok: false, verified: 'none', ttfbMs: metaAt ? metaAt - t0 : 0, throughputBps: 0, bytes: 0, totalMs: now() - t0, error: `Timed out after ${timeoutMs} ms (media element)` });
    }, timeoutMs);
    // Note: time-to-metadata spans several round trips (redirects, moov box), so it
    // is reported as ttfb for scoring but never fed to the monitor as an RTT.
    v.addEventListener('loadedmetadata', () => {
      metaAt = now();
    });
    v.addEventListener('canplay', () => {
      const end = now();
      const bufSec = v.buffered.length ? v.buffered.end(0) - v.buffered.start(0) : 0;
      const body = end - t0;
      // Buffer growth x bitrate approximates bytes received. Only trust it over a
      // meaningful window; otherwise report throughput as unknown (0).
      const bytes = c.bitrate && body > 400 && bufSec > 0.5 ? (bufSec * c.bitrate) / 8 : 0;
      if (bytes) opts.monitor?.addTransfer(bytes, body);
      done({
        ok: v.videoHeight > 0 || v.videoWidth > 0 || v.duration > 0,
        verified: 'media',
        ttfbMs: (metaAt || end) - t0,
        throughputBps: bytes >= 16_000 ? (bytes * 8 * 1000) / body : 0,
        bytes: Math.round(bytes),
        totalMs: end - t0,
        container: 'media-element',
        rangeSupport: v.seekable.length > 0 && v.seekable.end(0) > 0,
      });
    });
    v.addEventListener('error', () => {
      opts.monitor?.addFailure();
      done({ ok: false, verified: 'none', ttfbMs: 0, throughputBps: 0, bytes: 0, totalMs: now() - t0, error: `Media element error ${v.error?.code ?? ''}`.trim() });
    });
    v.src = c.url;
  });
}
