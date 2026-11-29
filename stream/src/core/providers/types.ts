import type { ContentRef, StreamCandidate, Title } from '../types';

export interface ResolveContext {
  signal: AbortSignal;
  /** Network estimate so providers that transcode can ask for a sensible bitrate. */
  bandwidthBps: number;
  maxHeight?: number;
  /** Active quality profile, for providers that transcode on request. */
  profile?: import('../playback/profiles').ProfileParams;
}

export interface ProviderCapabilities {
  movies: boolean;
  tv: boolean;
  search: boolean;
  subtitles: boolean;
  adaptive: boolean;
}

/**
 * The contract every playback source implements. An adapter must only return
 * candidates it actually found; the source engine then verifies each one by
 * downloading real bytes before it is ever shown as playable.
 */
export interface ProviderAdapter {
  readonly id: string;
  readonly name: string;
  readonly description: string;
  /** Why this source is legitimate to use. Shown in Settings. */
  readonly legal: string;
  readonly capabilities: ProviderCapabilities;
  /** Per-provider resolve timeout, ms. */
  readonly timeoutMs: number;
  isConfigured(): boolean;
  resolve(ref: ContentRef, ctx: ResolveContext): Promise<StreamCandidate[]>;
  /** Optional: titles this provider can play, for unified search. */
  search?(query: string, signal: AbortSignal): Promise<Title[]>;
}
