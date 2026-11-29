/**
 * "My links": direct media URLs the user attached to a specific title or episode
 * (e.g. a copy on their NAS or a file they bought DRM-free). They appear as
 * playback sources on that title's page next to every other provider.
 *
 * Links can contain private tokens, so they are stored on this device only and
 * are never synced or sent anywhere except to the link's own host.
 */
import type { ContentRef, StreamCandidate } from '../types';
import type { ProviderAdapter } from './types';
import { Persisted } from '../store/kv';
import { guessProtocol } from './direct';
import { refTitleKey } from './offline';

export interface MyLink {
  url: string;
  label?: string;
  /** Optional Authorization header value for streams that need it (HLS/DASH). */
  auth?: string;
  addedAt: number;
}

export const myLinks = new Persisted<Record<string, MyLink[]>>('os.local.myLinks', {});

export function linkKey(titleKey: string, season?: number, episode?: number) {
  return season != null ? `${titleKey}:s${season}:e${episode}` : titleKey;
}

export function addMyLink(key: string, link: Omit<MyLink, 'addedAt'>) {
  myLinks.update((m) => ({ ...m, [key]: [...(m[key] || []).filter((l) => l.url !== link.url), { ...link, addedAt: Date.now() }] }));
}

export function removeMyLink(key: string, url: string) {
  myLinks.update((m) => ({ ...m, [key]: (m[key] || []).filter((l) => l.url !== url) }));
}

export const myLinksProvider: ProviderAdapter = {
  id: 'my-links',
  name: 'My links',
  description: 'Media URLs you attached to a title (stored on this device only).',
  legal: 'Plays only links you add. You are responsible for having the right to watch them.',
  capabilities: { movies: true, tv: true, search: false, subtitles: false, adaptive: true },
  timeoutMs: 1000,
  isConfigured: () => Object.values(myLinks.get()).some((l) => l.length > 0),
  async resolve(ref: ContentRef): Promise<StreamCandidate[]> {
    const tk = refTitleKey(ref);
    if (!tk) return [];
    const links = myLinks.get()[linkKey(tk, ref.season, ref.episode)] || [];
    return links.map((l, i) => ({
      id: `my-links:${i}:${l.url}`,
      providerId: 'my-links',
      providerName: 'My link',
      url: l.url,
      protocol: guessProtocol(l.url),
      label: l.label || new URL(l.url).host,
      headers: l.auth ? { Authorization: l.auth } : undefined,
      subtitles: [],
    }));
  },
};
