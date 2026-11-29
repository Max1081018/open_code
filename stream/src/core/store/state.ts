/** User state: settings, playback progress, watchlist, history, search history. */
import { Persisted } from './kv';
import type { Title, ContentRef } from '../types';
import type { ProfileName } from '../playback/profiles';

export interface Settings {
  tmdbKey: string;
  metadataLanguage: string;
  subtitleLanguage: string;
  autoplayNext: boolean;
  autoSwitchSources: boolean;
  /** Quality/data profile; 'auto' follows the measured connection. */
  qualityProfile: ProfileName;
  playbackSpeed: number;
  /** Preferred audio language (ISO 639-1), '' = source default. */
  audioLanguage: string;
  subtitlesOn: boolean;
  showDiagnostics: boolean;
  providers: Record<string, { enabled: boolean }>;
  jellyfin: { baseUrl: string; username: string; token: string; userId: string };
}

export const defaultSettings: Settings = {
  tmdbKey: '',
  metadataLanguage: (typeof navigator !== 'undefined' && navigator.language) || 'en-US',
  subtitleLanguage: ((typeof navigator !== 'undefined' && navigator.language) || 'en').slice(0, 2),
  autoplayNext: true,
  autoSwitchSources: true,
  qualityProfile: 'auto',
  playbackSpeed: 1,
  audioLanguage: '',
  subtitlesOn: false,
  showDiagnostics: false,
  providers: {},
  jellyfin: { baseUrl: '', username: '', token: '', userId: '' },
};

export const settings = new Persisted<Settings>('os.settings', defaultSettings);
// Merge in defaults for keys added after a user first saved settings.
{
  // Merge in defaults for keys added after a user first saved settings, and migrate
  // the old dataSaver / maxHeight pair into a quality profile.
  const cur = settings.get() as Settings & { dataSaver?: boolean; maxHeight?: unknown };
  const migrated: Partial<Settings> = {};
  if (!cur.qualityProfile) migrated.qualityProfile = cur.dataSaver ? 'data-saver' : cur.maxHeight && cur.maxHeight !== 'auto' && +cur.maxHeight <= 360 ? 'very-slow' : 'auto';
  const { dataSaver: _d, maxHeight: _m, ...rest } = cur;
  settings.set({ ...defaultSettings, ...rest, ...migrated, jellyfin: { ...defaultSettings.jellyfin, ...cur.jellyfin } });
}

export interface ProgressEntry {
  key: string; // playback key: title key + optional :sX:eY
  titleKey: string;
  title: Title;
  ref: ContentRef;
  position: number;
  duration: number;
  updatedAt: number;
  season?: number;
  episode?: number;
  episodeTitle?: string;
}

export const progress = new Persisted<Record<string, ProgressEntry>>('os.progress', {});
export const watchlist = new Persisted<Title[]>('os.watchlist', []);
export const recent = new Persisted<string[]>('os.recent', []); // progress keys, newest first
export const searchHistory = new Persisted<string[]>('os.searchHistory', []);

export function playbackKey(titleKey: string, season?: number, episode?: number) {
  return season != null && episode != null ? `${titleKey}:s${season}:e${episode}` : titleKey;
}

export function saveProgress(e: Omit<ProgressEntry, 'updatedAt'>) {
  const entry = { ...e, updatedAt: Date.now() };
  progress.update((p) => ({ ...p, [e.key]: entry }));
  recent.update((r) => [e.key, ...r.filter((k) => k !== e.key)].slice(0, 100));
}

export function getProgress(key: string): ProgressEntry | undefined {
  return progress.get()[key];
}

/** Resume point, or 0 when nearly finished / barely started. */
export function resumePosition(key: string): number {
  const p = getProgress(key);
  if (!p || !p.duration) return p?.position ?? 0;
  if (p.position < 10 || p.position > p.duration - 30) return 0;
  return p.position;
}

export function continueWatching(): ProgressEntry[] {
  const p = progress.get();
  // One row per title: the most recently touched episode.
  const byTitle = new Map<string, ProgressEntry>();
  for (const e of Object.values(p)) {
    if (!e.duration || e.position < 10 || e.position > e.duration - 30) continue;
    const cur = byTitle.get(e.titleKey);
    if (!cur || cur.updatedAt < e.updatedAt) byTitle.set(e.titleKey, e);
  }
  return [...byTitle.values()].sort((a, b) => b.updatedAt - a.updatedAt);
}

export function recentlyWatched(): ProgressEntry[] {
  const p = progress.get();
  const seen = new Set<string>();
  const out: ProgressEntry[] = [];
  for (const k of recent.get()) {
    const e = p[k];
    if (!e || seen.has(e.titleKey)) continue;
    seen.add(e.titleKey);
    out.push(e);
  }
  return out;
}

export function toggleWatchlist(t: Title) {
  watchlist.update((w) => (w.some((x) => x.key === t.key) ? w.filter((x) => x.key !== t.key) : [t, ...w]));
}

export function addSearchHistory(q: string) {
  const v = q.trim();
  if (v.length < 2) return;
  searchHistory.update((h) => [v, ...h.filter((x) => x.toLowerCase() !== v.toLowerCase())].slice(0, 20));
}
