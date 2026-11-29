import { useState } from 'preact/hooks';
import * as tmdb from '../../core/metadata/tmdb';
import { iaSearch, docToTitle } from '../../core/providers/internetArchive';
import { settings } from '../../core/store/state';
import { useAsync, usePersisted } from '../hooks';
import { Grid, Spinner, Empty } from '../components/Cards';
import { href } from '../router';
import type { MediaKind, Title } from '../../core/types';

const TABS = [
  { id: 'movies', label: 'Movies' },
  { id: 'tv', label: 'TV Shows' },
  { id: 'trending', label: 'Trending' },
  { id: 'anime', label: 'Anime' },
];

async function load(tab: string, genre: number | undefined, page: number, signal: AbortSignal): Promise<Title[]> {
  if (!tmdb.hasTmdb()) {
    // Without TMDB we can still browse the Archive's public-domain catalogue.
    const extra = tab === 'tv' ? 'collection:(classic_tv)' : tab === 'anime' ? 'collection:(classic_cartoons)' : 'collection:(feature_films)';
    const docs = await iaSearch('', { rows: 40 * page, signal, extra });
    return docs.map(docToTitle);
  }
  if (tab === 'trending') return tmdb.trending('all', 'week', signal);
  if (tab === 'anime') return (await Promise.all([tmdb.anime('tv', signal), tmdb.anime('movie', signal)])).flat();
  const kind: MediaKind = tab === 'tv' ? 'tv' : 'movie';
  if (genre) return tmdb.discover(kind, { with_genres: genre, page }, signal);
  const pages = await Promise.all(Array.from({ length: page }, (_, i) => tmdb.popular(kind, i + 1, signal)));
  return pages.flat();
}

export function Browse({ tab, genre }: { tab: string; genre?: string }) {
  const s = usePersisted(settings);
  const [page, setPage] = useState(1);
  const g = genre ? +genre : undefined;
  const items = useAsync((sig) => load(tab, g, page, sig), [tab, g, page, s.tmdbKey]);
  const kind: MediaKind = tab === 'tv' ? 'tv' : 'movie';
  const genres = useAsync((sig) => (tmdb.hasTmdb() && (tab === 'movies' || tab === 'tv') ? tmdb.genres(kind, sig) : Promise.resolve([])), [tab, s.tmdbKey]);
  return (
    <div class="page">
      <h1 class="page-title">{tab === 'tv' ? 'TV Shows' : tab === 'anime' ? 'Anime' : tab === 'trending' ? 'Trending' : 'Movies'}</h1>
      <div class="tabs">
        {TABS.map((t) => (
          <a key={t.id} class={t.id === tab ? 'active' : ''} href={href(t.id)} onClick={() => setPage(1)}>
            {t.label}
          </a>
        ))}
      </div>
      {!!genres.data?.length && (
        <div class="chips">
          <a class={!g ? 'chip active' : 'chip'} href={href(tab)}>All</a>
          {genres.data.map((x) => (
            <a key={x.id} class={g === x.id ? 'chip active' : 'chip'} href={href(tab, { genre: x.id })}>
              {x.name}
            </a>
          ))}
        </div>
      )}
      {!tmdb.hasTmdb() && <p class="muted pad">Showing public-domain titles from the Internet Archive. Add a TMDB key in Settings for the full catalogue.</p>}
      {items.error && <Empty title="Couldn't load this list">{items.error}</Empty>}
      {items.data && <Grid items={dedupe(items.data)} />}
      {items.loading && <Spinner />}
      {items.data && tab !== 'trending' && tab !== 'anime' && (
        <div class="center pad">
          <button class="btn" onClick={() => setPage((p) => p + 1)} disabled={items.loading}>
            Load more
          </button>
        </div>
      )}
    </div>
  );
}

function dedupe(ts: Title[]) {
  const seen = new Set<string>();
  return ts.filter((t) => (seen.has(t.key) ? false : (seen.add(t.key), true)));
}
