/**
 * Unified search pipeline.
 *
 *   parse  →  fan out (TMDB titles, TMDB people, Internet Archive, Jellyfin)
 *          →  typo-tolerant retry when results are weak
 *          →  normalise + merge duplicates across sources
 *          →  rank by fuzzy similarity, year match, popularity, local playability
 *
 * Results stream in: callers get a first ranking as soon as the fastest source
 * answers, then refinements. All sources are optional; a failing one only
 * removes its own results.
 */
import type { Title } from '../types';
import * as tmdb from './tmdb';
import { internetArchiveProvider } from '../providers/internetArchive';
import { registry, isEnabled } from '../providers/registry';
import { bestSimilarity, parseQuery, titleKey, typoTolerantVariant, type ParsedQuery } from '../text';
import { isAbort } from '../net/http';
import { settings } from '../store/state';

export interface SearchHit extends Title {
  score: number;
  sources: string[];
}

export interface SearchUpdate {
  query: ParsedQuery;
  hits: SearchHit[];
  pending: string[];
  errors: Record<string, string>;
  person?: string;
  done: boolean;
}

/** Merge titles that are the same work across sources. */
export function mergeTitles(lists: { source: string; items: Title[] }[]): (Title & { sources: string[] })[] {
  const byKey = new Map<string, Title & { sources: string[] }>();
  const keyOf = (t: Title) => (t.tmdbId ? `tmdb:${t.kind}:${t.tmdbId}` : t.imdbId ? `imdb:${t.imdbId}` : `t:${titleKey(t.title)}:${t.year ?? ''}`);
  const fuzzyIndex = new Map<string, string>(); // title+year -> canonical key
  for (const { source, items } of lists) {
    for (const t of items) {
      let k = keyOf(t);
      const tk = `${titleKey(t.title)}:${t.year ?? ''}`;
      if (!byKey.has(k) && fuzzyIndex.has(tk)) k = fuzzyIndex.get(tk)!;
      const cur = byKey.get(k);
      if (!cur) {
        byKey.set(k, { ...t, sources: [source] });
        fuzzyIndex.set(tk, k);
        if (t.originalTitle) fuzzyIndex.set(`${titleKey(t.originalTitle)}:${t.year ?? ''}`, k);
      } else {
        // TMDB metadata wins for presentation; keep ids from every source.
        const preferNew = t.source === 'tmdb' && cur.source !== 'tmdb';
        const base = preferNew ? { ...t } : { ...cur };
        byKey.set(k, {
          ...base,
          tmdbId: cur.tmdbId ?? t.tmdbId,
          imdbId: cur.imdbId ?? t.imdbId,
          iaId: cur.iaId ?? t.iaId,
          jellyfinId: cur.jellyfinId ?? t.jellyfinId,
          plexId: cur.plexId ?? t.plexId,
          libraryId: cur.libraryId ?? t.libraryId,
          poster: base.poster || cur.poster || t.poster,
          matchedVia: cur.matchedVia ?? t.matchedVia,
          sources: [...new Set([...cur.sources, source])],
        });
      }
    }
  }
  return [...byKey.values()];
}

export function rankHits(q: ParsedQuery, items: (Title & { sources: string[] })[]): SearchHit[] {
  const maxPop = Math.max(1, ...items.filter((i) => i.source === 'tmdb').map((i) => i.popularity || 0));
  return items
    .map((t) => {
      const sim = bestSimilarity(q.text, [t.title, t.originalTitle, ...(t.altTitles || [])]);
      const viaPerson = t.matchedVia ? bestSimilarity(q.text, [t.matchedVia]) : 0;
      const relevance = Math.max(sim, viaPerson * 0.85);
      const pop = t.source === 'tmdb' ? Math.log1p(t.popularity || 0) / Math.log1p(maxPop) : Math.min(1, Math.log10((t.popularity || 1) + 1) / 6);
      const yearScore = q.year ? (t.year === q.year ? 1 : t.year && Math.abs(t.year - q.year) <= 1 ? 0.5 : 0) : 0.5;
      const kindScore = q.kind ? (t.kind === q.kind ? 1 : 0) : 0.5;
      const playable = t.sources.some((s) => s !== 'tmdb') ? 1 : 0;
      const score = 0.6 * relevance + 0.15 * pop + 0.1 * yearScore + 0.05 * kindScore + 0.1 * playable;
      return { ...t, score };
    })
    .filter((h) => h.score > 0.3)
    .sort((a, b) => b.score - a.score);
}

export interface SearchOpts {
  signal: AbortSignal;
  onUpdate: (u: SearchUpdate) => void;
}

export async function unifiedSearch(raw: string, { signal, onUpdate }: SearchOpts): Promise<SearchUpdate> {
  const q = parseQuery(raw);
  const lists: { source: string; items: Title[] }[] = [];
  const errors: Record<string, string> = {};
  const pending = new Set<string>();
  let person: string | undefined;
  const emit = (done = false): SearchUpdate => {
    const u = { query: q, hits: rankHits(q, mergeTitles(lists)), pending: [...pending], errors, person, done };
    if (!signal.aborted) onUpdate(u);
    return u;
  };
  const run = async (name: string, fn: () => Promise<Title[]>) => {
    pending.add(name);
    try {
      const items = await fn();
      lists.push({ source: name.split(':')[0], items });
    } catch (err) {
      if (isAbort(err) || signal.aborted) return;
      errors[name] = err instanceof Error ? err.message : String(err);
    } finally {
      pending.delete(name);
      emit();
    }
  };
  if (!q.text) return emit(true);

  const jobs: Promise<void>[] = [];
  if (tmdb.hasTmdb()) {
    jobs.push(
      run('tmdb', async () => {
        const hits = await tmdb.searchMulti(q.text, { year: q.year, signal });
        // Weak results: retry with a typo-tolerant prefix query.
        const good = hits.filter((h) => bestSimilarity(q.text, [h.title, h.originalTitle]) > 0.7).length;
        if (good < 2) {
          const v = typoTolerantVariant(q.text);
          if (v && v.length >= 3) hits.push(...(await tmdb.searchMulti(v, { year: q.year, signal }).catch(() => [])));
        }
        return hits;
      }),
    );
    jobs.push(
      run('tmdb:people', async () => {
        const r = await tmdb.searchPersonCredits(q.text, signal);
        if (!r || bestSimilarity(q.text, [r.person]) < 0.75) return [];
        person = r.person;
        return r.titles.map((t) => ({ ...t, matchedVia: r.person }));
      }),
    );
  }
  if (settings.get().providers['internet-archive']?.enabled !== false)
    jobs.push(run('ia', () => internetArchiveProvider.search!(q.text, signal)));
  // Every enabled provider that can search its own catalogue (servers, free libraries).
  for (const { adapter } of registry()) {
    if (!adapter.search || adapter.id === 'internet-archive' || !isEnabled(adapter.id) || !adapter.isConfigured()) continue;
    const name = adapter.id.startsWith('server:') ? 'servers' : adapter.id;
    jobs.push(run(`${name}:${adapter.id}`, () => adapter.search!(q.text, signal)));
  }
  await Promise.all(jobs);
  return emit(true);
}

/** Instant local suggestions from things the user has already seen. */
export function localSuggestions(raw: string, pool: Title[], limit = 6): Title[] {
  const q = raw.trim();
  if (q.length < 2) return [];
  const seen = new Set<string>();
  return pool
    .map((t) => ({ t, s: bestSimilarity(q, [t.title, t.originalTitle]) }))
    .filter((x) => x.s > 0.55 && (seen.has(x.t.key) ? false : (seen.add(x.t.key), true)))
    .sort((a, b) => b.s - a.s)
    .slice(0, limit)
    .map((x) => x.t);
}
