/**
 * One façade over every metadata source. Keys say where a title's metadata lives:
 *   tmdb:movie:603 · ia:<identifier> · jf:<server>/<item> · plex:<server>/<ratingKey>
 *   commons:File:<name> · nasa:<nasa_id>
 * Playable-source lookup is a separate step (sources/engine.ts): finding metadata
 * never implies a working stream, and lacking a stream never hides a title.
 */
import type { ContentRef, Episode, Title, TitleDetails } from '../types';
import * as tmdb from './tmdb';
import { iaMetadata, iaEpisodes, iaThumb, stripHtml, iaSearch, docToTitle } from '../providers/internetArchive';
import { jellyfinEpisodes, jellyfinItem } from '../providers/jellyfin';
import { plexEpisodes, plexItem } from '../providers/plex';
import { commonsDetails, nasaDetails } from '../providers/libraries';
import { indexedTitles } from '../offline/titleIndex';

const first = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);

export async function getDetails(key: string, signal?: AbortSignal): Promise<TitleDetails> {
  const [src, a, b] = key.split(':');
  if (src === 'tmdb') return tmdb.details(a as 'movie' | 'tv', +b, signal);
  if (src === 'ia') {
    const id = key.slice(3);
    const m = await iaMetadata(id, signal);
    const eps = iaEpisodes(m);
    const year = parseInt(m.metadata.year || m.metadata.date || '', 10);
    return {
      key,
      kind: eps.length > 1 ? 'tv' : 'movie',
      title: first(m.metadata.title) || id,
      year: Number.isFinite(year) ? year : undefined,
      overview: stripHtml(first(m.metadata.description) || ''),
      poster: iaThumb(id),
      backdrop: null,
      iaId: id,
      source: 'ia',
      seasons: eps.length > 1 ? [{ season: 1, name: 'Videos in this item', episodeCount: eps.length }] : undefined,
      genres: ([] as string[]).concat(m.metadata.subject || []).flatMap((x) => x.split(/[;,]/)).map((x) => x.trim()).filter((x) => x && x.length < 24).slice(0, 3),
    };
  }
  if (src === 'jf') {
    const t = await jellyfinItem(key.slice(3), signal);
    const eps = t.kind === 'tv' ? await jellyfinEpisodes(t.jellyfinId!, signal) : [];
    return { ...t, seasons: t.kind === 'tv' ? seasonsOf(eps) : undefined };
  }
  if (src === 'plex') {
    const t = await plexItem(key.slice(5), signal);
    const eps = t.kind === 'tv' ? await plexEpisodes(t.plexId!, signal) : [];
    return { ...t, seasons: t.kind === 'tv' ? seasonsOf(eps) : undefined };
  }
  if (src === 'commons' || src === 'nasa') {
    try {
      if (src === 'commons') {
        const d = await commonsDetails(key.slice(8), signal);
        return { ...d.title, genres: [d.license] };
      }
      return { ...(await nasaDetails(key.slice(5), signal)), genres: ['NASA', 'Public domain'] };
    } catch (e) {
      // The library is unreachable or rate-limiting: show what search already told us.
      const known = (await indexedTitles()).find((t) => t.key === key);
      if (known) return { ...known };
      throw e;
    }
  }
  void a;
  throw new Error(`Unknown title key ${key}`);
}

function seasonsOf(eps: Episode[]) {
  return [...new Set(eps.map((e) => e.season))].sort((x, y) => x - y).map((n) => ({ season: n, name: `Season ${n}`, episodeCount: eps.filter((e) => e.season === n).length }));
}

export async function getEpisodes(d: TitleDetails, season: number, signal?: AbortSignal): Promise<Episode[]> {
  if (d.source === 'tmdb' && d.tmdbId) return tmdb.season(d.tmdbId, season, signal);
  if (d.source === 'ia' && d.iaId) return iaEpisodes(await iaMetadata(d.iaId, signal)).filter((e) => e.season === season || season === 1);
  if (d.source === 'jellyfin' && d.jellyfinId) return (await jellyfinEpisodes(d.jellyfinId, signal)).filter((e) => e.season === season);
  if (d.source === 'plex' && d.plexId) return (await plexEpisodes(d.plexId, signal)).filter((e) => e.season === season);
  return [];
}

/** Everything a provider might need to find this title or episode. */
export function contentRef(d: TitleDetails | Title, ep?: Episode): ContentRef {
  const isIaEpisode = d.source === 'ia' && ep?.sourceRef;
  return {
    kind: d.kind,
    title: d.title,
    year: d.year,
    tmdbId: d.tmdbId,
    imdbId: d.imdbId,
    iaId: d.iaId,
    jellyfinId: d.jellyfinId,
    plexId: d.plexId,
    libraryId: d.libraryId,
    altTitles: [d.originalTitle, ...(d.altTitles || [])].filter((x): x is string => !!x && x !== d.title).slice(0, 25),
    season: ep?.season,
    episode: ep?.episode,
    episodeTitle: ep?.title,
    sourceRef: isIaEpisode ? ep!.sourceRef : undefined,
  };
}

/** Rows for the home screen that need no API key. */
export async function publicDomainRows(signal?: AbortSignal) {
  const [films, tv, noir] = await Promise.all([
    iaSearch('', { rows: 24, signal, extra: 'collection:(feature_films)' }),
    iaSearch('', { rows: 24, signal, extra: 'collection:(classic_tv)' }),
    iaSearch('', { rows: 24, signal, extra: 'collection:(Film_Noir)' }),
  ]);
  return [
    { title: 'Public-domain feature films', items: films.map(docToTitle) },
    { title: 'Classic TV', items: tv.map(docToTitle) },
    { title: 'Film noir', items: noir.map(docToTitle) },
  ];
}
