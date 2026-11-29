/** Per-host login headers for authorised links: stored on this device only, never synced,
 *  and only ever sent to the host they belong to. */
import { Persisted } from '../store/kv';

export const hostAuth = new Persisted<Record<string, string>>('os.local.hostAuth', {});

export function authFor(url: string): Record<string, string> | undefined {
  try {
    const v = hostAuth.get()[new URL(url).host];
    return v ? { Authorization: v } : undefined;
  } catch {
    return undefined;
  }
}
