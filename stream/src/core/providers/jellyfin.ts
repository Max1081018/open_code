/**
 * MediaBrowser-family servers: Jellyfin and Emby (Jellyfin forked from Emby and
 * the two still share the API: AuthenticateByName, Items, PlaybackInfo,
 * master.m3u8 transcoding, Sessions/Playing progress). Every connected server
 * becomes its own playback provider.
 *
 * Verified against Jellyfin 12.4 (demo.jellyfin.org, Nov 2026):
 *  - POST /Users/AuthenticateByName returns { AccessToken, User.Id, User.Policy }
 *  - "Authorization: MediaBrowser ..., Token=..." works everywhere; some reverse
 *    proxies (including the public demo) reject api_key / X-Emby-Token, so for
 *    Jellyfin the header form is used, on manifests AND segments (hls.js hooks).
 *  - MaxStreamingBitrate alone is NOT honoured for the encode; explicit
 *    VideoBitrate + MaxWidth + AllowVideoStreamCopy=false is (see build()).
 * Emby uses X-Emby-Authorization / X-Emby-Token and user-scoped item paths;
 * that flavour is written to Emby's documented API and not exercised live here.
 */
import type { ContentRef, Episode, SkipSegment, StreamCandidate, SubtitleTrack, Title } from '../types';
import { ProviderError } from '../types';
import { fetchWithTimeout, HttpError } from '../net/http';
import { bestSimilarity } from '../text';
import { hasTmdb } from '../metadata/tmdb';
import { preferredTranscodeCodecs } from '../playback/capabilities';
import { mbServers, splitRef, joinRef, SERVER_LABEL, type MediaServer } from '../servers/servers';
import type { ProviderAdapter, ResolveContext } from './types';

const CLIENT = 'OpenStream';
const VERSION = '0.2.0';
const TICKS = 10_000_000;

export function deviceId(): string {
  try {
    let id = localStorage.getItem('os.deviceId');
    if (!id) {
      id = Math.random().toString(36).slice(2) + Date.now().toString(36);
      localStorage.setItem('os.deviceId', id);
    }
    return id;
  } catch {
    return 'open-stream-device';
  }
}

/** Jellyfin "Authorization: MediaBrowser ..." value. */
export function authHeader(token?: string): string {
  const base = `MediaBrowser Client="${CLIENT}", Device="Web", DeviceId="${deviceId()}", Version="${VERSION}"`;
  return token ? `${base}, Token="${token}"` : base;
}

/** Request headers for a server (or for logging in when no token yet). */
export function mbHeaders(kind: 'jellyfin' | 'emby', token?: string): Record<string, string> {
  if (kind === 'emby') {
    const h: Record<string, string> = { 'X-Emby-Authorization': `Emby Client="${CLIENT}", Device="Web", DeviceId="${deviceId()}", Version="${VERSION}"` };
    if (token) h['X-Emby-Token'] = token;
    return h;
  }
  return { Authorization: authHeader(token) };
}

/** Query-string auth for URLs a <video>/<audio> element loads (no headers possible). */
export function mbKeyParam(s: MediaServer) {
  return s.kind === 'emby' ? `api_key=${encodeURIComponent(s.token)}` : `ApiKey=${encodeURIComponent(s.token)}`;
}

async function mb<T>(s: MediaServer, path: string, init: RequestInit & { signal?: AbortSignal; timeoutMs?: number } = {}): Promise<T> {
  const res = await fetchWithTimeout(`${s.baseUrl}${path}`, {
    ...init,
    headers: { ...mbHeaders(s.kind as 'jellyfin' | 'emby', s.token), Accept: 'application/json', ...(init.body ? { 'Content-Type': 'application/json' } : {}) },
    timeoutMs: init.timeoutMs ?? 10_000,
  });
  if (res.status === 401 || res.status === 403) throw new ProviderError('auth', `${s.name} rejected the saved login — reconnect it in Sources`);
  if (!res.ok) throw new HttpError(`${SERVER_LABEL[s.kind]} HTTP ${res.status}`, res.status, path);
  if (res.status === 204) return undefined as T;
  const ct = res.headers.get('content-type') || '';
  if (!ct.includes('json')) throw new ProviderError('unavailable', `${s.name} returned a non-JSON response (proxy or wrong URL?)`);
  return res.json() as Promise<T>;
}

/** User-scoped item paths: Emby needs /Users/{id}/Items; Jellyfin takes ?userId=. */
function itemsPath(s: MediaServer, query: string) {
  return s.kind === 'emby' ? `/Users/${s.userId}/Items?${query}` : `/Items?${query}${s.userId ? `&userId=${encodeURIComponent(s.userId)}` : ''}`;
}
function itemPath(s: MediaServer, id: string, query = '') {
  return s.kind === 'emby' ? `/Users/${s.userId}/Items/${id}?${query}` : `/Items/${id}?${query}${s.userId ? `&userId=${encodeURIComponent(s.userId)}` : ''}`;
}
const uq = (s: MediaServer) => (s.userId ? `&userId=${encodeURIComponent(s.userId)}` : '');

/** Transcode targets (total bits/s). Coarse steps avoid pointless re-encodes. */
export const TARGETS = [200_000, 320_000, 500_000, 800_000, 1_200_000, 2_000_000, 3_200_000, 5_000_000, 8_000_000, 15_000_000];

export function snapTarget(bps: number): number {
  let t = TARGETS[0];
  for (const x of TARGETS) if (x <= bps) t = x;
  return t;
}

/** A sensible H.264 resolution for a total bitrate. */
export function heightForBitrate(bps: number): number {
  if (bps < 300_000) return 240;
  if (bps < 600_000) return 360;
  if (bps < 1_300_000) return 480;
  if (bps < 2_800_000) return 720;
  if (bps < 7_000_000) return 1080;
  return 2160;
}

export interface MbLogin {
  token: string;
  userId: string;
  serverName: string;
  canDownload: boolean;
}

export async function mbLogin(kind: 'jellyfin' | 'emby', baseUrl: string, username: string, password: string): Promise<MbLogin> {
  const url = baseUrl.replace(/\/+$/, '');
  const info = await fetchWithTimeout(`${url}/System/Info/Public`, { timeoutMs: 10_000 });
  if (!info.ok) throw new Error(`Server not reachable (HTTP ${info.status})`);
  const pub = (await info.json()) as { ServerName?: string; ProductName?: string };
  const res = await fetchWithTimeout(`${url}/Users/AuthenticateByName`, {
    method: 'POST',
    headers: { ...mbHeaders(kind), 'Content-Type': 'application/json' },
    body: JSON.stringify({ Username: username, Pw: password }),
    timeoutMs: 15_000,
  });
  if (!res.ok) throw new Error(res.status === 401 ? 'Wrong username or password' : `Login failed (HTTP ${res.status})`);
  const data = (await res.json()) as { AccessToken: string; User: { Id: string; Policy?: { EnableContentDownloading?: boolean } } };
  return { token: data.AccessToken, userId: data.User.Id, serverName: pub.ServerName || pub.ProductName || SERVER_LABEL[kind], canDownload: data.User.Policy?.EnableContentDownloading !== false };
}

/** @deprecated single-server name kept for callers; logs into a Jellyfin server. */
export const jellyfinLogin = (baseUrl: string, username: string, password: string) => mbLogin('jellyfin', baseUrl, username, password);

interface JfItem {
  Id: string;
  Name: string;
  Type: string;
  ProductionYear?: number;
  ProviderIds?: Record<string, string>;
  IndexNumber?: number;
  ParentIndexNumber?: number;
  Overview?: string;
  RunTimeTicks?: number;
  ImageTags?: Record<string, string>;
  OriginalTitle?: string;
  Chapters?: { StartPositionTicks: number; Name: string }[];
  UserData?: { PlaybackPositionTicks?: number; Played?: boolean; LastPlayedDate?: string };
  SeriesId?: string;
}

interface JfStream {
  Type: 'Video' | 'Audio' | 'Subtitle' | string;
  Codec?: string;
  Index: number;
  Language?: string;
  DisplayTitle?: string;
  IsExternal?: boolean;
  IsTextSubtitleStream?: boolean;
  Height?: number;
  BitRate?: number;
}

interface JfMediaSource {
  Id: string;
  Container?: string;
  Bitrate?: number;
  Size?: number;
  RunTimeTicks?: number;
  SupportsDirectPlay?: boolean;
  SupportsDirectStream?: boolean;
  MediaStreams: JfStream[];
}

export function matchItem(items: JfItem[], ref: ContentRef): JfItem | null {
  let best: { item: JfItem; score: number } | null = null;
  for (const it of items) {
    const p = it.ProviderIds || {};
    if (ref.tmdbId && p.Tmdb === String(ref.tmdbId)) return it;
    if (ref.imdbId && p.Imdb === ref.imdbId) return it;
    let sc = bestSimilarity(it.Name, [ref.title, ...(ref.altTitles || [])]);
    if (it.OriginalTitle) sc = Math.max(sc, bestSimilarity(it.OriginalTitle, [ref.title, ...(ref.altTitles || [])]));
    if (ref.year && it.ProductionYear) sc += Math.abs(it.ProductionYear - ref.year) <= 1 ? 0.1 : -0.4;
    if (!best || sc > best.score) best = { item: it, score: sc };
  }
  return best && best.score >= 0.85 ? best.item : null;
}

export function mbImage(s: MediaServer, itemId: string, tag: string | undefined, width = 300) {
  return tag ? `${s.baseUrl}/Items/${itemId}/Images/Primary?maxWidth=${width}&tag=${tag}` : null;
}

function itemToTitle(s: MediaServer, it: JfItem): Title {
  const p = it.ProviderIds || {};
  return {
    // Use TMDB's richer metadata when the user has a key; otherwise the server's own.
    key: p.Tmdb && hasTmdb() ? `tmdb:${it.Type === 'Series' ? 'tv' : 'movie'}:${p.Tmdb}` : `jf:${joinRef(s, it.Id)}`,
    kind: it.Type === 'Series' ? 'tv' : 'movie',
    title: it.Name,
    originalTitle: it.OriginalTitle,
    year: it.ProductionYear,
    overview: it.Overview,
    poster: mbImage(s, it.Id, it.ImageTags?.Primary),
    tmdbId: p.Tmdb ? +p.Tmdb : undefined,
    imdbId: p.Imdb,
    jellyfinId: joinRef(s, it.Id),
    source: 'jellyfin',
  };
}

const FIELDS = 'ProviderIds,Overview,OriginalTitle';

export async function mbBrowse(s: MediaServer, opts: { types?: string; limit?: number; sort?: string; signal?: AbortSignal; parentId?: string } = {}): Promise<Title[]> {
  const q = `Recursive=true&IncludeItemTypes=${opts.types || 'Movie,Series'}&Fields=${FIELDS}&SortBy=${opts.sort || 'DateCreated'}&SortOrder=${opts.sort === 'SortName' ? 'Ascending' : 'Descending'}&Limit=${opts.limit || 30}${opts.parentId ? `&ParentId=${opts.parentId}` : ''}`;
  const data = await mb<{ Items: JfItem[] }>(s, itemsPath(s, q), { signal: opts.signal });
  return data.Items.map((i) => itemToTitle(s, i));
}

/** Recently added across all connected Jellyfin/Emby servers. */
export async function jellyfinBrowse(signal?: AbortSignal, limit = 30): Promise<Title[]> {
  const lists = await Promise.allSettled(mbServers().map((s) => mbBrowse(s, { limit, signal })));
  return lists.flatMap((r) => (r.status === 'fulfilled' ? r.value : []));
}

async function chapterSegments(s: MediaServer, item: JfItem, signal: AbortSignal): Promise<SkipSegment[]> {
  const out: SkipSegment[] = [];
  // Jellyfin 10.10+ media segments (intro/outro detection plugins write these).
  if (s.kind === 'jellyfin') {
    try {
      const seg = await mb<{ Items: { Type: string; StartTicks: number; EndTicks: number }[] }>(s, `/MediaSegments/${item.Id}`, { signal, timeoutMs: 4000 });
      for (const x of seg?.Items || []) {
        const type = x.Type.toLowerCase();
        if (type === 'intro' || type === 'outro' || type === 'recap' || type === 'preview') out.push({ type: type as SkipSegment['type'], start: x.StartTicks / TICKS, end: x.EndTicks / TICKS });
      }
    } catch {
      /* older server or none detected */
    }
  }
  if (!out.length && item.Chapters?.length) {
    const chs = item.Chapters;
    chs.forEach((ch, i) => {
      const name = ch.Name.toLowerCase();
      const type = /intro|opening|^op\b/.test(name) ? 'intro' : /outro|credits|ending|^ed\b/.test(name) ? 'outro' : null;
      const end = chs[i + 1] ? chs[i + 1].StartPositionTicks / TICKS : Infinity;
      if (type) out.push({ type, start: ch.StartPositionTicks / TICKS, end });
    });
  }
  return out;
}

/** The provider for one connected Jellyfin/Emby server. */
export function mbProvider(s: MediaServer): ProviderAdapter {
  const label = SERVER_LABEL[s.kind];
  return {
    id: `server:${s.id}`,
    name: s.name || label,
    description: `Your ${label} server at ${new URL(s.baseUrl).host}, transcoded by the server to the bitrate your connection sustains.`,
    legal: 'Streams media from a server you run or have an account on.',
    capabilities: { movies: true, tv: true, search: true, subtitles: true, adaptive: true },
    timeoutMs: 12_000,
    isConfigured: () => !!(s.baseUrl && s.token),
    resolve: (ref, ctx) => mbResolve(s, ref, ctx),
    search: async (query, signal) => {
      const q = `Recursive=true&searchTerm=${encodeURIComponent(query)}&IncludeItemTypes=Movie,Series&Fields=${FIELDS}&Limit=12`;
      const data = await mb<{ Items: JfItem[] }>(s, itemsPath(s, q), { signal });
      return data.Items.map((i) => itemToTitle(s, i));
    },
  };
}

async function mbResolve(s: MediaServer, ref: ContentRef, ctx: ResolveContext): Promise<StreamCandidate[]> {
  if (ref.url) return [];
  const providerId = `server:${s.id}`;
  // An item reference pointing at a different server is not ours to resolve by id.
  const own = ref.jellyfinId ? splitRef(ref.jellyfinId, 'mb') : null;
  const ownId = own?.server?.id === s.id ? own.itemId : undefined;
  let item: JfItem | null = null;
  if (ownId && ref.kind === 'movie') item = await mb<JfItem>(s, itemPath(s, ownId, 'Fields=Chapters,ProviderIds'), { signal: ctx.signal }).catch(() => null);
  let seriesId = ref.kind === 'tv' ? ownId : undefined;
  if (!item && !seriesId) {
    const type = ref.kind === 'tv' ? 'Series' : 'Movie';
    const data = await mb<{ Items: JfItem[] }>(s, itemsPath(s, `Recursive=true&searchTerm=${encodeURIComponent(ref.title)}&IncludeItemTypes=${type}&Fields=ProviderIds,OriginalTitle&Limit=20`), { signal: ctx.signal });
    const found = matchItem(data.Items, ref);
    if (!found) throw new ProviderError('not-found', `Not in ${s.name}`);
    if (ref.kind === 'tv') seriesId = found.Id;
    else item = found;
  }
  if (ref.kind === 'tv') {
    if (ref.season == null || ref.episode == null) throw new ProviderError('unsupported', 'Pick an episode to play');
    const eps = await mb<{ Items: JfItem[] }>(s, `/Shows/${seriesId}/Episodes?season=${ref.season}&Fields=Chapters${uq(s)}`, { signal: ctx.signal });
    item = eps.Items.find((e) => e.IndexNumber === ref.episode && (e.ParentIndexNumber ?? ref.season) === ref.season) || null;
    if (!item) throw new ProviderError('not-found', `S${ref.season}E${ref.episode} is not in ${s.name}`);
  }
  if (!item) throw new ProviderError('not-found', `Not in ${s.name}`);

  const info = await mb<{ MediaSources: JfMediaSource[]; PlaySessionId?: string }>(s, `/Items/${item.Id}/PlaybackInfo?${uq(s).slice(1)}`, { method: 'POST', body: '{}', signal: ctx.signal });
  const skip = await chapterSegments(s, item, ctx.signal);
  const headers = mbHeaders(s.kind as 'jellyfin' | 'emby', s.token);
  const codecs = await preferredTranscodeCodecs();
  const out: StreamCandidate[] = [];
  for (const ms of info.MediaSources) {
    const video = ms.MediaStreams.find((x) => x.Type === 'Video');
    const subs: SubtitleTrack[] = ms.MediaStreams.filter((x) => x.Type === 'Subtitle' && (x.IsTextSubtitleStream ?? true)).map((x) => ({
      id: `${providerId}:${item!.Id}:${ms.Id}:${x.Index}`,
      label: x.DisplayTitle || x.Language || `Track ${x.Index}`,
      lang: x.Language?.slice(0, 2),
      url: `${s.baseUrl}/Videos/${item!.Id}/${ms.Id}/Subtitles/${x.Index}/${s.kind === 'jellyfin' ? '0/' : ''}Stream.vtt`,
      format: 'vtt',
      headers,
    }));
    const duration = (ms.RunTimeTicks || item.RunTimeTicks || 0) / TICKS || undefined;
    const prof = ctx.profile;
    const usable = ctx.bandwidthBps ? ctx.bandwidthBps * (prof?.safety ?? 0.75) : 1_200_000;
    const startTarget = snapTarget(Math.min(usable, prof?.maxBitrate ?? 20_000_000));
    const audioBps = prof?.audioBitrate ?? 128_000;
    const itemId = item.Id;
    const build = (target: number): StreamCandidate => {
      const t = snapTarget(Math.min(target, prof?.maxBitrate ?? 20_000_000));
      // HEVC needs ~40% fewer bits for the same picture, so the same budget buys more pixels.
      const efficiency = codecs.video[0] === 'hevc' ? 0.6 : 1;
      const vbr = Math.max(120_000, t - audioBps);
      const h = Math.min(heightForBitrate(t / efficiency), prof?.maxHeight ?? 2160);
      // Stream copy passes the original through when the cap is near the file's AVERAGE
      // bitrate, but VBR peaks then exceed the cap (measured 1.9 Mb/s for a 0.8 Mb/s
      // target). Re-encode unless the budget comfortably covers the original.
      const allowCopy = !prof?.saveData && !!ms.Bitrate && t >= ms.Bitrate * 2;
      const params = new URLSearchParams({
        MediaSourceId: ms.Id,
        DeviceId: deviceId(),
        AllowVideoStreamCopy: String(allowCopy),
        AllowAudioStreamCopy: String(allowCopy),
        PlaySessionId: `${info.PlaySessionId || deviceId()}-${t}`,
        VideoCodec: codecs.video.join(','),
        AudioCodec: 'aac,mp3',
        MaxStreamingBitrate: String(t),
        VideoBitrate: String(vbr),
        AudioBitRate: String(audioBps),
        AudioBitrate: String(audioBps), // Emby's spelling
        MaxWidth: String(Math.round((h * 16) / 9)),
        MaxHeight: String(h),
        SegmentContainer: codecs.container,
        SegmentLength: String(prof?.segmentSec ?? 6),
        TranscodingMaxAudioChannels: '2',
        BreakOnNonKeyFrames: 'true',
      });
      if (s.kind === 'emby') params.set('api_key', s.token);
      return {
        id: `${providerId}:${itemId}:${ms.Id}:hls`,
        providerId,
        providerName: s.name,
        url: `${s.baseUrl}/Videos/${itemId}/master.m3u8?${params}`,
        protocol: 'hls',
        label: `Adaptive transcode · ${h}p`,
        height: h,
        bitrate: t,
        targetBitrate: t,
        durationSec: duration,
        headers,
        subtitles: subs,
        skipSegments: skip,
        retarget: build,
        server: { id: s.id, itemId, mediaSourceId: ms.Id, playSessionId: info.PlaySessionId },
        notes: [`Server transcode ${(t / 1e6).toFixed(2)} Mb/s, ${codecs.video[0].toUpperCase()} ≤${h}p, audio ${Math.round(audioBps / 1000)} kb/s`],
      };
    };
    out.push(build(startTarget));
    const container = (ms.Container || '').toLowerCase();
    const directOk = ms.SupportsDirectStream && /mp4|webm|mov/.test(container) && (!video?.Codec || /h264|avc|vp9|av1/.test(video.Codec));
    if (directOk) {
      // <video> cannot send headers, so the direct file needs the key in the URL.
      // Some proxies refuse that; the prober will find out and drop it.
      out.push({
        id: `${providerId}:${item.Id}:${ms.Id}:direct`,
        providerId,
        providerName: s.name,
        url: `${s.baseUrl}/Videos/${item.Id}/stream?static=true&MediaSourceId=${ms.Id}&${mbKeyParam(s)}`,
        protocol: 'progressive',
        label: `Original file${video?.Height ? ` ${video.Height}p` : ''}`,
        mimeType: container.includes('webm') ? 'video/webm' : 'video/mp4',
        height: video?.Height,
        bitrate: ms.Bitrate,
        sizeBytes: ms.Size,
        durationSec: duration,
        subtitles: subs,
        skipSegments: skip,
        server: { id: s.id, itemId: item.Id, mediaSourceId: ms.Id, playSessionId: info.PlaySessionId },
        download: s.canDownload !== false ? { url: `${s.baseUrl}/Items/${item.Id}/Download?${mbKeyParam(s)}`, resumable: true, sizeBytes: ms.Size, label: 'Original file' } : undefined,
      });
    }
  }
  return out;
}

/** Search/configured facade over every connected Jellyfin/Emby server (used by search & UI). */
export const jellyfinProvider = {
  id: 'jellyfin',
  name: 'Your servers',
  isConfigured: () => mbServers().length > 0,
  async search(query: string, signal: AbortSignal): Promise<Title[]> {
    const lists = await Promise.allSettled(mbServers().map((s) => mbProvider(s).search!(query, signal)));
    return lists.flatMap((r) => (r.status === 'fulfilled' ? r.value : []));
  },
};

export async function jellyfinItem(ref: string, signal?: AbortSignal): Promise<Title> {
  const { server: s, itemId } = splitRef(ref, 'mb');
  if (!s) throw new Error('That server is no longer connected');
  const it = await mb<JfItem>(s, itemPath(s, encodeURIComponent(itemId), `Fields=${FIELDS}`), { signal });
  return itemToTitle(s, it);
}

export async function jellyfinEpisodes(ref: string, signal?: AbortSignal): Promise<Episode[]> {
  const { server: s, itemId } = splitRef(ref, 'mb');
  if (!s) return [];
  const data = await mb<{ Items: JfItem[] }>(s, `/Shows/${itemId}/Episodes?Fields=Overview${uq(s)}`, { signal });
  return data.Items.map((e) => ({
    season: e.ParentIndexNumber ?? 1,
    episode: e.IndexNumber ?? 0,
    title: e.Name,
    overview: e.Overview,
    runtime: e.RunTimeTicks ? Math.round(e.RunTimeTicks / TICKS / 60) : undefined,
    still: mbImage(s, e.Id, e.ImageTags?.Primary, 400),
  }));
}

/** Resume positions the server already knows (watched elsewhere, e.g. on a TV). */
export async function mbResumeItems(s: MediaServer, signal?: AbortSignal): Promise<{ title: Title; itemId: string; position: number; duration: number; season?: number; episode?: number; seriesRef?: string; updatedAt: number }[]> {
  const path = s.kind === 'emby' ? `/Users/${s.userId}/Items/Resume?Limit=30&Fields=${FIELDS}` : `/UserItems/Resume?Limit=30&Fields=${FIELDS}${uq(s)}`;
  const data = await mb<{ Items: JfItem[] }>(s, path, { signal }).catch(() => mb<{ Items: JfItem[] }>(s, `/Users/${s.userId}/Items/Resume?Limit=30&Fields=${FIELDS}`, { signal }));
  return data.Items.filter((i) => i.UserData?.PlaybackPositionTicks).map((i) => ({
    title: itemToTitle(s, i),
    itemId: i.Id,
    position: (i.UserData!.PlaybackPositionTicks || 0) / TICKS,
    duration: (i.RunTimeTicks || 0) / TICKS,
    season: i.Type === 'Episode' ? i.ParentIndexNumber : undefined,
    episode: i.Type === 'Episode' ? i.IndexNumber : undefined,
    seriesRef: i.SeriesId ? joinRef(s, i.SeriesId) : undefined,
    updatedAt: i.UserData?.LastPlayedDate ? Date.parse(i.UserData.LastPlayedDate) : Date.now(),
  }));
}

/** Tell the server where playback is, so its own apps resume at the same point. */
export async function mbReportProgress(serverId: string, info: { itemId: string; mediaSourceId?: string; playSessionId?: string }, positionSec: number, state: 'start' | 'progress' | 'stop', paused = false) {
  const s = mbServers().find((x) => x.id === serverId);
  if (!s) return;
  const path = state === 'start' ? '/Sessions/Playing' : state === 'stop' ? '/Sessions/Playing/Stopped' : '/Sessions/Playing/Progress';
  await mb(s, path, {
    method: 'POST',
    body: JSON.stringify({ ItemId: info.itemId, MediaSourceId: info.mediaSourceId, PlaySessionId: info.playSessionId, PositionTicks: Math.round(positionSec * TICKS), IsPaused: paused, CanSeek: true }),
    timeoutMs: 8000,
  }).catch(() => {});
}

export { mb as mbFetch, itemsPath as mbItemsPath };
