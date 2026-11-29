/**
 * Playable music sources (all legitimate):
 *  - Internet Archive: Live Music Archive (etree; bands that allow taping and
 *    non-commercial distribution), netlabels (Creative Commons releases) and the
 *    George Blood 78 rpm collection.
 *  - Jellyfin: your own music library, transcoded server-side to the bitrate the
 *    quality profile allows.
 *  - Radio Browser: public internet radio stations' own streams (HTTPS only, so
 *    they play inside a secure app).
 *  - Direct audio URLs.
 *
 * Each track carries several renditions, lowest bitrate first, and the player
 * picks one by the active quality profile and codec support.
 */
import type { Album, AudioRendition, Track } from './types';
import { getJson } from '../net/http';
import { cached } from '../store/kv';
import { settings } from '../store/state';
import { mbFetch, mbImage, mbItemsPath, mbKeyParam } from '../providers/jellyfin';
import { plexMusicSearch } from '../providers/plex';
import { commonsSearch, commonsLicense, commonsTitleName } from '../providers/libraries';
import { mbServers, plexServers, splitRef, joinRef, type MediaServer } from '../servers/servers';
import { iaThumb, stripHtml } from '../providers/internetArchive';
import type { ProfileParams } from '../playback/profiles';

const first = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);

// ---------------- Internet Archive ----------------

export const IA_MUSIC_FILTER = '(mediatype:(etree) OR collection:(netlabels OR georgeblood))';

interface IaAudioDoc {
  identifier: string;
  title?: string | string[];
  creator?: string | string[];
  date?: string;
  year?: string | number;
  downloads?: number;
  collection?: string | string[];
}

function iaDocToAlbum(d: IaAudioDoc): Album {
  const y = parseInt(String(d.year ?? d.date ?? ''), 10);
  return {
    id: `ia:${d.identifier}`,
    provider: 'internet-archive',
    title: first(d.title) || d.identifier,
    artist: first(d.creator),
    year: Number.isFinite(y) ? y : undefined,
    artwork: iaThumb(d.identifier),
  };
}

export async function iaMusicSearch(query: string, opts: { rows?: number; signal?: AbortSignal; extra?: string } = {}): Promise<Album[]> {
  const parts = [IA_MUSIC_FILTER, '-collection:(deemphasize)'];
  if (query) parts.unshift(`(title:(${clean(query)}) OR creator:(${clean(query)}) OR subject:(${clean(query)}))`);
  if (opts.extra) parts.push(opts.extra);
  const p = new URLSearchParams({ q: parts.join(' AND '), rows: String(opts.rows ?? 24), output: 'json' });
  ['identifier', 'title', 'creator', 'date', 'year', 'downloads', 'collection'].forEach((f) => p.append('fl[]', f));
  p.append('sort[]', 'downloads desc');
  const url = `https://archive.org/advancedsearch.php?${p}`;
  const data = await cached(`iam:s:${url}`, 6 * 3600_000, () => getJson<{ response: { docs: IaAudioDoc[] } }>(url, { signal: opts.signal, timeoutMs: 10_000 }));
  return data.response.docs.map(iaDocToAlbum);
}

function clean(s: string) {
  return s.replace(/["\\:()[\]{}^~*?]/g, ' ').trim();
}

interface IaFile {
  name: string;
  format?: string;
  title?: string;
  track?: string;
  length?: string;
  size?: string;
  creator?: string;
  album?: string;
  original?: string;
}

const AUDIO_FORMATS: { re: RegExp; mime: string; label: string; rank: number }[] = [
  { re: /^64Kbps MP3$/i, mime: 'audio/mpeg', label: 'MP3 64 kb/s', rank: 0 },
  { re: /^Ogg Vorbis$/i, mime: 'audio/ogg; codecs=vorbis', label: 'Ogg Vorbis', rank: 1 },
  { re: /^(VBR MP3|128Kbps MP3)$/i, mime: 'audio/mpeg', label: 'MP3', rank: 2 },
  { re: /^(Flac|24bit Flac)$/i, mime: 'audio/flac', label: 'FLAC (lossless)', rank: 3 },
];

function secs(l?: string) {
  if (!l) return 0;
  if (l.includes(':')) return l.split(':').reduce((a, x) => a * 60 + parseFloat(x), 0);
  return parseFloat(l) || 0;
}

function canPlayAudio(mime: string) {
  if (typeof document === 'undefined') return !/flac/.test(mime);
  return document.createElement('audio').canPlayType(mime) !== '';
}

export function iaTracks(id: string, meta: { files: IaFile[]; metadata: any; d1?: string; dir?: string }): Track[] {
  const byBase = new Map<string, { file: IaFile; fmt: (typeof AUDIO_FORMATS)[number] }[]>();
  for (const f of meta.files) {
    const fmt = AUDIO_FORMATS.find((x) => x.re.test(f.format || ''));
    if (!fmt) continue;
    const base = f.name.replace(/\.(mp3|ogg|flac)$/i, '').replace(/_(64kb|vbr)$/i, '');
    byBase.set(base, [...(byBase.get(base) || []), { file: f, fmt }]);
  }
  const root = meta.d1 && meta.dir ? `https://${meta.d1}${meta.dir}/` : `https://archive.org/download/${encodeURIComponent(id)}/`;
  const albumTitle = first(meta.metadata.title) || id;
  const artist = first(meta.metadata.creator);
  const license = meta.metadata.licenseurl;
  const tracks: Track[] = [];
  for (const [base, files] of byBase) {
    const info = files.find((x) => x.file.title) || files[0];
    const length = Math.max(...files.map((x) => secs(x.file.length)));
    const renditions: AudioRendition[] = files
      .filter((x) => canPlayAudio(x.fmt.mime))
      .sort((a, b) => a.fmt.rank - b.fmt.rank)
      .map((x) => ({
        url: root + encodeURIComponent(x.file.name),
        mime: x.fmt.mime,
        label: x.fmt.label,
        bitrate: length && x.file.size ? Math.round((+x.file.size * 8) / length) : undefined,
      }));
    if (!renditions.length) continue;
    tracks.push({
      id: `ia:${id}/${base}`,
      provider: 'internet-archive',
      title: info.file.title || base.replace(/[_.]+/g, ' '),
      artist: info.file.creator || artist,
      album: albumTitle,
      albumId: `ia:${id}`,
      artwork: iaThumb(id),
      durationSec: length || undefined,
      renditions,
      license,
    });
  }
  const trackNo = (t: Track) => parseInt(meta.files.find((f) => t.id.endsWith(`/${f.name.replace(/\.(mp3|ogg|flac)$/i, '')}`))?.track || '', 10);
  return tracks.sort((a, b) => (trackNo(a) || 0) - (trackNo(b) || 0) || a.id.localeCompare(b.id, undefined, { numeric: true }));
}

export async function iaAlbum(id: string, signal?: AbortSignal): Promise<Album> {
  const meta = await cached(`ia:m:${id}`, 6 * 3600_000, () => getJson<any>(`https://archive.org/metadata/${encodeURIComponent(id)}`, { signal, timeoutMs: 10_000 }));
  const y = parseInt(String(meta.metadata.year ?? meta.metadata.date ?? ''), 10);
  return {
    id: `ia:${id}`,
    provider: 'internet-archive',
    title: first(meta.metadata.title) || id,
    artist: first(meta.metadata.creator),
    year: Number.isFinite(y) ? y : undefined,
    artwork: iaThumb(id),
    description: stripHtml(first(meta.metadata.description) || '').slice(0, 800),
    license: meta.metadata.licenseurl,
    tracks: iaTracks(id, meta),
  };
}

// ---------------- Jellyfin / Emby / Plex ----------------

interface JfAudio {
  Id: string;
  Name: string;
  Album?: string;
  AlbumId?: string;
  AlbumArtist?: string;
  Artists?: string[];
  RunTimeTicks?: number;
  ImageTags?: Record<string, string>;
  AlbumPrimaryImageTag?: string;
  ProductionYear?: number;
  Type: string;
}

function mbTrack(s: MediaServer, i: JfAudio): Track {
  const art = i.AlbumId && i.AlbumPrimaryImageTag ? mbImage(s, i.AlbumId, i.AlbumPrimaryImageTag) : mbImage(s, i.Id, i.ImageTags?.Primary);
  // The <audio> element cannot send headers, so the key goes in the URL here.
  const uni = (bitrate: number, label: string): AudioRendition => ({
    url: `${s.baseUrl}/Audio/${i.Id}/universal?${new URLSearchParams({
      UserId: s.userId || '',
      DeviceId: 'openstream-web',
      MaxStreamingBitrate: String(bitrate),
      Container: 'opus,webm|opus,mp3,aac,m4a|aac,ogg,flac',
      TranscodingContainer: 'mp3',
      TranscodingProtocol: 'http',
      AudioCodec: 'mp3',
    })}&${mbKeyParam(s)}`,
    mime: 'audio/mpeg',
    bitrate,
    label,
  });
  return {
    id: `jf:${joinRef(s, i.Id)}`,
    provider: 'jellyfin',
    title: i.Name,
    artist: i.AlbumArtist || i.Artists?.[0],
    album: i.AlbumId ? i.Album : undefined,
    albumId: i.AlbumId ? `jf:${joinRef(s, i.AlbumId)}` : undefined,
    artwork: art,
    durationSec: i.RunTimeTicks ? i.RunTimeTicks / 1e7 : undefined,
    // The server transcodes to whatever cap we ask; offer a ladder.
    renditions: [uni(64_000, 'Transcoded 64 kb/s'), uni(128_000, 'Transcoded 128 kb/s'), uni(192_000, '192 kb/s'), uni(140_000_000, 'Original')],
  };
}

/** Tracks from every connected server (Jellyfin, Emby and Plex), searched concurrently. */
export async function jellyfinMusicSearch(query: string, signal?: AbortSignal): Promise<Track[]> {
  const q = query ? `searchTerm=${encodeURIComponent(query)}` : 'SortBy=DateCreated&SortOrder=Descending';
  const lists = await Promise.allSettled([
    ...mbServers().map((s) => mbFetch<{ Items: JfAudio[] }>(s, mbItemsPath(s, `Recursive=true&IncludeItemTypes=Audio&Limit=40&${q}`), { signal }).then((d) => d.Items.map((i) => mbTrack(s, i)))),
    ...plexServers().map((s) => plexMusicSearch(s, query, signal) as Promise<Track[]>),
  ]);
  return lists.flatMap((r) => (r.status === 'fulfilled' ? r.value : []));
}

export async function jellyfinAlbum(ref: string, signal?: AbortSignal): Promise<Album> {
  const { server: s, itemId } = splitRef(ref, 'mb');
  if (!s) throw new Error('That server is no longer connected');
  const d = await mbFetch<{ Items: JfAudio[] }>(s, mbItemsPath(s, `ParentId=${itemId}&IncludeItemTypes=Audio&Recursive=true&SortBy=ParentIndexNumber,IndexNumber`), { signal });
  const tracks = d.Items.map((i) => mbTrack(s, i));
  return { id: `jf:${ref}`, provider: 'jellyfin', title: tracks[0]?.album || 'Album', artist: tracks[0]?.artist, artwork: tracks[0]?.artwork, tracks };
}

// ---------------- Wikimedia Commons audio ----------------

export async function commonsMusicSearch(query: string, signal?: AbortSignal): Promise<Track[]> {
  const hits = await commonsSearch(query, 'audio', signal, 20);
  return hits
    .filter((h) => /^audio\//.test(h.info.mime) || /^application\/ogg/.test(h.info.mime))
    .map((h) => {
      const lic = commonsLicense(h.info);
      const mp3 = (h.info.derivatives || []).find((d) => /mpeg|mp3/.test(d.type));
      const renditions: AudioRendition[] = [];
      if (mp3) renditions.push({ url: mp3.src, mime: 'audio/mpeg', label: 'MP3', bitrate: mp3.bandwidth || 128_000 });
      renditions.push({ url: h.info.url, mime: h.info.mime, label: h.info.mime.split('/')[1].toUpperCase(), bitrate: h.info.duration ? Math.round((h.info.size * 8) / h.info.duration) : undefined });
      return {
        id: `commons:${h.file}`,
        provider: 'commons' as const,
        title: commonsTitleName(h.file),
        artist: lic,
        durationSec: h.info.duration,
        artwork: null,
        renditions: renditions.filter((r) => canPlayAudio(r.mime)),
        license: lic,
      };
    })
    .filter((t) => t.renditions.length);
}

// ---------------- Jamendo (needs the user's free client id) ----------------

interface JamendoTrack {
  id: string;
  name: string;
  artist_name: string;
  album_name?: string;
  album_id?: string;
  image?: string;
  duration?: number;
  audio: string;
  audiodownload?: string;
  audiodownload_allowed?: boolean;
  license_ccurl?: string;
}

export async function jamendoSearch(query: string, signal?: AbortSignal): Promise<Track[]> {
  const id = settings.get().jamendoClientId?.trim();
  if (!id) return [];
  const p = new URLSearchParams({ client_id: id, format: 'json', limit: '30', audioformat: 'mp32', include: 'licenses' });
  if (query) p.set('search', query);
  else p.set('order', 'popularity_week');
  const d = await getJson<{ headers: { status: string; error_message?: string }; results: JamendoTrack[] }>(`https://api.jamendo.com/v3.0/tracks/?${p}`, { signal, timeoutMs: 10_000 });
  if (d.headers.status !== 'success') throw new Error(d.headers.error_message || 'Jamendo error');
  return d.results.map((t) => ({
    id: `jamendo:${t.id}`,
    provider: 'jamendo' as const,
    title: t.name,
    artist: t.artist_name,
    album: t.album_name,
    artwork: t.image || null,
    durationSec: t.duration,
    license: t.license_ccurl,
    renditions: [{ url: t.audio, mime: 'audio/mpeg', bitrate: 96_000, label: 'MP3 96 kb/s' }],
    download: t.audiodownload_allowed && t.audiodownload ? t.audiodownload : undefined,
  }));
}

// ---------------- Radio Browser ----------------

interface RbStation {
  stationuuid: string;
  name: string;
  url_resolved: string;
  favicon?: string;
  tags?: string;
  country?: string;
  codec?: string;
  bitrate?: number;
  hls?: number;
}

const RB_MIRRORS = ['https://de1.api.radio-browser.info', 'https://de2.api.radio-browser.info', 'https://fi1.api.radio-browser.info', 'https://at1.api.radio-browser.info'];
let rbPreferred = Math.floor(Math.random() * RB_MIRRORS.length);

/** Radio Browser runs several mirrors; try them in turn so one being down never matters. */
async function radioGet<T>(path: string, signal?: AbortSignal): Promise<T> {
  let last: unknown;
  for (let i = 0; i < RB_MIRRORS.length; i++) {
    const idx = (rbPreferred + i) % RB_MIRRORS.length;
    try {
      const r = await getJson<T>(`${RB_MIRRORS[idx]}${path}`, { signal, timeoutMs: 7000, retries: 0 });
      rbPreferred = idx;
      return r;
    } catch (e) {
      if (signal?.aborted) throw e;
      last = e;
    }
  }
  throw last;
}

export async function radioSearch(opts: { name?: string; tag?: string; limit?: number; signal?: AbortSignal; profile?: ProfileParams }): Promise<Track[]> {
  const p = new URLSearchParams({ limit: String(opts.limit ?? 30), hidebroken: 'true', order: 'clickcount', reverse: 'true' });
  if (opts.name) p.set('name', opts.name);
  if (opts.tag) p.set('tag', opts.tag);
  const path = `/json/stations/search?${p}`;
  const list = await cached(`rb:${path}`, 3600_000, () => radioGet<RbStation[]>(path, opts.signal));
  const cap = opts.profile?.audioBitrate ? opts.profile.audioBitrate * 2.5 : Infinity;
  return list
    .filter((s) => s.url_resolved.startsWith('https://')) // http streams are blocked in a secure page
    .filter((s) => !s.bitrate || s.bitrate * 1000 <= Math.max(cap, 96_000) || !opts.profile?.saveData)
    .map((s) => ({
      id: `radio:${s.stationuuid}`,
      provider: 'radio' as const,
      title: s.name.trim(),
      artist: [s.country, s.tags?.split(',').slice(0, 2).join(', ')].filter(Boolean).join(' · '),
      artwork: s.favicon && s.favicon.startsWith('https://') ? s.favicon : null,
      live: true,
      renditions: [
        {
          url: s.url_resolved,
          mime: s.hls ? 'application/vnd.apple.mpegurl' : s.codec === 'AAC' || s.codec === 'AAC+' ? 'audio/aac' : s.codec === 'OGG' ? 'audio/ogg' : 'audio/mpeg',
          bitrate: s.bitrate ? s.bitrate * 1000 : undefined,
          label: `${s.codec || 'Stream'}${s.bitrate ? ` ${s.bitrate} kb/s` : ''}`,
        },
      ],
    }));
}

/** Tell Radio Browser a station was played (the API asks clients to do this). */
export async function radioClick(id: string) {
  try {
    await radioGet(`/json/url/${id.replace('radio:', '')}`);
  } catch {
    /* best effort */
  }
}

// ---------------- Direct ----------------

export function directTrack(url: string): Track {
  const name = decodeURIComponent(url.split(/[?#]/)[0].split('/').pop() || 'Audio');
  const ext = name.split('.').pop()?.toLowerCase();
  const mime = ext === 'm3u8' ? 'application/vnd.apple.mpegurl' : ext === 'ogg' || ext === 'oga' || ext === 'opus' ? 'audio/ogg' : ext === 'flac' ? 'audio/flac' : ext === 'aac' || ext === 'm4a' ? 'audio/mp4' : 'audio/mpeg';
  return { id: `direct:${url}`, provider: 'direct', title: name, renditions: [{ url, mime, label: 'Direct' }] };
}

export function isAudioUrl(s: string) {
  return /\.(mp3|m4a|aac|ogg|oga|opus|flac|wav)(\?|#|$)/i.test(s.trim());
}

/** Choose a rendition: the lowest that meets the profile's audio quality target. */
export function pickRendition(t: Track, profile: ProfileParams): AudioRendition {
  const r = t.renditions;
  if (r.length === 1) return r[0];
  if (profile.name === 'max') return r[r.length - 1];
  const target = profile.audioBitrate * (profile.name === 'high' ? 1.5 : 1);
  // Highest rendition at or under ~1.6x the target (Ogg ~100 kb/s satisfies a 64–96 kb/s target well).
  let pick = r[0];
  for (const x of r) if (!x.bitrate || x.bitrate <= target * 1.6) pick = x;
  return pick;
}
