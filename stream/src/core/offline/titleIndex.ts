/**
 * A small local index of every title the app has shown, so search keeps working
 * offline (and suggests instantly online). Stored in IndexedDB via the TTL cache,
 * bounded to the most recent 3000 titles.
 */
import type { Title } from '../types';
import { cacheGet, cacheSet } from '../store/kv';

const KEY = 'index:titles';
const MAX = 3000;
let mem: Map<string, Title> | null = null;
let loading: Promise<Map<string, Title>> | null = null;
let dirty = false;

async function load(): Promise<Map<string, Title>> {
  if (mem) return mem;
  if (!loading)
    loading = cacheGet<Title[]>(KEY).then((arr) => {
      mem = new Map((arr || []).map((t) => [t.key, t]));
      return mem;
    });
  return loading;
}

export async function indexTitles(ts: Title[]) {
  if (!ts.length) return;
  const m = await load();
  for (const t of ts) {
    m.delete(t.key);
    // Keep the index lean: no overview text.
    m.set(t.key, { key: t.key, kind: t.kind, title: t.title, originalTitle: t.originalTitle, year: t.year, poster: t.poster, source: t.source, tmdbId: t.tmdbId, iaId: t.iaId, jellyfinId: t.jellyfinId, popularity: t.popularity });
  }
  while (m.size > MAX) m.delete(m.keys().next().value as string);
  if (!dirty) {
    dirty = true;
    setTimeout(() => {
      dirty = false;
      void cacheSet(KEY, [...m.values()], 365 * 24 * 3600_000);
    }, 2000);
  }
}

export async function indexedTitles(): Promise<Title[]> {
  return [...(await load()).values()];
}
