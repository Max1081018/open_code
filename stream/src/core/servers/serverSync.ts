/**
 * Two-way position sync with personal servers:
 *  - out: while playing a server's stream, report position to that server
 *    (Jellyfin/Emby Sessions API, Plex timeline), so its own apps resume here too;
 *  - in: import the server's resume points (watched on a TV, say) into
 *    Continue Watching, when they are newer than what this device knows.
 */
import type { StreamCandidate } from '../types';
import { mbReportProgress, mbResumeItems } from '../providers/jellyfin';
import { plexReportProgress } from '../providers/plex';
import { mbServers, serverById } from './servers';
import { getProgress, playbackKey, saveProgress, progress } from '../store/state';
import { readJson, writeJson } from '../store/kv';

const last = new Map<string, number>();

export function reportServerProgress(c: StreamCandidate | null | undefined, position: number, duration: number, state: 'progress' | 'stop' = 'progress', paused = false) {
  const info = c?.server;
  if (!info) return;
  const s = serverById(info.id);
  if (!s) return;
  const k = `${info.id}:${info.itemId}`;
  const now = Date.now();
  if (state === 'progress' && now - (last.get(k) || 0) < 10_000) return;
  const first = !last.has(k);
  last.set(k, now);
  if (s.kind === 'plex') void plexReportProgress(s.id, info.itemId, position, duration, state === 'stop' ? 'stopped' : paused ? 'paused' : 'playing');
  else void mbReportProgress(s.id, info, position, first ? 'start' : state === 'stop' ? 'stop' : 'progress', paused);
}

/** Pull resume points from every Jellyfin/Emby server (at most every 15 min). */
export async function importServerResume(force = false): Promise<number> {
  const stamp = readJson<number>('os.serverResumeAt', 0);
  if (!force && Date.now() - stamp < 15 * 60_000) return 0;
  writeJson('os.serverResumeAt', Date.now());
  let n = 0;
  for (const s of mbServers()) {
    const items = await mbResumeItems(s).catch(() => []);
    for (const it of items) {
      const titleKey = it.season != null && it.seriesRef ? `jf:${it.seriesRef}` : it.title.key;
      const key = playbackKey(titleKey, it.season, it.episode);
      const local = getProgress(key);
      if (local && local.updatedAt >= it.updatedAt) continue;
      saveProgress({
        key,
        titleKey,
        title: it.season != null ? { ...it.title, key: titleKey, kind: 'tv' } : it.title,
        ref: { kind: it.season != null ? 'tv' : 'movie', title: it.title.title, jellyfinId: it.season != null ? it.seriesRef : it.title.jellyfinId, season: it.season, episode: it.episode },
        position: it.position,
        duration: it.duration,
        season: it.season,
        episode: it.episode,
      });
      n++;
    }
  }
  void progress;
  return n;
}
