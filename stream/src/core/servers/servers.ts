/**
 * Personal media server connections (Jellyfin, Emby, Plex). Several can be
 * connected at once; each becomes its own playback provider. Connections sync
 * with the account (they include the session token, stored in the user's own
 * RLS-protected row) so a server is set up once, not once per device.
 */
import { servers, settings } from '../store/state';

export type ServerKind = 'jellyfin' | 'emby' | 'plex';

export interface MediaServer {
  id: string;
  kind: ServerKind;
  name: string;
  baseUrl: string;
  token: string;
  userId?: string;
  username?: string;
  /** Server-side permission to download (Jellyfin/Emby user policy). */
  canDownload?: boolean;
  addedAt: number;
}

export const SERVER_LABEL: Record<ServerKind, string> = { jellyfin: 'Jellyfin', emby: 'Emby', plex: 'Plex' };

export function allServers(): MediaServer[] {
  return Object.values(servers.get()).sort((a, b) => a.addedAt - b.addedAt);
}

export function serverById(id: string): MediaServer | undefined {
  return servers.value(id);
}

export function mbServers(): MediaServer[] {
  return allServers().filter((s) => s.kind === 'jellyfin' || s.kind === 'emby');
}

export function plexServers(): MediaServer[] {
  return allServers().filter((s) => s.kind === 'plex');
}

export function addServer(s: Omit<MediaServer, 'id' | 'addedAt'> & { id?: string }): MediaServer {
  const existing = allServers().find((x) => x.kind === s.kind && x.baseUrl === s.baseUrl && x.userId === s.userId);
  const full: MediaServer = { ...s, id: s.id || existing?.id || `${s.kind[0]}${Date.now().toString(36)}`, addedAt: existing?.addedAt || Date.now() };
  servers.set(full.id, full);
  return full;
}

export function removeServer(id: string) {
  servers.delete(id);
}

/** "serverId/itemId" references; a bare itemId (pre-multi-server data) means the first server of that family. */
export function splitRef(ref: string, family: 'mb' | 'plex'): { server?: MediaServer; itemId: string } {
  const i = ref.indexOf('/');
  if (i > 0) return { server: serverById(ref.slice(0, i)), itemId: ref.slice(i + 1) };
  return { server: (family === 'mb' ? mbServers() : plexServers())[0], itemId: ref };
}

export const joinRef = (s: MediaServer, itemId: string) => `${s.id}/${itemId}`;

// One-time migration of the single-Jellyfin setting into the servers collection.
{
  const j = settings.get().jellyfin;
  if (j?.token && j.baseUrl && !allServers().some((s) => s.kind === 'jellyfin' && s.baseUrl === j.baseUrl)) {
    addServer({ id: 'jellyfin-1', kind: 'jellyfin', name: 'Jellyfin', baseUrl: j.baseUrl.replace(/\/+$/, ''), token: j.token, userId: j.userId, username: j.username });
  }
}
