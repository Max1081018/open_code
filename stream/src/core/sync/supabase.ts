/**
 * Supabase backend: Google sign-in (Supabase Auth, OAuth + PKCE) and the
 * user_data table (see supabase/migrations). Only the project URL and the public
 * anon key are used in the browser — both are designed to be public; all access
 * control is row-level security on the server. supabase-js is loaded lazily, and
 * only when a project is configured, so it never weighs on startup.
 *
 * Configuration (either):
 *   - build time: VITE_SUPABASE_URL, VITE_SUPABASE_ANON_KEY (see .env.example)
 *   - run time:   Profile → Account backend (stored on this device only)
 */
import type { Remote, RemoteRow } from './engine';
import { readJson, writeJson } from '../store/kv';

export interface BackendConfig {
  url: string;
  anonKey: string;
}

export interface AccountUser {
  id: string;
  email?: string;
  name?: string;
  avatar?: string;
  provider?: string;
}

const RUNTIME_KEY = 'os.backend';

export function backendConfig(): BackendConfig | null {
  const env = (import.meta as any).env || {};
  if (env.VITE_SUPABASE_URL && env.VITE_SUPABASE_ANON_KEY) return { url: env.VITE_SUPABASE_URL, anonKey: env.VITE_SUPABASE_ANON_KEY };
  const rt = readJson<BackendConfig | null>(RUNTIME_KEY, null);
  return rt?.url && rt.anonKey ? rt : null;
}

export function backendFromBuild(): boolean {
  const env = (import.meta as any).env || {};
  return !!(env.VITE_SUPABASE_URL && env.VITE_SUPABASE_ANON_KEY);
}

export function setRuntimeBackend(c: BackendConfig | null) {
  writeJson(RUNTIME_KEY, c);
  client = null;
}

let client: Promise<any> | null = null;

export function supabase(): Promise<any> {
  const cfg = backendConfig();
  if (!cfg) return Promise.reject(new Error('Account backend not configured'));
  if (!client) {
    client = import('@supabase/supabase-js').then(({ createClient }) =>
      createClient(cfg.url, cfg.anonKey, {
        auth: { flowType: 'pkce', persistSession: true, autoRefreshToken: true, detectSessionInUrl: true, storageKey: 'os.auth' },
      }),
    );
  }
  return client;
}

export function toUser(u: any): AccountUser | null {
  if (!u) return null;
  const m = u.user_metadata || {};
  return { id: u.id, email: u.email, name: m.full_name || m.name, avatar: m.avatar_url || m.picture, provider: u.app_metadata?.provider };
}

/** Where Google should send the user back: this exact app URL, without the hash. */
export function redirectUrl(): string {
  return `${location.origin}${location.pathname}`;
}

export async function signInWithGoogle() {
  const sb = await supabase();
  const { isNative, nativeOAuth, OAUTH_REDIRECT } = await import('../native');
  if (isNative()) {
    // APK: system browser + deep link back (see native.ts and AndroidManifest).
    const { data, error } = await sb.auth.signInWithOAuth({ provider: 'google', options: { redirectTo: OAUTH_REDIRECT, skipBrowserRedirect: true } });
    if (error) throw error;
    await nativeOAuth(data.url);
    return;
  }
  const { error } = await sb.auth.signInWithOAuth({ provider: 'google', options: { redirectTo: redirectUrl() } });
  if (error) throw error;
}

export async function signOut() {
  const sb = await supabase();
  await sb.auth.signOut();
}

export function supabaseRemote(sb: any): Remote {
  return {
    async push(rows: RemoteRow[]) {
      const { data, error } = await sb.rpc('sync_push', { rows });
      if (error) throw new Error(error.message);
      return data as number;
    },
    async pull(since: string | null, limit: number) {
      let q = sb.from('user_data').select('collection,key,value,deleted,updated_ms,synced_at').order('synced_at', { ascending: true }).limit(limit);
      if (since) q = q.gt('synced_at', since);
      const { data, error } = await q;
      if (error) throw new Error(error.message);
      return data as RemoteRow[];
    },
  };
}
