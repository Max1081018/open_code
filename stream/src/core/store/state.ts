/** User state: settings, playback progress, watchlist, history, search history. */
import { readJson } from './kv';
import { createOutbox, SyncedDoc, SyncedMap } from './synced';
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
  /** @deprecated migrated into the servers collection */
  jellyfin: { baseUrl: string; username: string; token: string; userId: string };
  /** Jamendo API client id (free, from devportal.jamendo.com) for Creative Commons music. */
  jamendoClientId: string;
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
  jamendoClientId: '',
};

// ---------- synced collections (local-first; see synced.ts and sync/engine.ts) ----------

export const outbox = createOutbox();
const prefsMap = new SyncedMap<any>('prefs', 'os.s.prefs', outbox);

export const settings = new SyncedDoc<Settings>(prefsMap, 'settings', defaultSettings);
{
  // One-time migration from the pre-sync storage, then merge in defaults for keys
  // added later and turn the old dataSaver / maxHeight pair into a quality profile.
  const legacy = readJson<(Settings & { dataSaver?: boolean; maxHeight?: unknown }) | null>('os.settings', null);
  const cur = (prefsMap.value('settings') ?? legacy ?? defaultSettings) as Settings & { dataSaver?: boolean; maxHeight?: unknown };
  const migrated: Partial<Settings> = {};
  if (!cur.qualityProfile) migrated.qualityProfile = cur.dataSaver ? 'data-saver' : cur.maxHeight && cur.maxHeight !== 'auto' && +cur.maxHeight <= 360 ? 'very-slow' : 'auto';
  const { dataSaver: _d, maxHeight: _m, ...rest } = cur;
  const next = { ...defaultSettings, ...rest, ...migrated, jellyfin: { ...defaultSettings.jellyfin, ...cur.jellyfin } };
  if (JSON.stringify(next) !== JSON.stringify(prefsMap.value('settings'))) {
    // Defaults merged on load must not look newer than a real edit on another device.
    const r = prefsMap.record('settings');
    prefsMap.set('settings', next, r ? r.u : legacy ? 1 : undefined);
  }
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
  /** Watched to (near) the end. */
  completed?: boolean;
}

export interface WatchItem {
  title: Title;
  addedAt: number;
}

export interface Favorite {
  kind: 'title' | 'track' | 'station';
  id: string;
  name: string;
  subtitle?: string;
  image?: string | null;
  /** Enough to play/open it again (Title, Track, …). */
  data: unknown;
  addedAt: number;
}

export interface Playlist {
  id: string;
  name: string;
  /** Track ids in order; full tracks are kept in `tracks`. */
  tracks: unknown[];
  updatedAt: number;
}

/** Pasted links can contain private tokens: their progress stays on this device. */
export const isPrivateKey = (k: string) => k.startsWith('url:') || k.startsWith('direct:');
export const progress = new SyncedMap<ProgressEntry>('progress', 'os.s.progress', outbox, 3000, isPrivateKey);
const watchlistMap = new SyncedMap<WatchItem>('watchlist', 'os.s.watchlist', outbox);
export const favorites = new SyncedMap<Favorite>('favorites', 'os.s.favorites', outbox, 5000, (k) => k.includes(':direct:'));
export const playlists = new SyncedMap<Playlist>('playlists', 'os.s.playlists', outbox);
export const searchHistory = new SyncedDoc<string[]>(prefsMap, 'searchHistory', []);
/** Recently played music + saved positions for long recordings. Track type lives in core/music. */
export const played = new SyncedMap<{ track: any; position: number; at: number }>('played', 'os.s.played', outbox, 300, isPrivateKey);

// Every synced collection must be registered here (eagerly), or a pull that runs
// before a lazy module loads would skip its rows and move the cursor past them.
/** Connected personal media servers (see core/servers/servers.ts). */
export const servers = new SyncedMap<import('../servers/servers').MediaServer>('servers', 'os.s.servers', outbox, 50);

export const syncedCollections = { prefs: prefsMap, progress, watchlist: watchlistMap, favorites, playlists, played, servers };

/** Watchlist as a newest-first list (same shape the UI used before sync). */
export const watchlist = {
  get(): Title[] {
    return Object.values(watchlistMap.get())
      .sort((a, b) => b.addedAt - a.addedAt)
      .map((w) => w.title);
  },
  has: (key: string) => !!watchlistMap.value(key),
  subscribe: (l: () => void) => watchlistMap.subscribe(l),
};

// One-time migration of pre-sync local data.
{
  const oldProgress = readJson<Record<string, ProgressEntry> | null>('os.progress', null);
  if (oldProgress && !Object.keys(progress.records()).length) for (const [k, e] of Object.entries(oldProgress)) progress.set(k, e, e.updatedAt || 1);
  const oldWl = readJson<Title[] | null>('os.watchlist', null);
  if (oldWl && !Object.keys(watchlistMap.records()).length) oldWl.forEach((t, i) => watchlistMap.set(t.key, { title: t, addedAt: oldWl.length - i }, 1 + i));
  const oldSearch = readJson<string[] | null>('os.searchHistory', null);
  if (oldSearch && !prefsMap.record('searchHistory')) prefsMap.set('searchHistory', oldSearch, 1);
}

export function playbackKey(titleKey: string, season?: number, episode?: number) {
  return season != null && episode != null ? `${titleKey}:s${season}:e${episode}` : titleKey;
}

export function saveProgress(e: Omit<ProgressEntry, 'updatedAt' | 'completed'>) {
  const completed = e.duration > 0 && e.position > e.duration - Math.min(60, e.duration * 0.05);
  progress.set(e.key, { ...e, completed, updatedAt: Date.now() });
}

export function getProgress(key: string): ProgressEntry | undefined {
  return progress.value(key);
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
  const seen = new Set<string>();
  return Object.values(progress.get())
    .sort((a, b) => b.updatedAt - a.updatedAt)
    .filter((e) => (seen.has(e.titleKey) ? false : (seen.add(e.titleKey), true)))
    .slice(0, 100);
}

export function toggleWatchlist(t: Title) {
  if (watchlistMap.value(t.key)) watchlistMap.delete(t.key);
  else watchlistMap.set(t.key, { title: t, addedAt: Date.now() });
}

export function favoriteKey(kind: Favorite['kind'], id: string) {
  return `${kind}:${id}`;
}

export function toggleFavorite(f: Omit<Favorite, 'addedAt'>) {
  const k = favoriteKey(f.kind, f.id);
  if (favorites.value(k)) favorites.delete(k);
  else favorites.set(k, { ...f, addedAt: Date.now() });
}

export function isFavorite(kind: Favorite['kind'], id: string) {
  return !!favorites.value(favoriteKey(kind, id));
}

export function addSearchHistory(q: string) {
  const v = q.trim();
  if (v.length < 2) return;
  searchHistory.update((h) => [v, ...h.filter((x) => x.toLowerCase() !== v.toLowerCase())].slice(0, 20));
}
