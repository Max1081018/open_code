import { useEffect, useState } from 'preact/hooks';
import { registry, isEnabled, setEnabled, health, checkProvider, type ProviderInfo } from '../../core/providers/registry';
import { addServer, removeServer, allServers, SERVER_LABEL, type ServerKind } from '../../core/servers/servers';
import { mbLogin } from '../../core/providers/jellyfin';
import { plexCreatePin, plexWaitForToken, plexDiscoverServers } from '../../core/providers/plex';
import { sourceStats, reliability } from '../../core/sources/stats';
import { servers, settings } from '../../core/store/state';
import { usePersisted } from '../hooks';
import { Icon } from '../components/Icon';

const ago = (t?: number) => {
  if (!t) return 'never';
  const s = Math.round((Date.now() - t) / 1000);
  return s < 60 ? 'just now' : s < 3600 ? `${Math.round(s / 60)} min ago` : s < 86400 ? `${Math.round(s / 3600)} h ago` : new Date(t).toLocaleDateString();
};

const KIND_LABEL: Record<ProviderInfo['kind'], string> = { device: 'On this device', library: 'Free library', server: 'Your server', link: 'Links' };

function ProviderCard({ info, configured }: { info: ProviderInfo; configured: boolean }) {
  const h = usePersisted(health)[info.id];
  const st = usePersisted(sourceStats)[`p:${info.id}`];
  const on = isEnabled(info.id);
  const [busy, setBusy] = useState(false);
  const state = !on ? 'off' : !configured ? 'idle' : h?.lastCheck ? (h.streak ? 'bad' : 'ok') : 'unknown';
  return (
    <li class={`src-card st-${state}`}>
      <div class="src-card-head">
        <span class="dot" />
        <b>{info.name}</b>
        <span class="chip static">{KIND_LABEL[info.kind]}</span>
        <label class="switch" title={on ? 'Enabled' : 'Disabled'}>
          <input type="checkbox" checked={on} onChange={(e) => setEnabled(info.id, (e.target as HTMLInputElement).checked)} aria-label={`Use ${info.name}`} />
          <span />
        </label>
      </div>
      <div class="muted small">{info.content.join(' · ')} · {info.formats.join(', ')}</div>
      <div class="small src-metrics">
        {info.ping ? (
          <span>
            {h?.lastOk ? `Last OK ${ago(h.lastOk)}` : 'Not checked yet'}
            {h?.latencyMs != null ? ` · ${h.latencyMs} ms` : ''}
            {h?.streak ? ` · failing: ${h.lastError}` : ''}
          </span>
        ) : (
          <span>{configured ? 'Ready' : 'Nothing added yet'}</span>
        )}
        {st && st.attempts > 0 && (
          <span>
            {' '}
            · {Math.round((st.successes / st.attempts) * 100)}% of {st.attempts} starts · {Math.round(st.startupMsTotal / Math.max(1, st.successes))} ms avg startup · reliability {Math.round(reliability(st) * 100)}%
          </span>
        )}
      </div>
      {info.needsAccount && info.why && <div class="muted small">{info.why}</div>}
      {info.ping && on && (
        <button class="link small" disabled={busy} onClick={async () => { setBusy(true); await checkProvider(info); setBusy(false); }}>
          {busy ? 'Checking…' : 'Check now'}
        </button>
      )}
    </li>
  );
}

function ConnectServer() {
  const [kind, setKind] = useState<ServerKind | null>(null);
  const [url, setUrl] = useState('');
  const [user, setUser] = useState('');
  const [pw, setPw] = useState('');
  const [msg, setMsg] = useState('');
  const [plexUrl, setPlexUrl] = useState('');
  const connectMb = async () => {
    setMsg('Connecting…');
    try {
      const k = kind as 'jellyfin' | 'emby';
      const r = await mbLogin(k, url, user, pw);
      addServer({ kind: k, name: r.serverName, baseUrl: url.trim().replace(/\/+$/, ''), token: r.token, userId: r.userId, username: user, canDownload: r.canDownload });
      setPw('');
      setMsg(`Connected to ${r.serverName}. Its library now appears in search, on title pages and in Library → Servers.`);
      setKind(null);
    } catch (e) {
      setMsg(e instanceof Error ? e.message : String(e));
    }
  };
  const connectPlex = async () => {
    setMsg('Opening Plex sign-in…');
    try {
      const pin = await plexCreatePin();
      setPlexUrl(pin.authUrl);
      window.open(pin.authUrl, '_blank', 'noopener');
      setMsg('Approve OpenStream in the Plex tab, then come back here.');
      const token = await plexWaitForToken(pin.id);
      const found = await plexDiscoverServers(token);
      found.forEach((s) => addServer(s));
      setMsg(found.length ? `Connected ${found.length} Plex server${found.length === 1 ? '' : 's'}: ${found.map((s) => s.name).join(', ')}.` : 'Signed in, but this Plex account has no servers.');
      setKind(null);
    } catch (e) {
      setMsg(e instanceof Error ? e.message : String(e));
    }
  };
  return (
    <section class="card-section">
      <h2>Connect a personal server</h2>
      <p class="muted small">Optional. Connect your own Jellyfin, Emby or Plex server to search, stream (transcoded to your connection), download and resume your library here. Everything else works without one.</p>
      <div class="hero-actions">
        {(['jellyfin', 'emby', 'plex'] as ServerKind[]).map((k) => (
          <button key={k} class={`btn ${kind === k ? 'primary' : ''}`} onClick={() => { setKind(k); setMsg(''); }}>{SERVER_LABEL[k]}</button>
        ))}
      </div>
      {(kind === 'jellyfin' || kind === 'emby') && (
        <>
          <label class="field"><span>Server URL</span><input value={url} placeholder={kind === 'emby' ? 'https://emby.example.com' : 'https://jellyfin.example.com'} onInput={(e) => setUrl((e.target as HTMLInputElement).value)} inputMode="url" /></label>
          <label class="field"><span>Username</span><input value={user} onInput={(e) => setUser((e.target as HTMLInputElement).value)} autoComplete="username" /></label>
          <label class="field"><span>Password</span><input type="password" value={pw} onInput={(e) => setPw((e.target as HTMLInputElement).value)} autoComplete="current-password" /></label>
          <div class="hero-actions">
            <button class="btn primary" onClick={connectMb} disabled={!url || !user}>Connect</button>
            {kind === 'jellyfin' && <button class="btn" onClick={() => { setUrl('https://demo.jellyfin.org/stable'); setUser('demo'); setPw(''); }}>Use the public demo</button>}
          </div>
          <p class="muted small">Your password goes only to your server; just the session token is kept.</p>
        </>
      )}
      {kind === 'plex' && (
        <>
          <p class="muted small">Sign in on plex.tv (Plex's own page); OpenStream never sees your password. All servers on your account are added.</p>
          <button class="btn primary" onClick={connectPlex}>Sign in with Plex</button>
          {plexUrl && <p class="small"><a class="link" href={plexUrl} target="_blank" rel="noopener">Open the Plex sign-in page again</a></p>}
        </>
      )}
      {msg && <p class="small">{msg}</p>}
    </section>
  );
}

function ConnectedServers() {
  const list = Object.values(usePersisted(servers));
  if (!list.length) return null;
  return (
    <section class="card-section">
      <h2>Your servers</h2>
      <ul class="meta-list">
        {allServers().map((s) => (
          <li key={s.id}>
            <span class="mini-art"><Icon name="layers" size={18} /></span>
            <span class="track-text">
              <b>{s.name}</b>
              <span class="muted small">{SERVER_LABEL[s.kind]} · {new URL(s.baseUrl).host}{s.username ? ` · ${s.username}` : ''}{s.canDownload === false ? ' · downloads disabled by server' : ''}</span>
            </span>
            <a class="btn small" href={`#/library/servers?server=${s.id}`}>Browse</a>
            <button class="icon-btn" aria-label={`Disconnect ${s.name}`} onClick={() => removeServer(s.id)}><Icon name="trash" size={18} /></button>
          </li>
        ))}
      </ul>
    </section>
  );
}

function Keys() {
  const s = usePersisted(settings);
  const [jam, setJam] = useState(s.jamendoClientId);
  return (
    <section class="card-section">
      <h2>Optional keys</h2>
      <label class="field">
        <span>Jamendo client ID — adds 600,000+ Creative Commons tracks to Music. Free at devportal.jamendo.com; Jamendo requires it to identify apps.</span>
        <div class="field-row">
          <input value={jam} onInput={(e) => setJam((e.target as HTMLInputElement).value)} autoComplete="off" placeholder="client_id" />
          <button class="btn" onClick={() => settings.update((x) => ({ ...x, jamendoClientId: jam.trim() }))}>Save</button>
        </div>
      </label>
      <p class="muted small">The TMDB key (film and series information) is under Profile.</p>
    </section>
  );
}

export function Sources() {
  usePersisted(settings);
  usePersisted(servers);
  const reg = registry();
  useEffect(() => {
    // Opening this page refreshes anything not checked in the last 5 minutes.
    for (const r of reg) {
      const h = health.get()[r.info.id];
      if (r.info.ping && isEnabled(r.info.id) && (!h?.lastCheck || Date.now() - h.lastCheck > 300_000)) void checkProvider(r.info);
    }
  }, []);
  const groups: ProviderInfo['kind'][] = ['library', 'server', 'device', 'link'];
  return (
    <div class="page settings">
      <h1 class="page-title">Sources</h1>
      <p class="muted small">
        OpenStream searches every enabled source at once and plays the one that performs best on your connection. Free public libraries are on by default; nothing
        here needs setting up unless you want to add your own server.
      </p>
      {groups.map((g) => {
        const items = reg.filter((r) => r.info.kind === g);
        if (!items.length) return null;
        return (
          <section key={g} class="card-section">
            <h2>{g === 'library' ? 'Free libraries' : g === 'server' ? 'Your servers' : g === 'device' ? 'This device' : 'Links'}</h2>
            <ul class="src-cards">
              {items.map((r) => <ProviderCard key={r.info.id} info={r.info} configured={r.adapter.isConfigured()} />)}
            </ul>
          </section>
        );
      })}
      <ConnectedServers />
      <ConnectServer />
      <Keys />
      <section class="card-section">
        <h2>Not supported, and why</h2>
        <p class="muted small">
          Unlicensed embed/scraper sites (VidSrc, Videasy and similar) and DRM-protected services can't be integrated legitimately. Free ad-supported services like
          Pluto TV or Tubi don't offer a public playback API to third-party apps. When an authorised API exists for a source, it slots into the same provider system.
        </p>
      </section>
    </div>
  );
}
