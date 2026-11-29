/**
 * Source sessions started on the details page are kept briefly so that pressing
 * Watch reuses already-verified sources instead of resolving from scratch —
 * the biggest single win for time-to-first-frame.
 */
import { openSession, type SourceSession } from '../core/sources/engine';
import type { ContentRef } from '../core/types';

const TTL = 3 * 60_000;
const cache = new Map<string, { s: SourceSession; at: number }>();

export function refKey(r: ContentRef) {
  return [r.url || '', r.tmdbId || '', r.iaId || '', r.jellyfinId || '', r.title, r.year || '', r.season ?? '', r.episode ?? ''].join('|');
}

export function getSession(ref: ContentRef, fresh = false): SourceSession {
  const k = refKey(ref);
  const hit = cache.get(k);
  if (hit && !fresh && Date.now() - hit.at < TTL) return hit.s;
  hit?.s.abort();
  const s = openSession(ref);
  cache.set(k, { s, at: Date.now() });
  // Bound memory: keep only a handful of sessions.
  if (cache.size > 6) {
    const oldest = [...cache.entries()].sort((a, b) => a[1].at - b[1].at)[0];
    oldest[1].s.abort();
    cache.delete(oldest[0]);
  }
  return s;
}

export function peekSession(ref: ContentRef): SourceSession | undefined {
  const hit = cache.get(refKey(ref));
  return hit && Date.now() - hit.at < TTL ? hit.s : undefined;
}
