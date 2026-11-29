/**
 * Universal link inspection. Given any URL, work out what it is before choosing
 * a player: media type, container/codecs, quality levels, audio tracks,
 * subtitles, live vs on-demand, DRM, size, range support, and whether it needs
 * a login. Nothing is guessed from the file extension alone when the bytes can
 * be read.
 *
 * Safety: only http(s) is accepted; credentials embedded in a URL are stripped
 * and offered as a header instead; http links can't play inside a secure app
 * (mixed content) and are reported as such. There is no OpenStream backend: every
 * request goes from the user's own device to the link's host, so there is no
 * server that could be steered into an internal network (SSRF). Private-network
 * links (a NAS at home) are allowed because they are the user's own.
 */
import { readCapped } from '../sources/probe';
import { parseM3u8, parseMpd, sniffContainer } from '../sources/hlsParse';
import { guessProtocol } from '../providers/direct';

export interface LinkTrack {
  name: string;
  lang?: string;
  uri?: string;
}

export interface LinkReport {
  url: string;
  ok: boolean;
  kind: 'video' | 'audio' | 'unknown';
  protocol: 'hls' | 'dash' | 'progressive';
  format?: string;
  mime?: string;
  levels: { height?: number; bandwidth: number; codecs?: string }[];
  audioTracks: LinkTrack[];
  subtitles: LinkTrack[];
  durationSec?: number;
  sizeBytes?: number;
  rangeSupport?: boolean;
  live?: boolean;
  drm?: string;
  needsAuth?: boolean;
  /** Bytes could not be read cross-origin; checked by loading it in a media element instead. */
  corsBlocked?: boolean;
  /** Something to tell the user even when playable. */
  notes: string[];
  error?: string;
}

export interface SafeUrl {
  url?: string;
  /** Basic-auth credentials moved out of the URL. */
  authHeader?: string;
  error?: string;
}

export function sanitizeUrl(raw: string): SafeUrl {
  let u: URL;
  try {
    u = new URL(raw.trim());
  } catch {
    return { error: "That doesn't look like a web address." };
  }
  if (u.protocol !== 'https:' && u.protocol !== 'http:') return { error: `“${u.protocol}” links can't be played. Use an http(s) link.` };
  let authHeader: string | undefined;
  if (u.username || u.password) {
    authHeader = `Basic ${btoa(`${decodeURIComponent(u.username)}:${decodeURIComponent(u.password)}`)}`;
    u.username = '';
    u.password = '';
  }
  const secure = typeof location !== 'undefined' && location.protocol === 'https:';
  if (secure && u.protocol === 'http:' && !isLocalHost(u.hostname))
    return { url: u.toString(), authHeader, error: 'This is an insecure http:// link. Browsers block insecure media inside a secure app — use the https:// version of the link.' };
  return { url: u.toString(), authHeader };
}

export function isLocalHost(h: string) {
  return h === 'localhost' || h.endsWith('.local') || /^(127\.|10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.|\[?::1\]?$)/.test(h);
}

const AUDIO_EXT = /\.(mp3|m4a|aac|oga|ogg|opus|flac|wav|weba)(\?|#|$)/i;

/** Redact secrets for display/logging: tokens in query strings. */
export function redactUrl(url: string): string {
  try {
    const u = new URL(url);
    for (const k of [...u.searchParams.keys()]) if (/token|key|sig|signature|auth|session|password|secret|expires|policy/i.test(k)) u.searchParams.set(k, '•••');
    u.username = '';
    u.password = '';
    return u.toString();
  } catch {
    return url;
  }
}

function mediaElementCheck(url: string, timeoutMs = 12_000): Promise<{ duration?: number; width: number; height: number } | null> {
  return new Promise((resolve) => {
    if (typeof document === 'undefined') return resolve(null);
    const v = document.createElement('video');
    v.muted = true;
    v.preload = 'metadata';
    const done = (r: { duration?: number; width: number; height: number } | null) => {
      clearTimeout(t);
      v.removeAttribute('src');
      v.load();
      resolve(r);
    };
    const t = setTimeout(() => done(null), timeoutMs);
    v.addEventListener('loadedmetadata', () => done({ duration: isFinite(v.duration) ? v.duration : undefined, width: v.videoWidth, height: v.videoHeight }));
    v.addEventListener('error', () => done(null));
    v.src = url;
  });
}

export async function inspectLink(raw: string, opts: { auth?: string; signal?: AbortSignal } = {}): Promise<LinkReport> {
  const safe = sanitizeUrl(raw);
  const base: LinkReport = { url: safe.url || raw, ok: false, kind: 'unknown', protocol: guessProtocol(safe.url || raw), levels: [], audioTracks: [], subtitles: [], notes: [] };
  if (!safe.url || safe.error) return { ...base, error: safe.error };
  const url = safe.url;
  const auth = opts.auth || safe.authHeader;
  const headers: Record<string, string> = auth ? { Authorization: auth } : {};
  let bytes: Uint8Array | null = null;
  let contentType = '';
  try {
    const r = await readCapped(url, 256 * 1024, { headers, range: base.protocol === 'progressive' ? [0, 65_535] : undefined, signal: opts.signal, timeoutMs: 15_000 });
    if (r.status === 401 || r.status === 403) return { ...base, needsAuth: true, error: r.status === 401 ? 'This link needs a login.' : 'Access to this link was refused (403). It may need a login or may have expired.' };
    if (r.status === 404 || r.status === 410) return { ...base, error: `The link doesn't exist any more (HTTP ${r.status}).` };
    if (r.status >= 400) return { ...base, error: `The server answered HTTP ${r.status}.` };
    bytes = r.bytes;
    contentType = (r.headers.get('content-type') || '').toLowerCase();
    base.rangeSupport = r.status === 206 || /bytes/.test(r.headers.get('accept-ranges') || '');
    const cr = r.headers.get('content-range');
    base.sizeBytes = cr ? Number(cr.split('/')[1]) || undefined : Number(r.headers.get('content-length')) || undefined;
  } catch (e) {
    if (opts.signal?.aborted) throw e;
    base.corsBlocked = true;
  }

  // Re-classify from what the server actually sent.
  if (bytes) {
    const sniff = sniffContainer(bytes);
    if (sniff === 'hls' || contentType.includes('mpegurl')) base.protocol = 'hls';
    else if (sniff === 'dash' || contentType.includes('dash+xml')) base.protocol = 'dash';
    else if (sniff === 'html') return { ...base, error: "That's a web page, not a media file. Use the direct link to the video or audio itself." };
    else base.protocol = 'progressive';
    base.mime = contentType.split(';')[0] || undefined;

    if (base.protocol === 'hls') {
      const text = new TextDecoder().decode(bytes);
      if (/#EXT-X-(SESSION-)?KEY:.*(SAMPLE-AES|com\.widevine|com\.apple\.streamingkeydelivery|com\.microsoft\.playready)/i.test(text))
        return { ...base, drm: 'DRM-protected', error: 'This stream is DRM-protected. Protected streams can only be played by the service that owns them.' };
      const pl = parseM3u8(text, url);
      for (const line of text.split(/\r?\n/)) {
        if (!line.startsWith('#EXT-X-MEDIA:')) continue;
        const name = line.match(/NAME="([^"]*)"/)?.[1] || 'Track';
        const lang = line.match(/LANGUAGE="([^"]*)"/)?.[1];
        const uri = line.match(/URI="([^"]*)"/)?.[1];
        if (/TYPE=AUDIO/.test(line)) base.audioTracks.push({ name, lang, uri });
        if (/TYPE=SUBTITLES/.test(line)) base.subtitles.push({ name, lang, uri });
      }
      if (pl.type === 'master') {
        base.levels = pl.variants.map((v) => ({ height: v.height, bandwidth: v.bandwidth, codecs: v.codecs }));
        // Audio-only: no variant declares a resolution or a video codec.
        const videoCodec = /avc|hvc|hev|av01|vp0?9|vp8/;
        base.kind = pl.variants.every((v) => !v.height && !(v.codecs && videoCodec.test(v.codecs))) ? 'audio' : 'video';
      } else {
        base.live = !pl.ended;
        base.durationSec = pl.ended ? pl.segments.reduce((s, x) => s + x.duration, 0) : undefined;
        base.kind = /\.(aac|mp3)(\?|$)/i.test(pl.segments[0]?.uri || '') ? 'audio' : 'video';
      }
      if (pl.type === 'master') {
        // Live or not: look at the first variant.
        try {
          const v = await readCapped(pl.variants[0].uri, 256 * 1024, { headers, signal: opts.signal, timeoutMs: 10_000 });
          const media = parseM3u8(new TextDecoder().decode(v.bytes), pl.variants[0].uri);
          if (media.type === 'media') {
            base.live = !media.ended;
            base.durationSec = media.ended ? media.segments.reduce((s, x) => s + x.duration, 0) : undefined;
          }
        } catch {
          /* fine: unknown */
        }
      }
      base.format = `HLS${base.live ? ' (live)' : ''}${base.levels.length ? `, ${base.levels.length} qualities` : ''}`;
      return { ...base, ok: true };
    }
    if (base.protocol === 'dash') {
      const text = new TextDecoder().decode(bytes);
      if (/<ContentProtection\b/i.test(text)) return { ...base, drm: 'DRM-protected', error: 'This stream is DRM-protected. Protected streams can only be played by the service that owns them.' };
      const info = parseMpd(text);
      const vids = info.representations.filter((r) => !r.mimeType || r.mimeType.startsWith('video') || r.height);
      base.levels = vids.map((r) => ({ height: r.height, bandwidth: r.bandwidth, codecs: r.codecs }));
      base.audioTracks = [...text.matchAll(/<AdaptationSet[^>]*(?:contentType="audio"|mimeType="audio\/[^"]*")[^>]*>/g)].map((m, i) => ({ name: m[0].match(/lang="([^"]*)"/)?.[1] || `Audio ${i + 1}`, lang: m[0].match(/lang="([^"]*)"/)?.[1] }));
      base.subtitles = [...text.matchAll(/<AdaptationSet[^>]*(?:contentType="text"|mimeType="(?:text\/vtt|application\/ttml\+xml)")[^>]*>/g)].map((m, i) => ({ name: m[0].match(/lang="([^"]*)"/)?.[1] || `Subtitles ${i + 1}`, lang: m[0].match(/lang="([^"]*)"/)?.[1] }));
      base.kind = base.levels.length ? 'video' : 'audio';
      base.durationSec = info.durationSec;
      base.live = /type="dynamic"/.test(text);
      base.format = `DASH${base.live ? ' (live)' : ''}, ${base.levels.length} qualities`;
      return { ...base, ok: true };
    }
    // Progressive: container from the bytes, audio-only from the mime or container.
    base.format = { mp4: 'MP4', webm: 'WebM', ogg: 'Ogg', ts: 'MPEG-TS' }[sniff as string] || (contentType.includes('mpeg') || AUDIO_EXT.test(url) ? 'Audio file' : base.mime || 'File');
    if (contentType.startsWith('audio/') || (bytes[0] === 0x49 && bytes[1] === 0x44 && bytes[2] === 0x33) || (bytes[0] === 0xff && (bytes[1] & 0xe0) === 0xe0) || String.fromCharCode(...bytes.slice(0, 4)) === 'fLaC') base.kind = 'audio';
    if (!base.rangeSupport) base.notes.push("The server doesn't support resuming; seeking and downloads restart from the beginning.");
  }
  if (base.protocol !== 'progressive') {
    // Couldn't read a manifest cross-origin: the HLS/DASH players need CORS.
    return { ...base, error: "This stream's server doesn't allow other apps to read it (no CORS). It can only be played on the site that published it." };
  }
  // Final word for files: actually load metadata in a media element (works without CORS).
  const m = await mediaElementCheck(url);
  if (!m) return { ...base, error: bytes ? "This file's format isn't supported on this device." : "Couldn't open the link. It may need a login, be expired, or block other apps." };
  base.durationSec = m.duration;
  if (m.width === 0 && m.height === 0) base.kind = 'audio';
  else {
    base.kind = 'video';
    base.levels = [{ height: m.height, bandwidth: base.sizeBytes && m.duration ? Math.round((base.sizeBytes * 8) / m.duration) : 0 }];
  }
  if (base.corsBlocked) base.notes.push("The server doesn't allow other apps to read the file directly, so it can be played but not downloaded.");
  if (auth && base.kind) base.notes.push('Direct files are played without your login header; use a link with a token in it if the server requires one.');
  return { ...base, ok: true, format: base.format || (base.kind === 'audio' ? 'Audio file' : 'Video file') };
}
