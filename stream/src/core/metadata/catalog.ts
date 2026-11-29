/**
 * One façade over every metadata source. Keys say where a title's metadata lives:
 *   tmdb:movie:603 · ia:<identifier> · jf:<jellyfin id>
 * Playable-source lookup is a separate step (sources/engine.ts): finding metadata
 * never implies a working stream, and lacking a stream never hides a title.
 */
import type { ContentRef, Episode, Title, TitleDetails } from '../types';
import * as tmdb from './tmdb';
import { iaMetadata, iaEpisodes, iaThumb, stripHtml, iaSearch, docToTitle } from '../providers/internetArchive';
import { jellyfinEpisodes, jellyfinBrowse } from '../providers/jellyfin';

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
    const items = await jellyfinBrowse(signal, 500);
    const t = items.find((i) => i.key === key || i.jellyfinId === a);
    if (!t) throw new Error('Item not found on your Jellyfin server');
    const eps = t.kind === 'tv' ? await jellyfinEpisodes(t.jellyfinId!, signal) : [];
    const seasons = [...new Set(eps.map((e) => e.season))].map((s) => ({ season: s, name: `Season ${s}`, episodeCount: eps.filter((e) => e.season === s).length }));
    return { ...t, seasons: t.kind === 'tv' ? seasons : undefined };
  }
  throw new Error(`Unknown title key ${key}`);
}

export async function getEpisodes(d: TitleDetails, season: number, signal?: AbortSignal): Promise<Episode[]> {
  if (d.source === 'tmdb' && d.tmdbId) return tmdb.season(d.tmdbId, season, signal);
  if (d.source === 'ia' && d.iaId) return iaEpisodes(await iaMetadata(d.iaId, signal)).filter((e) => e.season === season || season === 1);
  if (d.source === 'jellyfin' && d.jellyfinId) return (await jellyfinEpisodes(d.jellyfinId, signal)).filter((e) => e.season === season);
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
