/**
 * Jellyfin: the user's own media server.
 *
 * Verified against Jellyfin 10.x/12.x (demo.jellyfin.org, Nov 2026):
 *  - POST /Users/AuthenticateByName returns { AccessToken, User.Id }
 *  - "Authorization: MediaBrowser ..., Token=..." is accepted everywhere; some
 *    reverse proxies (including the public demo) reject api_key / X-Emby-Token,
 *    so the header form is the default and is sent on manifests AND segments via
 *    hls.js request hooks.
 *  - /Items?searchTerm=&Recursive=true&IncludeItemTypes=Movie,Series&Fields=ProviderIds
 *  - /Shows/{id}/Episodes?season=N gives IndexNumber / ParentIndexNumber
 *  - POST /Items/{id}/PlaybackInfo lists MediaSources + MediaStreams
 *  - /Videos/{id}/master.m3u8 transcodes to HLS capped by MaxStreamingBitrate
 *  - AnyProviderIdEquals is ignored by the server, so TMDB/IMDb matching is done here.
 */
import type { ContentRef, SkipSegment, StreamCandidate, SubtitleTrack, Title } from '../types';
import { ProviderError } from '../types';
import { fetchWithTimeout, HttpError } from '../net/http';
import { settings } from '../store/state';
import { bestSimilarity } from '../text';
import { hasTmdb } from '../metadata/tmdb';
import { preferredTranscodeCodecs } from '../playback/capabilities';
import type { ProviderAdapter, ResolveContext } from './types';

const CLIENT = 'OpenStream';
const VERSION = '0.1.0';

function deviceId(): string {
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

export function authHeader(token?: string): string {
  const base = `MediaBrowser Client="${CLIENT}", Device="Web", DeviceId="${deviceId()}", Version="${VERSION}"`;
  return token ? `${base}, Token="${token}"` : base;
}

export interface JellyfinConfig {
  baseUrl: string;
  token: string;
  userId: string;
}

function cfg(): JellyfinConfig {
  const j = settings.get().jellyfin;
  return { baseUrl: j.baseUrl.replace(/\/+$/, ''), token: j.token, userId: j.userId };
}

async function jf<T>(c: JellyfinConfig, path: string, init: RequestInit & { signal?: AbortSignal; timeoutMs?: number } = {}): Promise<T> {
  const res = await fetchWithTimeout(`${c.baseUrl}${path}`, {
    ...init,
    headers: { Authorization: authHeader(c.token), Accept: 'application/json', ...(init.body ? { 'Content-Type': 'application/json' } : {}) },
    timeoutMs: init.timeoutMs ?? 10_000,
  });
  if (res.status === 401 || res.status === 403) throw new ProviderError('auth', 'Jellyfin rejected the saved login');
  if (!res.ok) throw new HttpError(`Jellyfin HTTP ${res.status}`, res.status, path);
  const ct = res.headers.get('content-type') || '';
  if (!ct.includes('json')) throw new ProviderError('unavailable', 'Jellyfin returned a non-JSON response (proxy or wrong URL?)');
  return res.json() as Promise<T>;
}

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

export async function jellyfinLogin(baseUrl: string, username: string, password: string): Promise<{ token: string; userId: string; serverName: string }> {
  const url = baseUrl.replace(/\/+$/, '');
  const info = await fetchWithTimeout(`${url}/System/Info/Public`, { timeoutMs: 10_000 });
  if (!info.ok) throw new Error(`Server not reachable (HTTP ${info.status})`);
  const pub = (await info.json()) as { ServerName?: string; ProductName?: string };
  const res = await fetchWithTimeout(`${url}/Users/AuthenticateByName`, {
    method: 'POST',
    headers: { Authorization: authHeader(), 'Content-Type': 'application/json' },
    body: JSON.stringify({ Username: username, Pw: password }),
    timeoutMs: 15_000,
  });
  if (!res.ok) throw new Error(res.status === 401 ? 'Wrong username or password' : `Login failed (HTTP ${res.status})`);
  const data = (await res.json()) as { AccessToken: string; User: { Id: string } };
  return { token: data.AccessToken, userId: data.User.Id, serverName: pub.ServerName || pub.ProductName || 'Jellyfin' };
}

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

const TICKS = 10_000_000;

export function matchItem(items: JfItem[], ref: ContentRef): JfItem | null {
  let best: { item: JfItem; score: number } | null = null;
  for (const it of items) {
    const p = it.ProviderIds || {};
    if (ref.tmdbId && p.Tmdb === String(ref.tmdbId)) return it;
    if (ref.imdbId && p.Imdb === ref.imdbId) return it;
    let s = bestSimilarity(it.Name, [ref.title, ...(ref.altTitles || [])]);
    if (it.OriginalTitle) s = Math.max(s, bestSimilarity(it.OriginalTitle, [ref.title, ...(ref.altTitles || [])]));
    if (ref.year && it.ProductionYear) s += Math.abs(it.ProductionYear - ref.year) <= 1 ? 0.1 : -0.4;
    if (!best || s > best.score) best = { item: it, score: s };
  }
  return best && best.score >= 0.85 ? best.item : null;
}

function itemToTitle(c: JellyfinConfig, it: JfItem): Title {
  const p = it.ProviderIds || {};
  const img = it.ImageTags?.Primary ? `${c.baseUrl}/Items/${it.Id}/Images/Primary?maxWidth=300&tag=${it.ImageTags.Primary}` : null;
  return {
    // Use TMDB's richer metadata when the user has a key; otherwise the server's own.
    key: p.Tmdb && hasTmdb() ? `tmdb:${it.Type === 'Series' ? 'tv' : 'movie'}:${p.Tmdb}` : `jf:${it.Id}`,
    kind: it.Type === 'Series' ? 'tv' : 'movie',
    title: it.Name,
    originalTitle: it.OriginalTitle,
    year: it.ProductionYear,
    overview: it.Overview,
    poster: img,
    tmdbId: p.Tmdb ? +p.Tmdb : undefined,
    imdbId: p.Imdb,
    jellyfinId: it.Id,
    source: 'jellyfin',
  };
}

function userQ(c: JellyfinConfig) {
  return c.userId ? `&userId=${encodeURIComponent(c.userId)}` : '';
}

export async function jellyfinBrowse(signal?: AbortSignal, limit = 30): Promise<Title[]> {
  const c = cfg();
  if (!c.baseUrl || !c.token) return [];
  const data = await jf<{ Items: JfItem[] }>(
    c,
    `/Items?Recursive=true&IncludeItemTypes=Movie,Series&Fields=ProviderIds,Overview,OriginalTitle&SortBy=DateCreated&SortOrder=Descending&Limit=${limit}${userQ(c)}`,
    { signal },
  );
  return data.Items.map((i) => itemToTitle(c, i));
}

async function chapterSegments(c: JellyfinConfig, item: JfItem, signal: AbortSignal): Promise<SkipSegment[]> {
  const out: SkipSegment[] = [];
  // Jellyfin 10.10+ media segments (intro/outro detection plugins write these).
  try {
    const seg = await jf<{ Items: { Type: string; StartTicks: number; EndTicks: number }[] }>(c, `/MediaSegments/${item.Id}`, { signal, timeoutMs: 4000 });
    for (const s of seg.Items || []) {
      const type = s.Type.toLowerCase();
      if (type === 'intro' || type === 'outro' || type === 'recap' || type === 'preview')
        out.push({ type: type as SkipSegment['type'], start: s.StartTicks / TICKS, end: s.EndTicks / TICKS });
    }
  } catch {
    /* older server or none detected */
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

export const jellyfinProvider: ProviderAdapter = {
  id: 'jellyfin',
  name: 'Jellyfin',
  description: 'Your own Jellyfin media server, with server-side transcoding to adaptive HLS.',
  legal: 'Streams media from a server you run or have an account on.',
  capabilities: { movies: true, tv: true, search: true, subtitles: true, adaptive: true },
  timeoutMs: 12_000,
  isConfigured: () => {
    const c = cfg();
    return !!(c.baseUrl && c.token);
  },
  async resolve(ref: ContentRef, ctx: ResolveContext): Promise<StreamCandidate[]> {
    const c = cfg();
    if (!c.baseUrl || !c.token) throw new ProviderError('not-configured', 'Jellyfin is not set up');
    if (ref.url) return [];
    let item: JfItem | null = null;
    if (ref.jellyfinId && ref.kind === 'movie') {
      item = await jf<JfItem>(c, `/Items/${ref.jellyfinId}?Fields=Chapters,ProviderIds${userQ(c)}`, { signal: ctx.signal }).catch(() => null);
    }
    let seriesId = ref.kind === 'tv' ? ref.jellyfinId : undefined;
    if (!item && !seriesId) {
      const type = ref.kind === 'tv' ? 'Series' : 'Movie';
      const data = await jf<{ Items: JfItem[] }>(
        c,
        `/Items?Recursive=true&searchTerm=${encodeURIComponent(ref.title)}&IncludeItemTypes=${type}&Fields=ProviderIds,OriginalTitle&Limit=20${userQ(c)}`,
        { signal: ctx.signal },
      );
      const found = matchItem(data.Items, ref);
      if (!found) throw new ProviderError('not-found', 'Not in your Jellyfin library');
      if (ref.kind === 'tv') seriesId = found.Id;
      else item = found;
    }
    if (ref.kind === 'tv') {
      if (ref.season == null || ref.episode == null) throw new ProviderError('unsupported', 'Pick an episode to play');
      const eps = await jf<{ Items: JfItem[] }>(c, `/Shows/${seriesId}/Episodes?season=${ref.season}&Fields=Chapters${userQ(c)}`, { signal: ctx.signal });
      item = eps.Items.find((e) => e.IndexNumber === ref.episode && (e.ParentIndexNumber ?? ref.season) === ref.season) || null;
      if (!item) throw new ProviderError('not-found', `S${ref.season}E${ref.episode} is not in your library`);
    }
    if (!item) throw new ProviderError('not-found', 'Not in your Jellyfin library');

    const info = await jf<{ MediaSources: JfMediaSource[]; PlaySessionId?: string }>(c, `/Items/${item.Id}/PlaybackInfo?${userQ(c).slice(1)}`, {
      method: 'POST',
      body: '{}',
      signal: ctx.signal,
    });
    const skip = await chapterSegments(c, item, ctx.signal);
    const headers = { Authorization: authHeader(c.token) };
    const out: StreamCandidate[] = [];
    for (const ms of info.MediaSources) {
      const video = ms.MediaStreams.find((s) => s.Type === 'Video');
      const subs: SubtitleTrack[] = ms.MediaStreams.filter((s) => s.Type === 'Subtitle' && (s.IsTextSubtitleStream ?? true)).map((s) => ({
        id: `jf:${item!.Id}:${ms.Id}:${s.Index}`,
        label: s.DisplayTitle || s.Language || `Track ${s.Index}`,
        lang: s.Language?.slice(0, 2),
        url: `${c.baseUrl}/Videos/${item!.Id}/${ms.Id}/Subtitles/${s.Index}/0/Stream.vtt`,
        format: 'vtt',
        headers,
      }));
      const duration = (ms.RunTimeTicks || item.RunTimeTicks || 0) / TICKS || undefined;
      // Ask the server for a stream no richer than the network can sustain and the
      // profile allows, in the most efficient codec this device decodes in hardware.
      // Verified on Jellyfin 12.4: MaxStreamingBitrate alone is NOT honoured for the
      // video encode (segments came out at ~1.9 Mb/s with a 0.3 Mb/s cap); an explicit
      // VideoBitrate + MaxWidth is (0.35 Mb/s total measured).
      const prof = ctx.profile;
      const usable = ctx.bandwidthBps ? ctx.bandwidthBps * (prof?.safety ?? 0.75) : 1_200_000;
      const startTarget = snapTarget(Math.min(usable, prof?.maxBitrate ?? 20_000_000));
      const codecs = await preferredTranscodeCodecs();
      const audioBps = prof?.audioBitrate ?? 128_000;
      const itemId = item.Id;
      const build = (target: number): StreamCandidate => {
        const t = snapTarget(Math.min(target, prof?.maxBitrate ?? 20_000_000));
        // HEVC needs ~40% fewer bits for the same picture, so the same budget buys more pixels.
        const efficiency = codecs.video[0] === 'hevc' ? 0.6 : 1;
        const video = Math.max(120_000, t - audioBps);
        const h = Math.min(heightForBitrate(t / efficiency), prof?.maxHeight ?? 2160);
        // Stream copy passes the original video through when the cap is near the
        // file's AVERAGE bitrate — but VBR peaks then exceed the cap (measured: 1.9 Mb/s
        // copied for a 0.8 Mb/s target). Re-encode unless the budget comfortably covers
        // the original; above that, copying keeps full quality and costs the server nothing.
        const allowCopy = !prof?.saveData && !!ms.Bitrate && t >= ms.Bitrate * 2;
        const params = new URLSearchParams({
          MediaSourceId: ms.Id,
          DeviceId: deviceId(),
          AllowVideoStreamCopy: String(allowCopy),
          AllowAudioStreamCopy: String(allowCopy),
          // A new PlaySessionId per target makes the server start a fresh transcode.
          PlaySessionId: `${info.PlaySessionId || deviceId()}-${t}`,
          VideoCodec: codecs.video.join(','),
          AudioCodec: 'aac,mp3',
          MaxStreamingBitrate: String(t),
          VideoBitrate: String(video),
          AudioBitRate: String(audioBps),
          MaxWidth: String(Math.round((h * 16) / 9)),
          MaxHeight: String(h),
          SegmentContainer: codecs.container,
          SegmentLength: String(prof?.segmentSec ?? 6),
          TranscodingMaxAudioChannels: '2',
          BreakOnNonKeyFrames: 'true',
        });
        return {
          id: `jf:${itemId}:${ms.Id}:hls`,
          providerId: 'jellyfin',
          providerName: 'Jellyfin',
          url: `${c.baseUrl}/Videos/${itemId}/master.m3u8?${params}`,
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
          id: `jf:${item.Id}:${ms.Id}:direct`,
          providerId: 'jellyfin',
          providerName: 'Jellyfin',
          url: `${c.baseUrl}/Videos/${item.Id}/stream?static=true&MediaSourceId=${ms.Id}&ApiKey=${encodeURIComponent(c.token)}`,
          protocol: 'progressive',
          label: `Original file${video?.Height ? ` ${video.Height}p` : ''}`,
          mimeType: container.includes('webm') ? 'video/webm' : 'video/mp4',
          height: video?.Height,
          bitrate: ms.Bitrate,
          sizeBytes: ms.Size,
          durationSec: duration,
          subtitles: subs,
          skipSegments: skip,
        });
      }
    }
    return out;
  },
  async search(query: string, signal: AbortSignal): Promise<Title[]> {
    const c = cfg();
    if (!c.baseUrl || !c.token) return [];
    const data = await jf<{ Items: JfItem[] }>(
      c,
      `/Items?Recursive=true&searchTerm=${encodeURIComponent(query)}&IncludeItemTypes=Movie,Series&Fields=ProviderIds,Overview,OriginalTitle&Limit=12${userQ(c)}`,
      { signal },
    );
    return data.Items.map((i) => itemToTitle(c, i));
  },
};

export async function jellyfinItem(id: string, signal?: AbortSignal): Promise<Title> {
  const c = cfg();
  const it = await jf<JfItem>(c, `/Items/${encodeURIComponent(id)}?Fields=ProviderIds,Overview,OriginalTitle${userQ(c)}`, { signal });
  return itemToTitle(c, it);
}

export async function jellyfinEpisodes(seriesId: string, signal?: AbortSignal) {
  const c = cfg();
  const data = await jf<{ Items: JfItem[] }>(c, `/Shows/${seriesId}/Episodes?Fields=Overview${userQ(c)}`, { signal });
  return data.Items.map((e) => ({
    season: e.ParentIndexNumber ?? 1,
    episode: e.IndexNumber ?? 0,
    title: e.Name,
    overview: e.Overview,
    runtime: e.RunTimeTicks ? Math.round(e.RunTimeTicks / TICKS / 60) : undefined,
    still: e.ImageTags?.Primary ? `${c.baseUrl}/Items/${e.Id}/Images/Primary?maxWidth=400&tag=${e.ImageTags.Primary}` : null,
  }));
}
