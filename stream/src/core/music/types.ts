export interface AudioRendition {
  url: string;
  mime: string;
  /** bits/s, approximate */
  bitrate?: number;
  label: string;
  headers?: Record<string, string>;
}

export interface Track {
  /** Stable id: provider:native-id */
  id: string;
  provider: 'internet-archive' | 'jellyfin' | 'plex' | 'radio' | 'direct' | 'commons' | 'jamendo';
  title: string;
  artist?: string;
  album?: string;
  albumId?: string;
  artwork?: string | null;
  durationSec?: number;
  /** Live stream (radio): no seeking, no position saving. */
  live?: boolean;
  /** Lowest-bitrate first. */
  renditions: AudioRendition[];
  license?: string;
  /** A file the source explicitly allows downloading (e.g. Jamendo audiodownload). */
  download?: string;
}

export interface Album {
  id: string;
  provider: Track['provider'];
  title: string;
  artist?: string;
  year?: number;
  artwork?: string | null;
  /** Filled on open. */
  tracks?: Track[];
  description?: string;
  license?: string;
}

export interface MusicMeta {
  kind: 'artist' | 'album' | 'song';
  id: string;
  name: string;
  artist?: string;
  year?: string;
  artwork?: string | null;
  score?: number;
}
