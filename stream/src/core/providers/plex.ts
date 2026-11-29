/**
 * Plex Media Server, through Plex's documented client flow:
 *   1. PIN sign-in: POST https://plex.tv/api/v2/pins → user approves at
 *      app.plex.tv/auth → poll the PIN for an auth token (no password ever
 *      touches this app).
 *   2. Server discovery: GET https://plex.tv/api/v2/resources (connections + a
 *      per-server access token).
 *   3. Library: /hubs/search, /library/metadata/{key}(/children), /library/sections.
 *   4. Playback: /video/:/transcode/universal/start.m3u8 (server-side HLS
 *      transcode capped to the profile) or the original Part file.
 *   5. Progress: /:/timeline so Plex's own apps resume at the same point.
 * plex.tv answers with CORS headers (checked). Written to Plex's public API; it
 * has not been exercised against a live Plex server here (none was available).
 */
import type { ContentRef, Episode, StreamCandidate, Title } from '../types';
import { ProviderError } from '../types';
import { fetchWithTimeout, HttpError } from '../net/http';
import { bestSimilarity } from '../text';
import { hasTmdb } from '../metadata/tmdb';
import { plexServers, splitRef, joinRef, type MediaServer } from '../servers/servers';
import { deviceId, heightForBitrate, snapTarget } from './jellyfin';
import type { ProviderAdapter, ResolveContext } from './types';

const PRODUCT = 'OpenStream';

export function plexClientHeaders(token?: string): Record<string, string> {
  const h: Record<string, string> = { Accept: 'application/json', 'X-Plex-Product': PRODUCT, 'X-Plex-Client-Identifier': deviceId(), 'X-Plex-Platform': 'Web', 'X-Plex-Device': 'Browser', 'X-Plex-Version': '0.2.0' };
  if (token) h['X-Plex-Token'] = token;
  return h;
}

// ---------------- sign-in ----------------

export async function plexCreatePin(): Promise<{ id: number; code: string; authUrl: string }> {
  const res = await fetchWithTimeout('https://plex.tv/api/v2/pins?strong=true', { method: 'POST', headers: plexClientHeaders(), timeoutMs: 15_000 });
  if (!res.ok) throw new Error(`plex.tv refused the sign-in request (HTTP ${res.status})`);
  const pin = (await res.json()) as { id: number; code: string };
  const q = new URLSearchParams({ clientID: deviceId(), code: pin.code, 'context[device][product]': PRODUCT });
  return { ...pin, authUrl: `https://app.plex.tv/auth#?${q}` };
}

/** Poll until the user approves (or the PIN expires). */
export async function plexWaitForToken(pinId: number, signal?: AbortSignal): Promise<string> {
  for (let i = 0; i < 180; i++) {
    if (signal?.aborted) throw new Error('Cancelled');
    const res = await fetchWithTimeout(`https://plex.tv/api/v2/pins/${pinId}`, { headers: plexClientHeaders(), timeoutMs: 10_000, signal });
    if (res.ok) {
      const p = (await res.json()) as { authToken?: string | null };
      if (p.authToken) return p.authToken;
    }
    await new Promise((r) => setTimeout(r, 2000));
  }
  throw new Error('Plex sign-in timed out');
}

interface PlexResource {
  name: string;
  provides: string;
  accessToken?: string;
  clientIdentifier: string;
  connections: { uri: string; local: boolean; relay: boolean; protocol: string }[];
}

/** Servers this Plex account can use, with the best connection for a browser (HTTPS, non-relay first). */
export async function plexDiscoverServers(userToken: string): Promise<Omit<MediaServer, 'id' | 'addedAt'>[]> {
  const res = await fetchWithTimeout('https://plex.tv/api/v2/resources?includeHttps=1&includeRelay=1', { headers: plexClientHeaders(userToken), timeoutMs: 15_000 });
  if (!res.ok) throw new Error(`Couldn't list your Plex servers (HTTP ${res.status})`);
  const list = (await res.json()) as PlexResource[];
  return list
    .filter((r) => r.provides.split(',').includes('server'))
    .map((r) => {
      const conns = [...r.connections].sort((a, b) => Number(a.protocol !== 'https') - Number(b.protocol !== 'https') || Number(a.relay) - Number(b.relay) || Number(a.local) - Number(b.local));
      return { kind: 'plex' as const, name: r.name, baseUrl: conns[0]?.uri?.replace(/\/+$/, '') || '', token: r.accessToken || userToken, userId: r.clientIdentifier, canDownload: true };
    })
    .filter((s) => s.baseUrl);
}

// ---------------- library ----------------

async function px<T>(s: MediaServer, path: string, signal?: AbortSignal): Promise<T> {
  const res = await fetchWithTimeout(`${s.baseUrl}${path}${path.includes('?') ? '&' : '?'}includeGuids=1`, { headers: plexClientHeaders(s.token), signal, timeoutMs: 10_000 });
  if (res.status === 401) throw new ProviderError('auth', `${s.name} rejected the saved Plex sign-in`);
  if (!res.ok) throw new HttpError(`Plex HTTP ${res.status}`, res.status, path);
  return res.json() as Promise<T>;
}

interface PlexMeta {
  ratingKey: string;
  key: string;
  type: string;
  title: string;
  originalTitle?: string;
  year?: number;
  summary?: string;
  thumb?: string;
  duration?: number;
  index?: number;
  parentIndex?: number;
  viewOffset?: number;
  grandparentTitle?: string;
  parentTitle?: string;
  parentRatingKey?: string;
  Guid?: { id: string }[];
  Media?: { bitrate?: number; height?: number; container?: string; videoCodec?: string; Part: { key: string; size?: number; container?: string }[] }[];
}

const guid = (m: PlexMeta, scheme: string) => m.Guid?.find((g) => g.id.startsWith(`${scheme}://`))?.id.split('://')[1];

export function plexImage(s: MediaServer, path?: string, w = 300) {
  if (!path) return null;
  return `${s.baseUrl}/photo/:/transcode?width=${w}&height=${Math.round(w * 1.5)}&minSize=1&url=${encodeURIComponent(path)}&X-Plex-Token=${encodeURIComponent(s.token)}`;
}

export function plexToTitle(s: MediaServer, m: PlexMeta): Title {
  const tmdb = guid(m, 'tmdb');
  const kind = m.type === 'show' ? 'tv' : 'movie';
  return {
    key: tmdb && hasTmdb() ? `tmdb:${kind}:${tmdb}` : `plex:${joinRef(s, m.ratingKey)}`,
    kind,
    title: m.title,
    originalTitle: m.originalTitle,
    year: m.year,
    overview: m.summary,
    poster: plexImage(s, m.thumb),
    tmdbId: tmdb ? +tmdb : undefined,
    imdbId: guid(m, 'imdb'),
    plexId: joinRef(s, m.ratingKey),
    source: 'plex',
  };
}

export async function plexSearch(s: MediaServer, query: string, signal?: AbortSignal): Promise<PlexMeta[]> {
  const d = await px<{ MediaContainer: { Hub?: { type: string; Metadata?: PlexMeta[] }[] } }>(s, `/hubs/search?query=${encodeURIComponent(query)}&limit=15`, signal);
  return (d.MediaContainer.Hub || []).flatMap((h) => h.Metadata || []);
}

export async function plexBrowse(s: MediaServer, signal?: AbortSignal, limit = 30): Promise<Title[]> {
  const d = await px<{ MediaContainer: { Metadata?: PlexMeta[] } }>(s, `/library/recentlyAdded?X-Plex-Container-Start=0&X-Plex-Container-Size=${limit}`, signal);
  return (d.MediaContainer.Metadata || []).filter((m) => m.type === 'movie' || m.type === 'show').map((m) => plexToTitle(s, m));
}

export async function plexItem(ref: string, signal?: AbortSignal): Promise<Title> {
  const { server: s, itemId } = splitRef(ref, 'plex');
  if (!s) throw new Error('That Plex server is no longer connected');
  const d = await px<{ MediaContainer: { Metadata: PlexMeta[] } }>(s, `/library/metadata/${itemId}`, signal);
  return plexToTitle(s, d.MediaContainer.Metadata[0]);
}

export async function plexEpisodes(ref: string, signal?: AbortSignal): Promise<Episode[]> {
  const { server: s, itemId } = splitRef(ref, 'plex');
  if (!s) return [];
  const d = await px<{ MediaContainer: { Metadata?: PlexMeta[] } }>(s, `/library/metadata/${itemId}/allLeaves`, signal);
  return (d.MediaContainer.Metadata || []).map((e) => ({
    season: e.parentIndex ?? 1,
    episode: e.index ?? 0,
    title: e.title,
    overview: e.summary,
    runtime: e.duration ? Math.round(e.duration / 60000) : undefined,
    still: plexImage(s, e.thumb, 400),
  }));
}

export function matchPlex(items: PlexMeta[], ref: ContentRef): PlexMeta | null {
  const want = ref.kind === 'tv' ? 'show' : 'movie';
  let best: { m: PlexMeta; score: number } | null = null;
  for (const m of items.filter((x) => x.type === want)) {
    if (ref.tmdbId && guid(m, 'tmdb') === String(ref.tmdbId)) return m;
    if (ref.imdbId && guid(m, 'imdb') === ref.imdbId) return m;
    let sc = bestSimilarity(m.title, [ref.title, ...(ref.altTitles || [])]);
    if (ref.year && m.year) sc += Math.abs(m.year - ref.year) <= 1 ? 0.1 : -0.4;
    if (!best || sc > best.score) best = { m, score: sc };
  }
  return best && best.score >= 0.85 ? best.m : null;
}

/** The provider for one connected Plex server. */
export function plexProvider(s: MediaServer): ProviderAdapter {
  return {
    id: `server:${s.id}`,
    name: s.name || 'Plex',
    description: `Your Plex server "${s.name}", transcoded by the server to the bitrate your connection sustains.`,
    legal: 'Streams media from a server you run or have been given access to.',
    capabilities: { movies: true, tv: true, search: true, subtitles: false, adaptive: true },
    timeoutMs: 12_000,
    isConfigured: () => !!(s.baseUrl && s.token),
    async search(query, signal) {
      return (await plexSearch(s, query, signal)).filter((m) => m.type === 'movie' || m.type === 'show').map((m) => plexToTitle(s, m));
    },
    resolve: (ref, ctx) => plexResolve(s, ref, ctx),
  };
}

async function plexResolve(s: MediaServer, ref: ContentRef, ctx: ResolveContext): Promise<StreamCandidate[]> {
  if (ref.url) return [];
  const providerId = `server:${s.id}`;
  const own = ref.plexId ? splitRef(ref.plexId, 'plex') : null;
  let key = own?.server?.id === s.id ? own.itemId : undefined;
  if (!key) {
    const found = matchPlex(await plexSearch(s, ref.title, ctx.signal), ref);
    if (!found) throw new ProviderError('not-found', `Not in ${s.name}`);
    key = found.ratingKey;
  }
  if (ref.kind === 'tv') {
    if (ref.season == null || ref.episode == null) throw new ProviderError('unsupported', 'Pick an episode to play');
    const d = await px<{ MediaContainer: { Metadata?: PlexMeta[] } }>(s, `/library/metadata/${key}/allLeaves`, ctx.signal);
    const ep = (d.MediaContainer.Metadata || []).find((e) => e.parentIndex === ref.season && e.index === ref.episode);
    if (!ep) throw new ProviderError('not-found', `S${ref.season}E${ref.episode} is not in ${s.name}`);
    key = ep.ratingKey;
  }
  const meta = (await px<{ MediaContainer: { Metadata: PlexMeta[] } }>(s, `/library/metadata/${key}`, ctx.signal)).MediaContainer.Metadata[0];
  const media = meta.Media?.[0];
  const part = media?.Part?.[0];
  const prof = ctx.profile;
  const usable = ctx.bandwidthBps ? ctx.bandwidthBps * (prof?.safety ?? 0.75) : 1_200_000;
  const tok = encodeURIComponent(s.token);
  const session = `${deviceId()}-${Date.now().toString(36)}`;
  const build = (target: number): StreamCandidate => {
    const t = snapTarget(Math.min(target, prof?.maxBitrate ?? 20_000_000));
    const h = Math.min(heightForBitrate(t), prof?.maxHeight ?? 2160);
    const q = new URLSearchParams({
      path: `/library/metadata/${key}`,
      protocol: 'hls',
      directPlay: '0',
      directStream: t >= (media?.bitrate || Infinity) * 2000 ? '1' : '0',
      fastSeek: '1',
      mediaIndex: '0',
      partIndex: '0',
      videoBitrate: String(Math.round((t - (prof?.audioBitrate ?? 128_000)) / 1000)),
      maxVideoBitrate: String(Math.round(t / 1000)),
      videoResolution: `${Math.round((h * 16) / 9)}x${h}`,
      audioBitrate: String(Math.round((prof?.audioBitrate ?? 128_000) / 1000)),
      session: `${session}-${t}`,
      'X-Plex-Product': PRODUCT,
      'X-Plex-Client-Identifier': deviceId(),
      'X-Plex-Platform': 'Chrome',
      'X-Plex-Token': s.token,
    });
    return {
      id: `${providerId}:${key}:hls`,
      providerId,
      providerName: s.name,
      url: `${s.baseUrl}/video/:/transcode/universal/start.m3u8?${q}`,
      protocol: 'hls',
      label: `Adaptive transcode · ${h}p`,
      height: h,
      bitrate: t,
      targetBitrate: t,
      durationSec: meta.duration ? meta.duration / 1000 : undefined,
      subtitles: [],
      retarget: build,
      server: { id: s.id, itemId: key! },
      notes: [`Plex transcode ${(t / 1e6).toFixed(2)} Mb/s ≤${h}p`],
    };
  };
  const out = [build(snapTarget(Math.min(usable, prof?.maxBitrate ?? 20_000_000)))];
  if (part && /mp4|mov|webm|m4v/.test(part.container || media?.container || '')) {
    const fileUrl = `${s.baseUrl}${part.key}?X-Plex-Token=${tok}`;
    out.push({
      id: `${providerId}:${key}:direct`,
      providerId,
      providerName: s.name,
      url: fileUrl,
      protocol: 'progressive',
      label: `Original file${media?.height ? ` ${media.height}p` : ''}`,
      height: media?.height,
      bitrate: media?.bitrate ? media.bitrate * 1000 : undefined,
      sizeBytes: part.size,
      durationSec: meta.duration ? meta.duration / 1000 : undefined,
      subtitles: [],
      server: { id: s.id, itemId: key! },
      download: { url: `${fileUrl}&download=1`, label: 'Original file', resumable: true, sizeBytes: part.size, permission: 'Your Plex server' },
    });
  }
  return out;
}

/** Plex timeline: keeps Plex's own resume point in step with OpenStream. */
export async function plexReportProgress(serverId: string, itemId: string, positionSec: number, durationSec: number, state: 'playing' | 'paused' | 'stopped') {
  const s = plexServers().find((x) => x.id === serverId);
  if (!s) return;
  const q = new URLSearchParams({ ratingKey: itemId, key: `/library/metadata/${itemId}`, state, time: String(Math.round(positionSec * 1000)), duration: String(Math.round(durationSec * 1000)) });
  await fetchWithTimeout(`${s.baseUrl}/:/timeline?${q}`, { headers: plexClientHeaders(s.token), timeoutMs: 8000 }).catch(() => {});
}

// ---------------- music ----------------

export async function plexMusicSearch(s: MediaServer, query: string, signal?: AbortSignal) {
  const items = query ? await plexSearch(s, query, signal) : (await px<{ MediaContainer: { Metadata?: PlexMeta[] } }>(s, `/library/recentlyAdded?type=10&X-Plex-Container-Size=30`, signal)).MediaContainer.Metadata || [];
  return items
    .filter((m) => m.type === 'track' && m.Media?.[0]?.Part?.[0])
    .map((m) => ({
      id: `plex:${joinRef(s, m.ratingKey)}`,
      provider: 'plex' as const,
      title: m.title,
      artist: m.grandparentTitle,
      album: m.parentTitle,
      albumId: m.parentRatingKey ? `plex:${joinRef(s, m.parentRatingKey)}` : undefined,
      artwork: plexImage(s, m.thumb, 300),
      durationSec: m.duration ? m.duration / 1000 : undefined,
      renditions: [
        // Server-side transcode for low data, original for "Maximum".
        { url: `${s.baseUrl}/music/:/transcode/universal/start.mp3?path=${encodeURIComponent(`/library/metadata/${m.ratingKey}`)}&protocol=http&musicBitrate=96&X-Plex-Token=${encodeURIComponent(s.token)}&X-Plex-Client-Identifier=${deviceId()}`, mime: 'audio/mpeg', bitrate: 96_000, label: 'Transcoded 96 kb/s' },
        { url: `${s.baseUrl}${m.Media![0].Part[0].key}?X-Plex-Token=${encodeURIComponent(s.token)}`, mime: 'audio/mpeg', bitrate: 140_000_000, label: 'Original' },
      ],
    }));
}
