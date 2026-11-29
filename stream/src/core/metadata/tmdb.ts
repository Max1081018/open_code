/**
 * TMDB (themoviedb.org) metadata client. Requires the user's own free API key
 * (v3 key or v4 read access token) — set in Settings. Responses are cached in
 * IndexedDB so revisiting a title costs no network at all.
 */
import type { Episode, MediaKind, Person, SeasonSummary, Title, TitleDetails } from '../types';
import { getJson } from '../net/http';
import { cached } from '../store/kv';
import { settings } from '../store/state';
import { scheduler, Priority } from '../net/scheduler';
import { networkMonitor } from '../net/monitor';
import { indexTitles } from '../offline/titleIndex';

const API = 'https://api.themoviedb.org/3';
const IMG = 'https://image.tmdb.org/t/p/';

export const GENRE_ANIMATION = 16;
export const GENRE_DOCUMENTARY = 99;

export function hasTmdb(): boolean {
  return !!settings.get().tmdbKey.trim();
}

/** Smaller images on slow links or in data-saver mode. */
export function img(path: string | null | undefined, kind: 'poster' | 'backdrop' | 'still' | 'profile' = 'poster'): string | null {
  if (!path) return null;
  const q = networkMonitor.snapshot().quality;
  const slow = settings.get().qualityProfile === 'data-saver' || settings.get().qualityProfile === 'very-slow' || q === 'very-poor' || q === 'poor';
  const size = kind === 'backdrop' ? (slow ? 'w780' : 'w1280') : kind === 'still' ? (slow ? 'w185' : 'w300') : kind === 'profile' ? 'w185' : slow ? 'w185' : 'w342';
  return `${IMG}${size}${path}`;
}

async function tmdb<T>(path: string, params: Record<string, string | number | undefined> = {}, opts: { signal?: AbortSignal; ttlMs?: number; priority?: Priority } = {}): Promise<T> {
  const key = settings.get().tmdbKey.trim();
  if (!key) throw new Error('TMDB API key not set');
  const isBearer = key.length > 40; // v4 read access tokens are long JWTs
  const qs = new URLSearchParams();
  qs.set('language', settings.get().metadataLanguage || 'en-US');
  for (const [k, v] of Object.entries(params)) if (v !== undefined && v !== '') qs.set(k, String(v));
  if (!isBearer) qs.set('api_key', key);
  const url = `${API}${path}?${qs}`;
  const cacheKey = `tmdb:${path}?${[...qs.entries()].filter(([k]) => k !== 'api_key').map(([k, v]) => `${k}=${v}`).join('&')}`;
  return cached(cacheKey, opts.ttlMs ?? 24 * 3600_000, () =>
    scheduler.schedule(
      () => getJson<T>(url, { signal: opts.signal, timeoutMs: 10_000, headers: isBearer ? { Authorization: `Bearer ${key}` } : undefined }),
      opts.priority ?? Priority.Interactive,
      opts.signal,
    ),
  );
}

interface TmdbItem {
  id: number;
  media_type?: 'movie' | 'tv' | 'person';
  title?: string;
  name?: string;
  original_title?: string;
  original_name?: string;
  release_date?: string;
  first_air_date?: string;
  overview?: string;
  poster_path?: string | null;
  backdrop_path?: string | null;
  vote_average?: number;
  popularity?: number;
  genre_ids?: number[];
  original_language?: string;
  known_for?: TmdbItem[];
}

interface Paged<T> {
  results: T[];
  total_pages: number;
  page: number;
}

export function toTitle(r: TmdbItem, kindHint?: MediaKind): Title | null {
  const kind = (r.media_type === 'movie' || r.media_type === 'tv' ? r.media_type : kindHint) as MediaKind | undefined;
  if (!kind) return null;
  const date = r.release_date || r.first_air_date;
  return {
    key: `tmdb:${kind}:${r.id}`,
    kind,
    title: r.title || r.name || 'Untitled',
    originalTitle: r.original_title || r.original_name,
    year: date ? parseInt(date.slice(0, 4), 10) || undefined : undefined,
    overview: r.overview,
    poster: img(r.poster_path),
    backdrop: img(r.backdrop_path, 'backdrop'),
    rating: r.vote_average,
    popularity: r.popularity,
    genreIds: r.genre_ids,
    lang: r.original_language,
    tmdbId: r.id,
    source: 'tmdb',
  };
}

const list = (rs: TmdbItem[], kind?: MediaKind) => {
  const out = rs.map((r) => toTitle(r, kind)).filter((t): t is Title => !!t);
  void indexTitles(out); // offline search
  return out;
};

export async function trending(kind: 'all' | MediaKind = 'all', window: 'day' | 'week' = 'week', signal?: AbortSignal) {
  const r = await tmdb<Paged<TmdbItem>>(`/trending/${kind}/${window}`, {}, { signal, ttlMs: 3 * 3600_000 });
  return list(r.results, kind === 'all' ? undefined : kind);
}

export async function popular(kind: MediaKind, page = 1, signal?: AbortSignal) {
  const r = await tmdb<Paged<TmdbItem>>(`/${kind}/popular`, { page }, { signal, ttlMs: 6 * 3600_000 });
  return list(r.results, kind);
}

export async function topRated(kind: MediaKind, signal?: AbortSignal) {
  const r = await tmdb<Paged<TmdbItem>>(`/${kind}/top_rated`, {}, { signal, ttlMs: 12 * 3600_000 });
  return list(r.results, kind);
}

export async function discover(kind: MediaKind, params: Record<string, string | number>, signal?: AbortSignal) {
  const r = await tmdb<Paged<TmdbItem>>(`/discover/${kind}`, { sort_by: 'popularity.desc', include_adult: 'false', ...params }, { signal, ttlMs: 6 * 3600_000 });
  return list(r.results, kind);
}

export function anime(kind: MediaKind, signal?: AbortSignal) {
  return discover(kind, { with_genres: GENRE_ANIMATION, with_original_language: 'ja' }, signal);
}

export async function genres(kind: MediaKind, signal?: AbortSignal): Promise<{ id: number; name: string }[]> {
  const r = await tmdb<{ genres: { id: number; name: string }[] }>(`/genre/${kind}/list`, {}, { signal, ttlMs: 7 * 24 * 3600_000 });
  return r.genres;
}

export async function searchMulti(query: string, opts: { year?: number; signal?: AbortSignal; page?: number } = {}): Promise<Title[]> {
  const r = await tmdb<Paged<TmdbItem>>('/search/multi', { query, include_adult: 'false', page: opts.page ?? 1 }, { signal: opts.signal, ttlMs: 6 * 3600_000 });
  const people = r.results.filter((x) => x.media_type === 'person');
  const titles = list(r.results.filter((x) => x.media_type !== 'person'));
  // A person match ("tom hanks", "nolan") contributes their best-known work.
  for (const p of people.slice(0, 2)) titles.push(...list(p.known_for || []).map((t) => ({ ...t, matchedVia: (p as any).name as string })));
  if (opts.year) return titles.filter((t) => !t.year || Math.abs(t.year - opts.year!) <= 1);
  return titles;
}

export async function searchKind(kind: MediaKind, query: string, year?: number, signal?: AbortSignal) {
  const r = await tmdb<Paged<TmdbItem>>(`/search/${kind}`, { query, include_adult: 'false', ...(year ? (kind === 'movie' ? { year } : { first_air_date_year: year }) : {}) }, { signal, ttlMs: 6 * 3600_000 });
  return list(r.results, kind);
}

/** Actor/director search: full combined credits of the best person match. */
export async function searchPersonCredits(query: string, signal?: AbortSignal): Promise<{ person: string; titles: Title[] } | null> {
  const r = await tmdb<Paged<{ id: number; name: string; known_for_department?: string; popularity?: number }>>('/search/person', { query, include_adult: 'false' }, { signal, ttlMs: 24 * 3600_000 });
  const p = r.results[0];
  if (!p) return null;
  const c = await tmdb<{ cast: TmdbItem[]; crew: (TmdbItem & { job?: string })[] }>(`/person/${p.id}/combined_credits`, {}, { signal, ttlMs: 24 * 3600_000 });
  const crew = c.crew.filter((x) => x.job === 'Director' || x.job === 'Creator');
  const seen = new Set<string>();
  const titles = list([...crew, ...c.cast].sort((a, b) => (b.popularity || 0) - (a.popularity || 0))).filter((t) => (seen.has(t.key) ? false : (seen.add(t.key), true)));
  return { person: p.name, titles: titles.slice(0, 40) };
}

interface TmdbDetails extends TmdbItem {
  runtime?: number;
  episode_run_time?: number[];
  genres?: { id: number; name: string }[];
  tagline?: string;
  seasons?: { season_number: number; name: string; episode_count: number; air_date?: string; poster_path?: string | null }[];
  credits?: { cast: { name: string; character?: string; profile_path?: string | null }[]; crew: { name: string; job?: string; profile_path?: string | null }[] };
  created_by?: { name: string; profile_path?: string | null }[];
  recommendations?: Paged<TmdbItem>;
  similar?: Paged<TmdbItem>;
  external_ids?: { imdb_id?: string | null };
  imdb_id?: string | null;
  alternative_titles?: { titles?: { title: string }[]; results?: { title: string }[] };
  translations?: { translations: { data?: { title?: string; name?: string } }[] };
  videos?: { results: { site: string; type: string; key: string; official?: boolean }[] };
}

export async function details(kind: MediaKind, id: number, signal?: AbortSignal): Promise<TitleDetails> {
  const d = await tmdb<TmdbDetails>(`/${kind}/${id}`, { append_to_response: 'credits,recommendations,external_ids,alternative_titles,translations,videos' }, { signal, ttlMs: 24 * 3600_000 });
  const base = toTitle({ ...d, media_type: kind })!;
  const alts = new Set<string>();
  for (const a of d.alternative_titles?.titles || d.alternative_titles?.results || []) alts.add(a.title);
  for (const t of d.translations?.translations || []) {
    const n = t.data?.title || t.data?.name;
    if (n) alts.add(n);
  }
  const directors: Person[] = (d.credits?.crew || []).filter((c) => c.job === 'Director').map((c) => ({ name: c.name, role: 'Director', profile: img(c.profile_path, 'profile') }));
  const creators: Person[] = (d.created_by || []).map((c) => ({ name: c.name, role: 'Creator', profile: img(c.profile_path, 'profile') }));
  const trailer = d.videos?.results.find((v) => v.site === 'YouTube' && v.type === 'Trailer' && v.official) || d.videos?.results.find((v) => v.site === 'YouTube' && v.type === 'Trailer');
  const seasons: SeasonSummary[] | undefined = d.seasons
    ?.filter((s) => s.episode_count > 0)
    .map((s) => ({ season: s.season_number, name: s.name, episodeCount: s.episode_count, airDate: s.air_date, poster: img(s.poster_path) }))
    .sort((a, b) => (a.season === 0 ? 1 : b.season === 0 ? -1 : a.season - b.season));
  return {
    ...base,
    imdbId: d.imdb_id || d.external_ids?.imdb_id || undefined,
    altTitles: [...alts].filter((a) => a && a !== base.title),
    runtime: d.runtime || d.episode_run_time?.[0],
    genres: d.genres?.map((g) => g.name),
    tagline: d.tagline,
    seasons,
    cast: (d.credits?.cast || []).slice(0, 15).map((c) => ({ name: c.name, role: c.character, profile: img(c.profile_path, 'profile') })),
    crew: [...creators, ...directors],
    related: list((d.recommendations?.results.length ? d.recommendations.results : d.similar?.results) || [], kind).slice(0, 18),
    trailerYouTubeKey: trailer?.key,
  };
}

export async function season(tvId: number, n: number, signal?: AbortSignal): Promise<Episode[]> {
  const d = await tmdb<{ episodes: { episode_number: number; season_number: number; name: string; overview?: string; air_date?: string; still_path?: string | null; runtime?: number }[] }>(
    `/tv/${tvId}/season/${n}`,
    {},
    { signal, ttlMs: 24 * 3600_000 },
  );
  return d.episodes.map((e) => ({
    season: e.season_number,
    episode: e.episode_number,
    title: e.name,
    overview: e.overview,
    airDate: e.air_date,
    still: img(e.still_path, 'still'),
    runtime: e.runtime,
  }));
}
