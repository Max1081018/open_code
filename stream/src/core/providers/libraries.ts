/**
 * Free, openly licensed media libraries with public APIs (both checked to send
 * CORS headers for their APIs):
 *
 *  - Wikimedia Commons: public-domain and Creative Commons films, documentaries
 *    and audio. Commons pre-encodes every video into a ladder with exact
 *    bitrates (e.g. Nosferatu: 240p VP9 at 175 kb/s ... 1080p at 3.1 Mb/s) plus a
 *    DASH manifest, so it is ideal on 100–300 KB/s links. Files on
 *    upload.wikimedia.org allow CORS, so they can be downloaded; each file's
 *    licence comes from the API and is shown.
 *  - NASA Image and Video Library: US-government public-domain video with
 *    several MP4 renditions. Media files do not send CORS headers, so they play
 *    (and are verified via the media element) but cannot be saved in-app.
 */
import type { ContentRef, StreamCandidate, Title } from '../types';
import { ProviderError } from '../types';
import { getJson } from '../net/http';
import { cached } from '../store/kv';
import { bestSimilarity } from '../text';
import { indexTitles } from '../offline/titleIndex';
import type { ProviderAdapter } from './types';

// ---------------- Wikimedia Commons ----------------

const COMMONS = 'https://commons.wikimedia.org/w/api.php';
// Wikimedia asks browser clients to identify themselves with this header (their
// API allows it in CORS). Generic: it names the software, not the user.
const WM_HEADERS = { 'Api-User-Agent': 'OpenStream/0.2 (open-source media player)' };

interface CommonsDerivative {
  src: string;
  type: string;
  width?: number;
  height?: number;
  bandwidth?: number;
}

interface CommonsInfo {
  url: string;
  size: number;
  mime: string;
  mediatype?: string;
  duration?: number;
  derivatives?: CommonsDerivative[];
  thumburl?: string;
  extmetadata?: Record<string, { value: string }>;
}

const strip = (s?: string) => (s || '').replace(/<[^>]+>/g, ' ').replace(/&[a-z]+;/g, ' ').replace(/\s+/g, ' ').trim();

export function commonsTitleName(file: string) {
  return file
    .replace(/^File:/, '')
    .replace(/\.(webm|ogv|ogg|oga|opus|mp4|mpg|mpeg|mov|flac|wav|mp3)$/i, '')
    .replace(/_/g, ' ')
    .trim();
}

export async function commonsSearch(query: string, kind: 'video' | 'audio', signal?: AbortSignal, limit = 15): Promise<{ file: string; info: CommonsInfo }[]> {
  const p = new URLSearchParams({
    action: 'query',
    format: 'json',
    origin: '*',
    generator: 'search',
    gsrsearch: `filetype:${kind} ${query}`,
    gsrnamespace: '6',
    gsrlimit: String(limit),
    prop: kind === 'video' ? 'videoinfo' : 'imageinfo',
    [kind === 'video' ? 'viprop' : 'iiprop']: 'url|size|mime|mediatype|derivatives|extmetadata',
    [kind === 'video' ? 'viurlwidth' : 'iiurlwidth']: '320',
  });
  const url = `${COMMONS}?${p}`;
  const d = await cached(`commons:${url}`, 12 * 3600_000, () =>
    getJson<any>(url, { signal, timeoutMs: 10_000, headers: WM_HEADERS }).catch((e) => {
      // 429s come back without CORS headers, so the browser reports "Failed to fetch".
      throw new ProviderError('unavailable', `Wikimedia Commons is rate-limiting or unreachable (${e instanceof Error ? e.message : e})`);
    }),
  );
  const pages = Object.values(d?.query?.pages || {}) as any[];
  return pages
    .sort((a, b) => (a.index ?? 0) - (b.index ?? 0))
    .map((pg) => ({ file: pg.title as string, info: (pg.videoinfo || pg.imageinfo || [])[0] as CommonsInfo }))
    .filter((x) => x.info);
}

export function commonsLicense(info: CommonsInfo) {
  return strip(info.extmetadata?.LicenseShortName?.value) || 'See file page';
}

/** Whether a Commons licence permits keeping a personal copy (all free licences do). */
export function commonsLicenceAllowsCopy(lic: string) {
  return /public domain|pd|cc0|cc[- ]by|cc[- ]by-sa|gfdl|attribution/i.test(lic);
}

export function commonsToTitle(file: string, info: CommonsInfo): Title {
  const em = info.extmetadata || {};
  // "Night of the Living Dead (1968)" → title + year, so the same film from other
  // sources (TMDB, Internet Archive, your server) merges into one title.
  const name = commonsTitleName(file);
  const inName = name.match(/\s*\((18|19|20)\d{2}\)\s*$/);
  const y = inName ? parseInt(inName[0].replace(/\D/g, ''), 10) : parseInt(strip(em.DateTimeOriginal?.value).match(/\b(18|19|20)\d{2}\b/)?.[0] || '', 10);
  return {
    key: `commons:${file}`,
    kind: 'movie',
    title: inName ? name.slice(0, inName.index).trim() : name,
    year: Number.isFinite(y) ? y : undefined,
    overview: strip(em.ImageDescription?.value).slice(0, 600),
    poster: info.thumburl || null,
    libraryId: file,
    source: 'commons',
  };
}

export function commonsCandidates(file: string, info: CommonsInfo): StreamCandidate[] {
  const lic = commonsLicense(info);
  const canCopy = commonsLicenceAllowsCopy(lic);
  const derivs = (info.derivatives || []).filter((d) => d.type.startsWith('video/webm') || d.type.startsWith('video/mp4'));
  const ladder: StreamCandidate[] = derivs
    .filter((d) => (d.bandwidth ?? 0) > 0)
    .sort((a, b) => (a.bandwidth || 0) - (b.bandwidth || 0))
    .map((d) => ({
      id: `commons:${file}:${d.height}`,
      providerId: 'commons',
      providerName: 'Wikimedia Commons',
      url: d.src,
      protocol: 'progressive' as const,
      label: `${d.height}p ${/vp9/.test(d.type) ? 'VP9' : /av01|av1/.test(d.type) ? 'AV1' : 'WebM'}`,
      mimeType: d.type.split(';')[0],
      height: d.height,
      bitrate: d.bandwidth,
      durationSec: info.duration,
      subtitles: [],
      download: canCopy ? { url: d.src, label: `${d.height}p`, resumable: true, height: d.height, bitrate: d.bandwidth, sizeBytes: info.duration && d.bandwidth ? Math.round((info.duration * d.bandwidth) / 8) : undefined, mime: d.type.split(';')[0], permission: lic } : undefined,
    }));
  const out: StreamCandidate[] = [];
  if (ladder.length) {
    const best = ladder[ladder.length - 1];
    out.push({ ...best, id: `commons:${file}:ladder`, label: `Encoded ladder up to ${best.height}p`, variants: ladder, notes: [`Licence: ${lic}`] });
  }
  const dash = (info.derivatives || []).find((d) => d.type.includes('dash'));
  if (dash) out.push({ id: `commons:${file}:dash`, providerId: 'commons', providerName: 'Wikimedia Commons', url: dash.src, protocol: 'dash', label: 'Adaptive (DASH)', durationSec: info.duration, subtitles: [], notes: [`Licence: ${lic}`] });
  if (!out.length && /^video\//.test(info.mime))
    out.push({ id: `commons:${file}:orig`, providerId: 'commons', providerName: 'Wikimedia Commons', url: info.url, protocol: 'progressive', label: 'Original file', mimeType: info.mime, sizeBytes: info.size, subtitles: [], download: canCopy ? { url: info.url, label: 'Original', resumable: true, sizeBytes: info.size, mime: info.mime, permission: lic } : undefined });
  return out;
}

async function commonsFind(ref: ContentRef, signal: AbortSignal) {
  if (ref.libraryId?.startsWith('File:')) {
    const hits = await commonsSearch(`"${commonsTitleName(ref.libraryId)}"`, 'video', signal, 5);
    return hits.find((h) => h.file === ref.libraryId) || hits[0];
  }
  const hits = await commonsSearch(ref.title + (ref.year ? ` ${ref.year}` : ''), 'video', signal, 12);
  let best: { h: (typeof hits)[number]; score: number } | null = null;
  for (const h of hits) {
    const name = commonsTitleName(h.file).replace(/\(?\b(18|19|20)\d{2}\b\)?/g, '').trim();
    let sc = bestSimilarity(name, [ref.title, ...(ref.altTitles || [])]);
    if (ref.year && h.file.includes(String(ref.year))) sc += 0.1;
    // Trailers and clips are not the film.
    if (/trailer|clip|excerpt|scene|teaser/i.test(h.file)) sc -= 0.3;
    if ((h.info.duration ?? 0) > 0 && (h.info.duration ?? 0) < 600 && ref.kind === 'movie') sc -= 0.2;
    if (!best || sc > best.score) best = { h, score: sc };
  }
  return best && best.score >= 0.85 ? best.h : undefined;
}

export const commonsProvider: ProviderAdapter = {
  id: 'commons',
  name: 'Wikimedia Commons',
  description: 'Public-domain and Creative Commons films, documentaries and recordings, pre-encoded at bitrates down to ~175 kb/s.',
  legal: 'Every file carries its licence (public domain or a free licence), shown with the source.',
  capabilities: { movies: true, tv: false, search: true, subtitles: false, adaptive: true },
  timeoutMs: 10_000,
  isConfigured: () => true,
  async resolve(ref, ctx) {
    if (ref.url || ref.kind === 'tv') return [];
    const h = await commonsFind(ref, ctx.signal);
    if (!h) throw new ProviderError('not-found', 'No matching free file on Commons');
    return commonsCandidates(h.file, h.info);
  },
  async search(query, signal) {
    const out = (await commonsSearch(query, 'video', signal, 10)).filter((h) => (h.info.duration ?? 601) > 600).map((h) => commonsToTitle(h.file, h.info));
    void indexTitles(out);
    return out;
  },
};

export async function commonsDetails(file: string, signal?: AbortSignal) {
  const hits = await commonsSearch(`"${commonsTitleName(file)}"`, 'video', signal, 5);
  const h = hits.find((x) => x.file === file) || hits[0];
  if (!h) throw new Error('File not found on Wikimedia Commons');
  return { title: commonsToTitle(h.file, h.info), license: commonsLicense(h.info) };
}

// ---------------- NASA ----------------

const NASA = 'https://images-api.nasa.gov';

interface NasaItem {
  href: string;
  data: { nasa_id: string; title: string; description?: string; date_created?: string; center?: string }[];
  links?: { href: string; rel: string }[];
}

export async function nasaSearch(query: string, signal?: AbortSignal): Promise<NasaItem[]> {
  const url = `${NASA}/search?q=${encodeURIComponent(query)}&media_type=video`;
  const d = await cached(`nasa:${url}`, 12 * 3600_000, () => getJson<{ collection: { items: NasaItem[] } }>(url, { signal, timeoutMs: 10_000 }));
  return d.collection.items;
}

export function nasaToTitle(it: NasaItem): Title {
  const d = it.data[0];
  return {
    key: `nasa:${d.nasa_id}`,
    kind: 'movie',
    title: d.title,
    year: d.date_created ? +d.date_created.slice(0, 4) : undefined,
    overview: strip(d.description).slice(0, 600),
    poster: it.links?.find((l) => l.rel === 'preview')?.href?.replace(/^http:/, 'https:') || null,
    libraryId: d.nasa_id,
    source: 'nasa',
  };
}

const NASA_RANK: Record<string, number> = { mobile: 0, small: 1, preview: 1, medium: 2, large: 3, orig: 4 };

export function nasaCandidates(id: string, files: string[]): StreamCandidate[] {
  const mp4 = files
    .map((f) => f.replace(/^http:/, 'https:'))
    .filter((f) => /~(mobile|small|medium|large|orig|preview)\.mp4$/i.test(f))
    .map((f) => ({ f, k: f.match(/~(\w+)\.mp4$/i)![1].toLowerCase() }))
    .sort((a, b) => (NASA_RANK[a.k] ?? 2) - (NASA_RANK[b.k] ?? 2));
  if (!mp4.length) return [];
  const variants = mp4.map(({ f, k }) => ({ id: `nasa:${id}:${k}`, providerId: 'nasa', providerName: 'NASA', url: f, protocol: 'progressive' as const, label: k === 'orig' ? 'Original' : k, mimeType: 'video/mp4', subtitles: [] }));
  // Bitrates aren't published; start low (the player steps up on a healthy link).
  const start = variants[0];
  return [{ ...start, id: `nasa:${id}:ladder`, label: `MP4 renditions (${variants.map((v) => v.label).join(', ')})`, variants, notes: ['US government work: public domain'] }];
}

export const nasaProvider: ProviderAdapter = {
  id: 'nasa',
  name: 'NASA',
  description: 'NASA Image and Video Library: public-domain space and science video.',
  legal: 'Works of the US federal government are in the public domain.',
  capabilities: { movies: true, tv: false, search: true, subtitles: false, adaptive: false },
  timeoutMs: 10_000,
  isConfigured: () => true,
  async resolve(ref, ctx) {
    if (ref.url || ref.kind === 'tv') return [];
    let id = ref.libraryId && !ref.libraryId.startsWith('File:') ? ref.libraryId : undefined;
    if (!id) {
      const items = await nasaSearch(ref.title, ctx.signal);
      const m = items.find((it) => bestSimilarity(it.data[0].title, [ref.title, ...(ref.altTitles || [])]) >= 0.9);
      if (!m) throw new ProviderError('not-found', 'Not in the NASA library');
      id = m.data[0].nasa_id;
    }
    const files = await cached(`nasa:asset:${id}`, 24 * 3600_000, () => getJson<string[]>(`https://images-assets.nasa.gov/video/${encodeURIComponent(id!)}/collection.json`, { signal: ctx.signal, timeoutMs: 10_000 }));
    const c = nasaCandidates(id, files);
    if (!c.length) throw new ProviderError('unsupported', 'No browser-playable rendition');
    return c;
  },
  async search(query, signal) {
    const out = (await nasaSearch(query, signal)).slice(0, 12).map(nasaToTitle);
    void indexTitles(out);
    return out;
  },
};

export async function nasaDetails(id: string, signal?: AbortSignal): Promise<Title> {
  const items = await nasaSearch(id, signal);
  const it = items.find((x) => x.data[0].nasa_id === id) || items[0];
  if (!it) throw new Error('Not found in the NASA library');
  return nasaToTitle(it);
}
