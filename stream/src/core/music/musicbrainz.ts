/**
 * Music metadata from MusicBrainz (open data, CORS-enabled, no key) with cover
 * art from the Cover Art Archive. This is METADATA ONLY: it tells us an album or
 * song exists, not that it can be played. The UI offers "Find playable versions",
 * which searches the playable providers.
 *
 * MusicBrainz allows ~1 request/second per client and returns 503 when busy, so
 * requests are serialised, spaced, cached for a day, and failures degrade to
 * "metadata unavailable" rather than breaking search.
 */
import { getJson } from '../net/http';
import { cached } from '../store/kv';
import type { MusicMeta } from './types';

const API = 'https://musicbrainz.org/ws/2';
let chain: Promise<unknown> = Promise.resolve();
let last = 0;

function throttled<T>(fn: () => Promise<T>): Promise<T> {
  const run = chain.then(async () => {
    const wait = Math.max(0, 1100 - (Date.now() - last));
    if (wait) await new Promise((r) => setTimeout(r, wait));
    last = Date.now();
    return fn();
  });
  chain = run.catch(() => {});
  return run;
}

export function coverArt(releaseGroupId: string, size: 250 | 500 = 250) {
  return `https://coverartarchive.org/release-group/${releaseGroupId}/front-${size}`;
}

export async function mbSearch(query: string, signal?: AbortSignal): Promise<MusicMeta[]> {
  const q = encodeURIComponent(query);
  const get = <T>(path: string) => cached(`mb:${path}`, 24 * 3600_000, () => throttled(() => getJson<T>(`${API}${path}`, { signal, timeoutMs: 10_000, retries: 0 })));
  const [artists, groups, recordings] = await Promise.allSettled([
    get<{ artists: any[] }>(`/artist?query=${q}&fmt=json&limit=5`),
    get<{ 'release-groups': any[] }>(`/release-group?query=${q}&fmt=json&limit=8`),
    get<{ recordings: any[] }>(`/recording?query=${q}&fmt=json&limit=8`),
  ]);
  const out: MusicMeta[] = [];
  if (artists.status === 'fulfilled')
    for (const a of artists.value.artists || []) out.push({ kind: 'artist', id: a.id, name: a.name, year: a['life-span']?.begin?.slice(0, 4), score: a.score });
  if (groups.status === 'fulfilled')
    for (const g of groups.value['release-groups'] || [])
      out.push({ kind: 'album', id: g.id, name: g.title, artist: g['artist-credit']?.map((c: any) => c.name).join(', '), year: g['first-release-date']?.slice(0, 4), artwork: coverArt(g.id), score: g.score });
  if (recordings.status === 'fulfilled')
    for (const r of recordings.value.recordings || []) {
      const rg = r.releases?.[0]?.['release-group']?.id;
      out.push({ kind: 'song', id: r.id, name: r.title, artist: r['artist-credit']?.map((c: any) => c.name).join(', '), year: r['first-release-date']?.slice(0, 4), artwork: rg ? coverArt(rg) : null, score: r.score });
    }
  if (!out.length && [artists, groups, recordings].every((x) => x.status === 'rejected')) throw new Error('MusicBrainz is busy or unreachable');
  return out.filter((m) => (m.score ?? 100) >= 60);
}
