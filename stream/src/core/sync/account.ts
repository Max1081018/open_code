/**
 * Account session + sync wiring for the app. Restores a previous session on start
 * (or completes a Google redirect), attaches the sync engine, and re-syncs on
 * reconnect, on returning to the app, and periodically while open.
 */
import { SyncEngine } from './engine';
import { backendConfig, supabase, supabaseRemote, toUser, type AccountUser } from './supabase';
import { outbox, syncedCollections } from '../store/state';

export const syncEngine = new SyncEngine(syncedCollections, outbox);

type L = (u: AccountUser | null) => void;
let current: AccountUser | null = null;
let initError = '';
const listeners = new Set<L>();

export function currentUser() {
  return current;
}
export function accountError() {
  return initError;
}
export function onUser(l: L) {
  listeners.add(l);
  return () => listeners.delete(l);
}
function setUser(u: AccountUser | null) {
  current = u;
  listeners.forEach((l) => l(u));
}

let started = false;
export async function startAccount() {
  if (started || !backendConfig()) return;
  started = true;
  try {
    const sb = await supabase();
    const remote = supabaseRemote(sb);
    sb.auth.onAuthStateChange((_event: string, session: any) => {
      const u = toUser(session?.user);
      const changed = u?.id !== current?.id;
      setUser(u);
      if (u && changed) void syncEngine.attach(u.id, remote);
      if (!u) syncEngine.detach();
    });
    const { data } = await sb.auth.getSession();
    const u = toUser(data.session?.user);
    if (u && u.id !== current?.id) {
      setUser(u);
      void syncEngine.attach(u.id, remote);
    }
  } catch (e) {
    initError = e instanceof Error ? e.message : String(e);
    started = false;
  }
  if (typeof window !== 'undefined') {
    window.addEventListener('online', () => void syncEngine.syncNow());
    document.addEventListener('visibilitychange', () => document.visibilityState === 'visible' && void syncEngine.syncNow());
    // Flush pending changes when the app is being hidden/closed.
    document.addEventListener('visibilitychange', () => document.visibilityState === 'hidden' && void syncEngine.syncNow());
    setInterval(() => document.visibilityState === 'visible' && void syncEngine.syncNow(), 60_000);
  }
}
