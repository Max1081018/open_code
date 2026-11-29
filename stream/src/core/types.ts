/** Shared domain types. Metadata (what a title IS) is kept strictly apart from
 *  playback sources (where, if anywhere, it can legally be played). */

export type MediaKind = 'movie' | 'tv';
export type MetaSource = 'tmdb' | 'ia' | 'jellyfin';

export interface Title {
  /** Stable key, e.g. tmdb:movie:603, ia:night_of_the_living_dead_dvd, jf:<id> */
  key: string;
  kind: MediaKind;
  title: string;
  originalTitle?: string;
  year?: number;
  overview?: string;
  poster?: string | null;
  backdrop?: string | null;
  rating?: number;
  popularity?: number;
  genreIds?: number[];
  lang?: string;
  tmdbId?: number;
  imdbId?: string;
  iaId?: string;
  jellyfinId?: string;
  source: MetaSource;
  /** Extra names used for fuzzy matching across providers. */
  altTitles?: string[];
  /** Set when a search hit came in through a person (actor/director) match. */
  matchedVia?: string;
}

export interface Person {
  name: string;
  role?: string;
  profile?: string | null;
}

export interface SeasonSummary {
  season: number;
  name: string;
  episodeCount: number;
  airDate?: string;
  poster?: string | null;
}

export interface Episode {
  season: number;
  episode: number;
  title: string;
  overview?: string;
  airDate?: string;
  still?: string | null;
  runtime?: number;
  /** Provider-specific id when the metadata itself came from a source (IA file name, Jellyfin id). */
  sourceRef?: string;
}

export interface TitleDetails extends Title {
  runtime?: number;
  genres?: string[];
  tagline?: string;
  seasons?: SeasonSummary[];
  cast?: Person[];
  crew?: Person[];
  related?: Title[];
  trailerYouTubeKey?: string;
}

/** What the source engine needs to find a stream for. */
export interface ContentRef {
  kind: MediaKind;
  title: string;
  year?: number;
  tmdbId?: number;
  imdbId?: string;
  iaId?: string;
  jellyfinId?: string;
  altTitles?: string[];
  season?: number;
  episode?: number;
  episodeTitle?: string;
  /** Provider-specific reference carried from metadata (e.g. IA file name). */
  sourceRef?: string;
  /** Direct URL (paste-to-play). */
  url?: string;
}

export type Protocol = 'hls' | 'dash' | 'progressive';

export interface SubtitleTrack {
  id: string;
  label: string;
  lang?: string;
  url: string;
  format: 'vtt' | 'srt';
  headers?: Record<string, string>;
}

export interface SkipSegment {
  type: 'intro' | 'outro' | 'recap' | 'preview';
  start: number;
  end: number;
}

export interface StreamCandidate {
  id: string;
  providerId: string;
  providerName: string;
  url: string;
  protocol: Protocol;
  label: string;
  mimeType?: string;
  /** Video height in pixels when known (progressive files, or best HLS variant). */
  height?: number;
  /** Average bitrate in bits/s when known. */
  bitrate?: number;
  sizeBytes?: number;
  durationSec?: number;
  /** Headers to send with every request (manifests, segments, subtitles). */
  headers?: Record<string, string>;
  subtitles: SubtitleTrack[];
  /** Lower/higher quality renditions of the same progressive file. */
  variants?: StreamCandidate[];
  skipSegments?: SkipSegment[];
  /**
   * For server-transcoded single-rendition streams (Jellyfin): build the same
   * stream re-encoded for a different target bitrate, so the player can step the
   * transcode up or down to what the link sustains.
   */
  retarget?: (bitrateBps: number) => StreamCandidate;
  /** Target bitrate this transcode was requested at. */
  targetBitrate?: number;
  /** Free-form diagnostics shown in the source panel. */
  notes?: string[];
}

export class ProviderError extends Error {
  constructor(
    readonly code: 'not-found' | 'unavailable' | 'timeout' | 'unsupported' | 'auth' | 'network' | 'not-configured',
    message: string,
  ) {
    super(message);
    this.name = 'ProviderError';
  }
}
