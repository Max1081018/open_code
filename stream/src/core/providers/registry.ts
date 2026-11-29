/**
 * Provider registry: every playback source the app knows, with what it offers,
 * whether it needs an account, and live health. Public sources that need no
 * credentials are on by default; connected personal servers appear
 * automatically, one provider per server.
 */
import type { ProviderAdapter } from './types';
import { directProvider } from './direct';
import { internetArchiveProvider } from './internetArchive';
import { offlineProvider } from './offline';
import { commonsProvider, nasaProvider } from './libraries';
import { myLinksProvider } from './myLinks';
import { mbProvider } from './jellyfin';
import { plexProvider } from './plex';
import { allServers, SERVER_LABEL, type MediaServer } from '../servers/servers';
import { settings } from '../store/state';
import { Persisted } from '../store/kv';
import { fetchWithTimeout } from '../net/http';

export type ProviderKind = 'device' | 'library' | 'server' | 'link';

export interface ProviderInfo {
  id: string;
  name: string;
  kind: ProviderKind;
  content: ('movies' | 'tv' | 'music' | 'radio' | 'documentaries')[];
  formats: string[];
  /** Needs the user's own account or key. */
  needsAccount: boolean;
  why?: string;
  /** Lightweight reachability check (no media downloaded). */
  ping?: () => Promise<void>;
}

const STATIC: { adapter: ProviderAdapter; info: Omit<ProviderInfo, 'id' | 'name'> }[] = [
  { adapter: offlineProvider, info: { kind: 'device', content: ['movies', 'tv', 'music'], formats: ['MP4', 'WebM'], needsAccount: false } },
  { adapter: myLinksProvider, info: { kind: 'link', content: ['movies', 'tv'], formats: ['HLS', 'DASH', 'MP4', 'WebM', 'Ogg'], needsAccount: false } },
  {
    adapter: internetArchiveProvider,
    info: { kind: 'library', content: ['movies', 'tv', 'music', 'documentaries'], formats: ['MP4 (H.264)', 'Ogg', 'MP3', 'Ogg Vorbis', 'FLAC'], needsAccount: false, ping: () => pingUrl('https://archive.org/advancedsearch.php?q=identifier%3Aprelinger&rows=0&output=json') },
  },
  {
    adapter: commonsProvider,
    info: { kind: 'library', content: ['movies', 'documentaries', 'music'], formats: ['WebM (VP9)', 'DASH', 'Ogg'], needsAccount: false, ping: () => pingUrl('https://commons.wikimedia.org/w/api.php?action=query&meta=siteinfo&format=json&origin=*', { 'Api-User-Agent': 'OpenStream/0.2 (open-source media player)' }) },
  },
  { adapter: nasaProvider, info: { kind: 'library', content: ['documentaries'], formats: ['MP4 (H.264)'], needsAccount: false, ping: () => pingUrl('https://images-api.nasa.gov/search?q=moon&media_type=video&page_size=1') } },
  { adapter: directProvider, info: { kind: 'link', content: ['movies', 'tv', 'music'], formats: ['HLS', 'DASH', 'MP4', 'WebM', 'Ogg', 'MP3', 'AAC', 'FLAC', 'Opus'], needsAccount: false } },
];

async function pingUrl(url: string, headers?: Record<string, string>) {
  const r = await fetchWithTimeout(url, { headers, timeoutMs: 8000 });
  if (!r.ok) throw new Error(`HTTP ${r.status}`);
}

function serverEntry(s: MediaServer): { adapter: ProviderAdapter; info: ProviderInfo } {
  const adapter = s.kind === 'plex' ? plexProvider(s) : mbProvider(s);
  return {
    adapter,
    info: {
      id: adapter.id,
      name: s.name,
      kind: 'server',
      content: ['movies', 'tv', 'music'],
      formats: ['Adaptive HLS (server transcode)', 'Original files'],
      needsAccount: true,
      why: `${SERVER_LABEL[s.kind]} libraries are private, so the server needs to know it's you.`,
      ping: () => (s.kind === 'plex' ? pingUrl(`${s.baseUrl}/identity`, { Accept: 'application/json' }) : pingUrl(`${s.baseUrl}/System/Info/Public`)),
    },
  };
}

export function registry(): { adapter: ProviderAdapter; info: ProviderInfo }[] {
  return [...STATIC.map((x) => ({ adapter: x.adapter, info: { ...x.info, id: x.adapter.id, name: x.adapter.name } })), ...allServers().map(serverEntry)];
}

export function isEnabled(id: string) {
  return settings.get().providers[id]?.enabled !== false;
}

export function setEnabled(id: string, enabled: boolean) {
  settings.update((s) => ({ ...s, providers: { ...s.providers, [id]: { enabled } } }));
}

/** Providers the source engine queries for a title (links handled separately). */
export function enabledProviders(): ProviderAdapter[] {
  return registry()
    .filter((r) => r.adapter.id !== 'direct' && isEnabled(r.adapter.id))
    .map((r) => r.adapter);
}

// ---------------- health ----------------

export interface Health {
  lastCheck?: number;
  lastOk?: number;
  lastError?: string;
  latencyMs?: number;
  checks: number;
  oks: number;
  /** Consecutive failures: drives background re-check backoff. */
  streak: number;
}

/** Health is device-local (it describes this device's network path), not synced. */
export const health = new Persisted<Record<string, Health>>('os.providerHealth', {});

export function recordHealth(id: string, ok: boolean, latencyMs?: number, error?: string) {
  health.update((all) => {
    const cur = all[id] || { checks: 0, oks: 0, streak: 0 };
    const now = Date.now();
    return {
      ...all,
      [id]: {
        lastCheck: now,
        lastOk: ok ? now : cur.lastOk,
        lastError: ok ? undefined : error,
        latencyMs: latencyMs ?? cur.latencyMs,
        checks: cur.checks + 1,
        oks: cur.oks + (ok ? 1 : 0),
        streak: ok ? 0 : cur.streak + 1,
      },
    };
  });
}

export async function checkProvider(info: ProviderInfo) {
  if (!info.ping) return;
  const t0 = performance.now();
  try {
    await info.ping();
    recordHealth(info.id, true, Math.round(performance.now() - t0));
  } catch (e) {
    recordHealth(info.id, false, undefined, e instanceof Error ? e.message : String(e));
  }
}

/**
 * Background re-checks: healthy providers every 30 min, failing ones with
 * exponential backoff (1, 2, 4 … 60 min), so a dead server costs no data.
 */
export function startHealthMonitor() {
  const tick = () => {
    if (typeof document !== 'undefined' && document.visibilityState !== 'visible') return;
    if (typeof navigator !== 'undefined' && navigator.onLine === false) return;
    const now = Date.now();
    for (const { info } of registry()) {
      if (!info.ping || !isEnabled(info.id)) continue;
      const h = health.get()[info.id];
      const wait = !h ? 0 : h.streak ? Math.min(60, 2 ** (h.streak - 1)) * 60_000 : 30 * 60_000;
      if (!h?.lastCheck || now - h.lastCheck > wait) void checkProvider(info);
    }
  };
  tick();
  return setInterval(tick, 60_000);
}
