/**
 * Paste-to-play: any HLS (.m3u8), DASH (.mpd) or progressive (MP4/WebM/Ogg) URL the
 * user is entitled to watch. The protocol is guessed from the URL here and then
 * confirmed by the prober, which sniffs the real bytes.
 */
import type { ContentRef, Protocol, StreamCandidate } from '../types';
import { ProviderError } from '../types';
import type { ProviderAdapter } from './types';
import { authFor } from '../links/hostAuth';

export function guessProtocol(url: string, contentType?: string | null): Protocol {
  const ct = (contentType || '').toLowerCase();
  if (ct.includes('mpegurl')) return 'hls';
  if (ct.includes('dash+xml')) return 'dash';
  const path = url.split(/[?#]/)[0].toLowerCase();
  if (path.endsWith('.m3u8') || path.endsWith('.m3u')) return 'hls';
  if (path.endsWith('.mpd')) return 'dash';
  return 'progressive';
}

export function isLikelyMediaUrl(s: string): boolean {
  try {
    const u = new URL(s.trim());
    return u.protocol === 'https:' || u.protocol === 'http:' || u.protocol === 'blob:';
  } catch {
    return false;
  }
}

export const directProvider: ProviderAdapter = {
  id: 'direct',
  name: 'Direct link',
  description: 'Play an HLS, DASH, MP4, WebM or Ogg URL you paste.',
  legal: 'Plays only the URL you provide. You are responsible for having the right to watch it.',
  capabilities: { movies: true, tv: true, search: false, subtitles: false, adaptive: true },
  timeoutMs: 1000,
  isConfigured: () => true,
  async resolve(ref: ContentRef): Promise<StreamCandidate[]> {
    if (!ref.url) return [];
    if (!isLikelyMediaUrl(ref.url)) throw new ProviderError('unsupported', 'Not a valid http(s) URL');
    const protocol = guessProtocol(ref.url);
    return [
      {
        id: `direct:${ref.url}`,
        providerId: 'direct',
        providerName: 'Direct link',
        url: ref.url.trim(),
        protocol,
        label: protocol === 'progressive' ? 'Direct file' : protocol.toUpperCase(),
        headers: authFor(ref.url),
        subtitles: [],
      },
    ];
  },
};
