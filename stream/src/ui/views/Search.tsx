import { useEffect, useRef, useState } from 'preact/hooks';
import { unifiedSearch, localSuggestions, rankHits, type SearchUpdate } from '../../core/metadata/search';
import { indexedTitles } from '../../core/offline/titleIndex';
import { parseQuery } from '../../core/text';
import { lazy, Suspense } from 'preact/compat';

const SearchMusic = lazy(() => import('./SearchMusic').then((m) => ({ default: m.SearchMusic })));
import { isLikelyMediaUrl } from '../../core/providers/direct';
import { addSearchHistory, searchHistory, watchlist, recentlyWatched } from '../../core/store/state';
import { hasTmdb } from '../../core/metadata/tmdb';
import { useDebounced, usePersisted } from '../hooks';
import { Grid, Spinner, Empty } from '../components/Cards';
import { Icon } from '../components/Icon';
import { go, href, titleHref } from '../router';
import type { Title } from '../../core/types';

// Titles seen this session, for instant suggestions before the network answers.
const sessionPool: Title[] = [];

export function Search({ initial }: { initial: string }) {
  const [q, setQ] = useState(initial);
  const debounced = useDebounced(q, 280);
  const [res, setRes] = useState<SearchUpdate | null>(null);
  const recentSearches = usePersisted(searchHistory);
  const inputRef = useRef<HTMLInputElement>(null);
  const isUrl = isLikelyMediaUrl(q);

  useEffect(() => inputRef.current?.focus(), []);

  useEffect(() => {
    const text = debounced.trim();
    if (text.length < 2 || isLikelyMediaUrl(text)) {
      setRes(null);
      return;
    }
    window.history.replaceState(null, '', href('search', { q: text }));
    const ctrl = new AbortController();
    const t0 = performance.now();
    if (typeof navigator !== 'undefined' && navigator.onLine === false) {
      // Offline: search everything this device has already seen.
      indexedTitles().then((pool) => {
        if (ctrl.signal.aborted) return;
        const q = parseQuery(text);
        setRes({ query: q, hits: rankHits(q, pool.map((t) => ({ ...t, sources: ['saved'] }))).slice(0, 60), pending: [], errors: { offline: 'You are offline — showing titles saved on this device' }, done: true });
      });
      return () => ctrl.abort();
    }
    unifiedSearch(text, {
      signal: ctrl.signal,
      onUpdate: (u) => {
        if (u.hits.length && !(window as any).__firstSearchMs) (window as any).__firstSearchMs = performance.now() - t0; // measured by e2e
        setRes(u);
        for (const h of u.hits.slice(0, 20)) if (!sessionPool.some((p) => p.key === h.key)) sessionPool.push(h);
      },
    }).then((u) => {
      if (!ctrl.signal.aborted && u.hits.length) addSearchHistory(text);
    });
    return () => ctrl.abort();
  }, [debounced]);

  const pool = [...watchlist.get(), ...recentlyWatched().map((p) => p.title), ...sessionPool];
  const suggestions = q !== debounced || !res ? localSuggestions(q, pool) : [];

  return (
    <div class="page">
      <form
        class="searchbar"
        onSubmit={(e) => {
          e.preventDefault();
          if (isUrl) go('link', { url: q.trim() });
        }}
      >
        <Icon name={isUrl ? 'link' : 'search'} />
        <input
          ref={inputRef}
          type="search"
          inputMode="search"
          enterKeyHint={isUrl ? 'go' : 'search'}
          placeholder="Films, series, music, people — or paste a link"
          value={q}
          onInput={(e) => setQ((e.target as HTMLInputElement).value)}
          aria-label="Search"
          autoComplete="off"
          spellcheck={false}
        />
        {q && (
          <button type="button" class="icon-btn" onClick={() => setQ('')} aria-label="Clear">
            <Icon name="close" size={18} />
          </button>
        )}
      </form>

      {isUrl && (
        <a class="url-card" href={href('link', { url: q.trim() })}>
          <Icon name="play" />
          <div>
            <b>Play this link</b>
            <div class="muted small">Video or audio: HLS, DASH, MP4, WebM, Ogg, MP3, AAC, FLAC. The link is checked and opened in the right player.</div>
          </div>
        </a>
      )}

      {!q && recentSearches.length > 0 && (
        <div class="pad">
          <div class="row-head">
            <h2>Recent searches</h2>
            <button class="link" onClick={() => searchHistory.set([])}>Clear</button>
          </div>
          <div class="chips">
            {recentSearches.map((h) => (
              <button key={h} class="chip" onClick={() => setQ(h)}>{h}</button>
            ))}
          </div>
        </div>
      )}

      {!q && !hasTmdb() && <p class="muted pad">Searching the Internet Archive{' '}and your Jellyfin library. Add a TMDB key in Settings to search every film and series.</p>}

      {suggestions.length > 0 && (
        <div class="suggestions">
          {suggestions.map((t) => (
            <a key={t.key} href={titleHref(t.key)} class="suggestion">
              <Icon name="search" size={16} /> {t.title} {t.year && <span class="muted">({t.year})</span>}
            </a>
          ))}
        </div>
      )}

      {res && (
        <>
          <div class="search-status muted small">
            {res.query.year && <span class="chip static">Year {res.query.year}</span>}
            {res.query.season != null && <span class="chip static">Season {res.query.season}{res.query.episode != null ? ` · Episode ${res.query.episode}` : ''}</span>}
            {res.person && <span class="chip static">Works of {res.person}</span>}
            {res.pending.length > 0 && <span>Still searching: {res.pending.map(sourceName).join(', ')}…</span>}
            {Object.entries(res.errors).map(([k, v]) => (
              <span key={k} class="warn">{sourceName(k)} unavailable ({v})</span>
            ))}
          </div>
          {res.hits.length > 0 ? (
            <Grid items={res.hits.slice(0, 60)} />
          ) : res.done ? (
            <Empty title="Nothing found">Try a different spelling, the original title, or an actor's name.</Empty>
          ) : (
            <Spinner />
          )}
        </>
      )}
      {debounced.trim().length > 1 && !isUrl && (
        <Suspense fallback={null}>
          <SearchMusic q={debounced.trim()} />
        </Suspense>
      )}
    </div>
  );
}

function sourceName(k: string) {
  return { tmdb: 'TMDB', 'tmdb:people': 'TMDB people', ia: 'Internet Archive', jellyfin: 'Jellyfin', offline: 'Online search' }[k] || k;
}
