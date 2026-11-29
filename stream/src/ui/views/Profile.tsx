import { useEffect, useState } from 'preact/hooks';
import { backendConfig, backendFromBuild, setRuntimeBackend, signInWithGoogle, signOut, redirectUrl } from '../../core/sync/supabase';
import { startAccount, syncEngine, accountError } from '../../core/sync/account';
import type { SyncStatus } from '../../core/sync/engine';
import { useUser, Avatar } from '../components/Avatar';
import { TmdbSection, PlaybackSection } from './Settings';
import { Icon } from '../components/Icon';

function useSync(): SyncStatus {
  const [s, setS] = useState(syncEngine.snapshot);
  useEffect(() => syncEngine.subscribe(setS), []);
  return s;
}

const ago = (t?: number) => {
  if (!t) return 'never';
  const s = Math.round((Date.now() - t) / 1000);
  return s < 60 ? 'just now' : s < 3600 ? `${Math.round(s / 60)} min ago` : new Date(t).toLocaleString();
};

function BackendSetup() {
  const [url, setUrl] = useState('');
  const [key, setKey] = useState('');
  return (
    <details class="setup">
      <summary>Set up accounts (Supabase)</summary>
      <p class="muted small">
        Accounts and sync use your own free Supabase project (Auth + Postgres). This is a one-time setup by whoever hosts this app; normally it's baked into the build
        with <code>VITE_SUPABASE_URL</code> and <code>VITE_SUPABASE_ANON_KEY</code>. You can also enter it here for this device. Only the public <i>anon</i> key belongs here —
        never the service-role key.
      </p>
      <ol class="muted small">
        <li>Create a project at supabase.com, then run <code>supabase/migrations/0001_user_data.sql</code> in its SQL editor.</li>
        <li>Authentication → Providers → Google: enable it with an OAuth client ID/secret from Google Cloud Console.</li>
        <li>Authentication → URL configuration: add <code>{redirectUrl()}</code> (and <code>app.openstream://auth-callback</code> for the Android app) as redirect URLs.</li>
      </ol>
      <label class="field"><span>Project URL</span><input value={url} placeholder="https://xxxx.supabase.co" onInput={(e) => setUrl((e.target as HTMLInputElement).value)} inputMode="url" /></label>
      <label class="field"><span>Anon (public) key</span><input value={key} onInput={(e) => setKey((e.target as HTMLInputElement).value)} autoComplete="off" /></label>
      <button
        class="btn primary"
        disabled={!/^https:\/\/.+/.test(url) || key.length < 20}
        onClick={() => {
          setRuntimeBackend({ url: url.trim().replace(/\/+$/, ''), anonKey: key.trim() });
          location.reload();
        }}
      >
        Save &amp; reload
      </button>
    </details>
  );
}

function Account() {
  const u = useUser();
  const sync = useSync();
  const [err, setErr] = useState('');
  const configured = !!backendConfig();
  useEffect(() => void startAccount(), []);
  if (!configured)
    return (
      <section class="card-section account">
        <div class="account-row">
          <span class="account-avatar"><Icon name="user" size={28} /></span>
          <div>
            <b>Not signed in</b>
            <div class="muted small">Everything is saved on this device. Accounts aren't configured for this installation yet.</div>
          </div>
        </div>
        <BackendSetup />
      </section>
    );
  return (
    <section class="card-section account">
      {u ? (
        <>
          <div class="account-row">
            <span class="account-avatar"><Avatar size={56} /></span>
            <div>
              <b>{u.name || u.email}</b>
              <div class="muted small">{u.email} · {u.provider === 'google' ? 'Google account' : u.provider}</div>
            </div>
          </div>
          <div class={`sync-status s-${sync.state}`}>
            <Icon name="cloud" size={18} />
            <span>
              {sync.state === 'syncing' ? 'Syncing…' : sync.state === 'offline' ? 'Offline — changes are saved and will sync when you reconnect' : sync.state === 'error' ? `Sync problem: ${sync.error}. Retrying automatically.` : 'Synced'}
              {sync.pending > 0 && sync.state !== 'syncing' ? ` · ${sync.pending} change${sync.pending === 1 ? '' : 's'} waiting` : ''}
              <span class="muted small"> · last sync {ago(sync.lastSyncAt)}</span>
            </span>
          </div>
          <div class="hero-actions">
            <button class="btn" onClick={() => syncEngine.syncNow()}>Sync now</button>
            <button class="btn" onClick={() => signOut().catch((e) => setErr(String(e?.message || e)))}>Sign out</button>
          </div>
          <p class="muted small">Your watchlist, progress, favourites, playlists, history and settings (including connected servers) sync to your account and stay on this device too.</p>
        </>
      ) : (
        <>
          <div class="account-row">
            <span class="account-avatar"><Icon name="user" size={28} /></span>
            <div>
              <b>Sign in to keep everything everywhere</b>
              <div class="muted small">Watchlist, progress, favourites, playlists and settings follow you to every device. What's already on this device is merged in.</div>
            </div>
          </div>
          <button class="btn google" onClick={() => signInWithGoogle().catch((e) => setErr(String(e?.message || e)))}>
            <svg width="18" height="18" viewBox="0 0 48 48" aria-hidden="true"><path fill="#EA4335" d="M24 9.5c3.5 0 6.6 1.2 9.1 3.6l6.8-6.8C35.8 2.4 30.3 0 24 0 14.6 0 6.6 5.4 2.6 13.2l7.9 6.1C12.4 13.6 17.7 9.5 24 9.5z" /><path fill="#4285F4" d="M46.1 24.6c0-1.6-.1-3.1-.4-4.6H24v9h12.4c-.5 2.9-2.2 5.3-4.6 6.9l7.4 5.7c4.3-4 6.9-9.9 6.9-17z" /><path fill="#FBBC05" d="M10.5 28.7A14.5 14.5 0 0 1 9.5 24c0-1.6.3-3.2.8-4.7l-7.9-6.1A24 24 0 0 0 0 24c0 3.9.9 7.5 2.6 10.8z" /><path fill="#34A853" d="M24 48c6.5 0 11.9-2.1 15.9-5.8l-7.4-5.7c-2.1 1.4-4.8 2.3-8.5 2.3-6.3 0-11.6-4.1-13.5-9.8l-7.9 6.1C6.6 42.6 14.6 48 24 48z" /></svg>
            Continue with Google
          </button>
        </>
      )}
      {(err || accountError()) && <p class="warn small">{err || accountError()}</p>}
      {!backendFromBuild() && (
        <button class="link small" onClick={() => { setRuntimeBackend(null); location.reload(); }}>Remove account backend from this device</button>
      )}
    </section>
  );
}

export function Profile() {
  return (
    <div class="page settings">
      <h1>Profile</h1>
      <Account />
      <PlaybackSection />
      <a class="card-section nav-card" href="#/sources">
        <span><b>Sources</b><span class="muted small">Free libraries, your Jellyfin / Emby / Plex servers, provider health</span></span>
        <Icon name="chevron" />
      </a>
      <a class="card-section nav-card" href="#/library/downloads">
        <span><b>Downloads</b><span class="muted small">Saved films and music, storage</span></span>
        <Icon name="chevron" />
      </a>
      <TmdbSection />
      <section class="card-section">
        <h2>About</h2>
        <p class="muted small">
          OpenStream doesn't host any media. It plays public-domain and openly licensed works from the Internet Archive, public radio streams, your own Jellyfin
          server, and links you provide. Unlicensed embed/scraper sites are deliberately not supported.
        </p>
      </section>
    </div>
  );
}
