/**
 * Downloaded copies as a playback source. Because it plugs into the normal
 * source engine, a downloaded title is chosen automatically (it verifies
 * instantly and needs no network), including when you're offline.
 */
import type { ContentRef, StreamCandidate } from '../types';
import type { ProviderAdapter } from './types';
import { downloads, downloadedUrl } from '../offline/downloads';

export function videoDownloadId(titleKey: string, season?: number, episode?: number) {
  return `video:${titleKey}${season != null ? `:s${season}:e${episode}` : ''}`;
}

/** Title key the ref came from, matching how catalog builds keys. */
export function refTitleKey(ref: ContentRef): string | null {
  if (ref.url) return `url:${ref.url}`;
  if (ref.tmdbId) return `tmdb:${ref.kind}:${ref.tmdbId}`;
  if (ref.iaId) return `ia:${ref.iaId}`;
  if (ref.jellyfinId) return `jf:${ref.jellyfinId}`;
  if (ref.plexId) return `plex:${ref.plexId}`;
  if (ref.libraryId) return ref.libraryId.startsWith('File:') ? `commons:${ref.libraryId}` : `nasa:${ref.libraryId}`;
  return null;
}

export const offlineProvider: ProviderAdapter = {
  id: 'offline',
  name: 'Downloaded',
  description: 'Copies you saved on this device.',
  legal: 'Only media you downloaded from a source you may use.',
  capabilities: { movies: true, tv: true, search: false, subtitles: false, adaptive: false },
  timeoutMs: 2000,
  isConfigured: () => Object.keys(downloads.get()).length > 0,
  async resolve(ref: ContentRef): Promise<StreamCandidate[]> {
    const key = refTitleKey(ref);
    if (!key) return [];
    const id = videoDownloadId(key, ref.season, ref.episode);
    const e = downloads.get()[id];
    if (!e || e.state !== 'done') return [];
    const url = await downloadedUrl(id);
    if (!url) return [];
    return [
      {
        id: `offline:${id}`,
        providerId: 'offline',
        providerName: 'Downloaded',
        url,
        protocol: 'progressive',
        label: 'On this device',
        mimeType: e.mime,
        sizeBytes: e.total,
        subtitles: [],
        notes: ['Plays without a connection'],
      },
    ];
  },
};
