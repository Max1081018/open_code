/**
 * Internet Archive: public-domain and openly licensed films and TV.
 *
 * Verified behaviour (Nov 2026):
 *  - advancedsearch.php and /metadata/{id} return JSON with Access-Control-Allow-Origin: *
 *  - files are served with byte-range support and CORS from the item's data nodes
 *    (metadata.d1 / metadata.d2), so we can skip the /download redirect and pick
 *    the faster mirror after probing both.
 *  - most items carry several derivatives of the same video (e.g. "Night.mp4" at
 *    480p h.264 and "*_512kb.mp4" at 240p) which become a progressive quality ladder.
 *
 * Results are restricted to IA's curated public-domain collections or items whose
 * licence URL declares public domain / Creative Commons.
 */
import type { ContentRef, Episode, StreamCandidate, SubtitleTrack, Title } from '../types';
import { ProviderError } from '../types';
import { getJson } from '../net/http';
import { cached } from '../store/kv';
import { indexTitles } from '../offline/titleIndex';
import { bestSimilarity, normalize } from '../text';
import type { ProviderAdapter, ResolveContext } from './types';

const SEARCH = 'https://archive.org/advancedsearch.php';
const META = 'https://archive.org/metadata/';
const LEGAL_COLLECTIONS = [
  'feature_films',
  'classic_tv',
  'Film_Noir',
  'SciFi_Horror',
  'silent_films',
  'classic_cartoons',
  'prelinger',
  'short_films',
];
export const LEGAL_FILTER = `(collection:(${LEGAL_COLLECTIONS.join(' OR ')}) OR licenseurl:(*publicdomain* OR *creativecommons*))`;

export interface IaDoc {
  identifier: string;
  title?: string | string[];
  year?: number | string;
  downloads?: number;
  description?: string | string[];
  collection?: string | string[];
}

export interface IaFile {
  name: string;
  format?: string;
  size?: string;
  height?: string;
  width?: string;
  length?: string;
  source?: string;
  original?: string;
}

export interface IaMetadata {
  server?: string;
  d1?: string;
  d2?: string;
  dir?: string;
  files: IaFile[];
  metadata: { identifier: string; title?: string | string[]; year?: string; date?: string; description?: string | string[]; collection?: string | string[]; subject?: string | string[]; licenseurl?: string; runtime?: string };
}

const first = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);

export function iaThumb(id: string) {
  return `https://archive.org/services/img/${encodeURIComponent(id)}`;
}

export function docToTitle(d: IaDoc): Title {
  const year = d.year != null ? parseInt(String(d.year), 10) : undefined;
  const coll = ([] as string[]).concat(d.collection || []);
  return {
    key: `ia:${d.identifier}`,
    kind: coll.includes('classic_tv') ? 'tv' : 'movie',
    title: first(d.title) || d.identifier,
    year: Number.isFinite(year) ? year : undefined,
    overview: stripHtml(first(d.description) || '').slice(0, 600),
    poster: iaThumb(d.identifier),
    backdrop: null,
    popularity: d.downloads,
    iaId: d.identifier,
    source: 'ia',
  };
}

export function stripHtml(s: string) {
  return s.replace(/<[^>]+>/g, ' ').replace(/&nbsp;/g, ' ').replace(/&amp;/g, '&').replace(/\s+/g, ' ').trim();
}

function q(s: string) {
  return s.replace(/["\\:()[\]{}^~*?]/g, ' ').trim();
}

export async function iaSearch(query: string, opts: { rows?: number; signal?: AbortSignal; extra?: string; sort?: string } = {}): Promise<IaDoc[]> {
  const parts = [`mediatype:(movies)`, LEGAL_FILTER];
  if (query) parts.unshift(`(title:(${q(query)}) OR subject:(${q(query)}))`);
  if (opts.extra) parts.push(opts.extra);
  // The Archive flags low-quality / spammy uploads with "deemphasize".
  parts.push('-collection:(deemphasize)');
  const params = new URLSearchParams({ q: parts.join(' AND '), rows: String(opts.rows ?? 20), output: 'json' });
  ['identifier', 'title', 'year', 'downloads', 'description', 'collection'].forEach((f) => params.append('fl[]', f));
  params.append('sort[]', opts.sort ?? 'downloads desc');
  const url = `${SEARCH}?${params}`;
  const data = await cached(`ia:s:${url}`, 6 * 3600_000, () =>
    getJson<{ response: { docs: IaDoc[] } }>(url, { signal: opts.signal, timeoutMs: 9000 }),
  );
  return data.response.docs;
}

export function iaMetadata(id: string, signal?: AbortSignal): Promise<IaMetadata> {
  return cached(`ia:m:${id}`, 6 * 3600_000, async () => {
    const m = await getJson<IaMetadata>(META + encodeURIComponent(id), { signal, timeoutMs: 9000 });
    if (!m || !m.files) throw new ProviderError('not-found', `Internet Archive item ${id} not found`);
    return m;
  });
}

// ---------- file analysis ----------

const VIDEO_EXT = /\.(mp4|m4v|webm|ogv)$/i;

interface VideoFile {
  name: string;
  base: string;
  ext: string;
  height: number;
  size: number;
  length: number;
  format: string;
}

function lengthSeconds(l?: string): number {
  if (!l) return 0;
  if (l.includes(':')) return l.split(':').reduce((a, p) => a * 60 + parseFloat(p), 0);
  return parseFloat(l) || 0;
}

/** "Night_512kb.mp4" and "Night.mp4" share base "night". */
export function baseName(name: string): string {
  return name
    .replace(VIDEO_EXT, '')
    .replace(/[_.-]?(512kb|256kb|1mb|2mb|hq|lq|mpeg4|h264|ia)$/i, '')
    .toLowerCase();
}

export function videoFiles(files: IaFile[]): VideoFile[] {
  return files
    .filter((f) => VIDEO_EXT.test(f.name))
    .map((f) => ({
      name: f.name,
      base: baseName(f.name),
      ext: f.name.split('.').pop()!.toLowerCase(),
      height: parseInt(f.height || '', 10) || (/512kb/i.test(f.name) ? 240 : 0),
      size: parseInt(f.size || '', 10) || 0,
      length: lengthSeconds(f.length),
      format: f.format || '',
    }));
}

/** Group renditions of the same video and drop trailers/samples far shorter than the main feature. */
export function groupVideos(files: IaFile[]): { base: string; length: number; renditions: VideoFile[] }[] {
  const vids = videoFiles(files);
  const groups = new Map<string, VideoFile[]>();
  for (const v of vids) groups.set(v.base, [...(groups.get(v.base) || []), v]);
  const out = [...groups.entries()].map(([base, renditions]) => ({
    base,
    length: Math.max(...renditions.map((r) => r.length)),
    renditions: renditions.sort((a, b) => a.height - b.height || a.size - b.size),
  }));
  const longest = Math.max(0, ...out.map((g) => g.length));
  return out.filter((g) => !longest || g.length >= Math.min(longest * 0.25, 600)).sort((a, b) => a.base.localeCompare(b.base, undefined, { numeric: true }));
}

/** Episode number detection in file names: S01E02, 1x02, "Episode 2", "ep02". */
export function episodeFromName(name: string): { season?: number; episode?: number } {
  const se = name.match(/s(\d{1,2})[ ._-]?e(\d{1,3})/i) || name.match(/(\d{1,2})x(\d{2,3})/);
  if (se) return { season: +se[1], episode: +se[2] };
  const ep = name.match(/(?:episode|ep)[ ._-]?(\d{1,3})/i);
  if (ep) return { episode: +ep[1] };
  return {};
}

/**
 * Treat an item as a series only when it really looks like one: a classic_tv
 * item, or several files named like episodes. DVD rips split into VTS_01_1..3
 * are parts of one film, not episodes.
 */
export function iaEpisodes(meta: IaMetadata): Episode[] {
  const groups = groupVideos(meta.files);
  if (groups.length < 2) return [];
  const coll = ([] as string[]).concat(meta.metadata.collection || []);
  const episodic = groups.filter((g) => episodeFromName(g.base).episode != null).length >= 2;
  if (!coll.includes('classic_tv') && !episodic) return [];
  return groups.map((g, i) => {
    const parsed = episodeFromName(g.base);
    return {
      season: parsed.season ?? 1,
      episode: parsed.episode ?? i + 1,
      title: g.renditions[0].name.replace(VIDEO_EXT, '').replace(/[_.]+/g, ' '),
      runtime: Math.round(g.length / 60) || undefined,
      sourceRef: g.base,
    };
  });
}

function canPlay(ext: string): boolean {
  if (typeof document === 'undefined') return ext === 'mp4' || ext === 'webm';
  const v = document.createElement('video');
  const type = ext === 'ogv' ? 'video/ogg' : ext === 'webm' ? 'video/webm' : 'video/mp4';
  return v.canPlayType(type) !== '';
}

function mirrors(meta: IaMetadata, id: string): string[] {
  const out: string[] = [];
  for (const host of [meta.d1, meta.d2]) if (host && meta.dir) out.push(`https://${host}${meta.dir}/`);
  out.push(`https://archive.org/download/${encodeURIComponent(id)}/`);
  return [...new Set(out)];
}

function subtitlesFor(meta: IaMetadata, id: string, base: string): SubtitleTrack[] {
  const subs = meta.files.filter((f) => /\.(srt|vtt)$/i.test(f.name));
  // Prefer subtitles named after this video; fall back to all item subtitles.
  const matching = subs.filter((s) => s.name.toLowerCase().startsWith(base));
  return (matching.length ? matching : subs).map((s) => {
    const lang = s.name.match(/[._-]([a-z]{2,3})\.(?:asr\.)?(srt|vtt)$/i)?.[1];
    const auto = /\.asr\./i.test(s.name);
    return {
      id: `ia:${id}:${s.name}`,
      label: `${lang ? lang.toUpperCase() : 'Subtitles'}${auto ? ' (auto-generated)' : ''}`,
      lang: lang?.toLowerCase(),
      url: `https://archive.org/download/${encodeURIComponent(id)}/${encodeURIComponent(s.name)}`,
      format: s.name.toLowerCase().endsWith('.vtt') ? 'vtt' : 'srt',
    } as SubtitleTrack;
  });
}

export function candidatesFromMetadata(id: string, meta: IaMetadata, ref: Pick<ContentRef, 'sourceRef' | 'season' | 'episode' | 'kind'>): StreamCandidate[] {
  const groups = groupVideos(meta.files);
  if (!groups.length) return [];
  let group = groups[0];
  if (ref.sourceRef) group = groups.find((g) => g.base === ref.sourceRef) || group;
  else if (ref.kind === 'tv' && ref.episode != null) {
    group =
      groups.find((g) => {
        const e = episodeFromName(g.base);
        return e.episode === ref.episode && (e.season == null || e.season === ref.season);
      }) || (groups.length > 1 ? groups[ref.episode - 1] : undefined) || group;
  } else {
    group = groups.reduce((a, b) => (b.length > a.length ? b : a));
  }
  let renditions = group.renditions.filter((r) => canPlay(r.ext));
  // Theora (.ogv) is software-decoded almost everywhere: heavy on low-end phones.
  // Use it only when there is no H.264/VP9 rendition.
  if (renditions.some((r) => r.ext !== 'ogv')) renditions = renditions.filter((r) => r.ext !== 'ogv');
  if (!renditions.length) return [];
  const subs = subtitlesFor(meta, id, group.base);
  const title = first(meta.metadata.title) || id;
  const out: StreamCandidate[] = [];
  const ms = mirrors(meta, id);
  ms.forEach((root, mi) => {
    const variants: StreamCandidate[] = renditions.map((r) => ({
      id: `ia:${id}:${r.name}:${mi}`,
      providerId: 'internet-archive',
      providerName: 'Internet Archive',
      url: root + encodeURIComponent(r.name).replace(/%2F/g, '/'),
      protocol: 'progressive',
      label: `${r.height ? `${r.height}p` : r.format} ${r.ext.toUpperCase()}`,
      mimeType: r.ext === 'ogv' ? 'video/ogg' : r.ext === 'webm' ? 'video/webm' : 'video/mp4',
      height: r.height || undefined,
      sizeBytes: r.size || undefined,
      durationSec: r.length || undefined,
      bitrate: r.size && r.length ? Math.round((r.size * 8) / r.length) : undefined,
      subtitles: subs,
      notes: [`Mirror: ${new URL(root).host}`, title],
      // Public-domain collections / CC-licensed items may be kept. Some data nodes block
      // cross-origin reads; the download manager reports that if it happens.
      download: { url: root + encodeURIComponent(r.name).replace(/%2F/g, '/'), label: `${r.height ? `${r.height}p ` : ''}${r.ext.toUpperCase()}`, resumable: true, sizeBytes: r.size || undefined, height: r.height || undefined, mime: r.ext === 'webm' ? 'video/webm' : 'video/mp4', permission: meta.metadata.licenseurl || 'Internet Archive public-domain collection' },
    }));
    // The candidate itself is the best rendition; variants hold the full ladder.
    const best = variants[variants.length - 1];
    out.push({ ...best, id: `ia:${id}:${group.base}:${mi}`, label: `${best.label} · ${new URL(root).host.split('.')[0]}`, variants });
  });
  return out;
}

async function findItem(ref: ContentRef, signal: AbortSignal): Promise<string | null> {
  if (ref.iaId) return ref.iaId;
  const names = [ref.title, ...(ref.altTitles || [])].filter(Boolean);
  const docs = await iaSearch(ref.title, { rows: 25, signal, extra: ref.kind === 'tv' ? undefined : undefined });
  let best: { id: string; score: number } | null = null;
  for (const d of docs) {
    const t = first(d.title) || '';
    let s = bestSimilarity(t, names);
    // Archive titles often include the year or extra words: "Dracula (1931)".
    const stripped = t.replace(/\(?\b(19|20)\d{2}\b\)?/g, '').replace(/\s*[-:|].*$/, '');
    s = Math.max(s, bestSimilarity(stripped, names));
    const y = d.year != null ? parseInt(String(d.year), 10) : NaN;
    if (ref.year && Number.isFinite(y)) s += Math.abs(y - ref.year) <= 1 ? 0.15 : -0.3;
    s += Math.min(0.05, Math.log10((d.downloads || 1) + 1) / 100);
    if (!best || s > best.score) best = { id: d.identifier, score: s };
  }
  return best && best.score >= 0.82 ? best.id : null;
}

export const internetArchiveProvider: ProviderAdapter = {
  id: 'internet-archive',
  name: 'Internet Archive',
  description: 'Public-domain and openly licensed films and classic TV from archive.org.',
  legal:
    'Limited to Internet Archive public-domain collections and items licensed Public Domain or Creative Commons. Rights are as declared by the Archive and uploaders.',
  capabilities: { movies: true, tv: true, search: true, subtitles: true, adaptive: false },
  timeoutMs: 12_000,
  isConfigured: () => true,
  async resolve(ref: ContentRef, ctx: ResolveContext): Promise<StreamCandidate[]> {
    if (ref.url) return [];
    const id = await findItem(ref, ctx.signal);
    if (!id) throw new ProviderError('not-found', 'No matching public-domain item');
    const meta = await iaMetadata(id, ctx.signal);
    const c = candidatesFromMetadata(id, meta, ref);
    if (!c.length) throw new ProviderError('unsupported', 'Item has no browser-playable video');
    return c;
  },
  async search(query: string, signal: AbortSignal): Promise<Title[]> {
    const docs = await iaSearch(query, { rows: 12, signal });
    const out = docs.map(docToTitle);
    void indexTitles(out);
    return out;
  },
};

export function normalizedIaTitle(t: string) {
  return normalize(t.replace(/\(?\b(19|20)\d{2}\b\)?/g, ''));
}
