import { useState } from 'preact/hooks';
import { settings, type Settings as S } from '../../core/store/state';
import { ALL_PROVIDERS } from '../../core/sources/engine';
import { jellyfinLogin } from '../../core/providers/jellyfin';
import { sourceStats, reliability } from '../../core/sources/stats';
import { getJson } from '../../core/net/http';
import { usePersisted, useNet } from '../hooks';

const fmtBps = (b: number) => (!b ? 'not measured yet' : b >= 1e6 ? `${(b / 1e6).toFixed(2)} Mb/s` : `${Math.round(b / 1e3)} kb/s`);

function set<K extends keyof S>(k: K, v: S[K]) {
  settings.update((s) => ({ ...s, [k]: v }));
}

function TmdbSection() {
  const s = usePersisted(settings);
  const [key, setKey] = useState(s.tmdbKey);
  const [msg, setMsg] = useState('');
  const save = async () => {
    const k = key.trim();
    if (!k) {
      set('tmdbKey', '');
      setMsg('Removed.');
      return;
    }
    setMsg('Checking…');
    try {
      const bearer = k.length > 40;
      await getJson(`https://api.themoviedb.org/3/configuration${bearer ? '' : `?api_key=${encodeURIComponent(k)}`}`, {
        headers: bearer ? { Authorization: `Bearer ${k}` } : undefined,
        timeoutMs: 10_000,
      });
      set('tmdbKey', k);
      setMsg('Key works. Full catalogue enabled.');
    } catch (e) {
      setMsg(`TMDB rejected this key (${e instanceof Error ? e.message : e}).`);
    }
  };
  return (
    <section class="card-section">
      <h2>Metadata (TMDB)</h2>
      <p class="muted small">
        Search, posters, seasons and episodes for every film and series come from The Movie Database. Get a free API key at themoviedb.org → Settings → API.
        It's stored only on this device.
      </p>
      <div class="field-row">
        <input type="password" value={key} placeholder="API key (v3) or read access token (v4)" onInput={(e) => setKey((e.target as HTMLInputElement).value)} autoComplete="off" />
        <button class="btn primary" onClick={save}>Save</button>
      </div>
      {msg && <p class="small">{msg}</p>}
      <label class="field">
        <span>Metadata language</span>
        <input value={s.metadataLanguage} onChange={(e) => set('metadataLanguage', (e.target as HTMLInputElement).value)} placeholder="en-US" />
      </label>
    </section>
  );
}

function JellyfinSection() {
  const s = usePersisted(settings);
  const [url, setUrl] = useState(s.jellyfin.baseUrl);
  const [user, setUser] = useState(s.jellyfin.username);
  const [pw, setPw] = useState('');
  const [msg, setMsg] = useState('');
  const connected = !!s.jellyfin.token;
  const login = async () => {
    setMsg('Connecting…');
    try {
      const r = await jellyfinLogin(url, user, pw);
      settings.update((x) => ({ ...x, jellyfin: { baseUrl: url.replace(/\/+$/, ''), username: user, token: r.token, userId: r.userId } }));
      setPw('');
      setMsg(`Connected to ${r.serverName}.`);
    } catch (e) {
      setMsg(e instanceof Error ? e.message : String(e));
    }
  };
  return (
    <section class="card-section">
      <h2>Jellyfin server</h2>
      <p class="muted small">Play your own library with server-side transcoding to adaptive HLS. Your password is sent only to your server; only the session token is stored.</p>
      {connected ? (
        <div class="field-row">
          <span>Connected to <b>{s.jellyfin.baseUrl}</b> as {s.jellyfin.username}</span>
          <button class="btn" onClick={() => settings.update((x) => ({ ...x, jellyfin: { ...x.jellyfin, token: '', userId: '' } }))}>Disconnect</button>
        </div>
      ) : (
        <>
          <label class="field"><span>Server URL</span><input value={url} placeholder="https://jellyfin.example.com" onInput={(e) => setUrl((e.target as HTMLInputElement).value)} inputMode="url" /></label>
          <label class="field"><span>Username</span><input value={user} onInput={(e) => setUser((e.target as HTMLInputElement).value)} autoComplete="username" /></label>
          <label class="field"><span>Password</span><input type="password" value={pw} onInput={(e) => setPw((e.target as HTMLInputElement).value)} autoComplete="current-password" /></label>
          <button class="btn primary" onClick={login} disabled={!url || !user}>Connect</button>
        </>
      )}
      {msg && <p class="small">{msg}</p>}
    </section>
  );
}

function ProvidersSection() {
  const s = usePersisted(settings);
  const stats = usePersisted(sourceStats);
  return (
    <section class="card-section">
      <h2>Playback providers</h2>
      <p class="muted small">
        Only sources you can legally use are built in. Each is queried in parallel; one being down never blocks the others. Reliability is learned from your own
        playback.
      </p>
      <ul class="prov-settings">
        {ALL_PROVIDERS.map((p) => {
          const on = s.providers[p.id]?.enabled !== false;
          const st = stats[`p:${p.id}`];
          return (
            <li key={p.id}>
              <label class="toggle">
                <input type="checkbox" checked={on} onChange={(e) => set('providers', { ...s.providers, [p.id]: { enabled: (e.target as HTMLInputElement).checked } })} />
                <span>
                  <b>{p.name}</b> {!p.isConfigured() && <em class="muted small">(not configured)</em>}
                  <div class="muted small">{p.description}</div>
                  <div class="muted small">{p.legal}</div>
                  {st && (
                    <div class="small">
                      {st.successes}/{st.attempts} starts · {st.stalls} stalls in {Math.round(st.watchSeconds / 60)} min · reliability {Math.round(reliability(st) * 100)}%
                    </div>
                  )}
                </span>
              </label>
            </li>
          );
        })}
      </ul>
      <button class="link" onClick={() => sourceStats.set({})}>Reset learned reliability</button>
    </section>
  );
}

function PlaybackSection() {
  const s = usePersisted(settings);
  const net = useNet();
  return (
    <section class="card-section">
      <h2>Playback</h2>
      <label class="toggle"><input type="checkbox" checked={s.dataSaver} onChange={(e) => set('dataSaver', (e.target as HTMLInputElement).checked)} /><span><b>Data saver</b><div class="muted small">Caps video at 480p, keeps a shorter buffer and asks before verifying sources.</div></span></label>
      <label class="field">
        <span>Maximum quality</span>
        <select value={String(s.maxHeight)} onChange={(e) => { const v = (e.target as HTMLSelectElement).value; set('maxHeight', v === 'auto' ? 'auto' : (+v as S['maxHeight'])); }}>
          <option value="auto">Automatic</option>
          {[240, 360, 480, 720, 1080].map((h) => <option key={h} value={h}>{h}p</option>)}
        </select>
      </label>
      <label class="toggle"><input type="checkbox" checked={s.autoSwitchSources} onChange={(e) => set('autoSwitchSources', (e.target as HTMLInputElement).checked)} /><span><b>Switch sources automatically</b><div class="muted small">When a source fails or keeps stalling, continue from the same position on the next best one.</div></span></label>
      <label class="toggle"><input type="checkbox" checked={s.autoplayNext} onChange={(e) => set('autoplayNext', (e.target as HTMLInputElement).checked)} /><span><b>Autoplay next episode</b></span></label>
      <label class="toggle"><input type="checkbox" checked={s.showDiagnostics} onChange={(e) => set('showDiagnostics', (e.target as HTMLInputElement).checked)} /><span><b>Show diagnostics in player</b></span></label>
      <label class="field">
        <span>Preferred subtitle language</span>
        <input value={s.subtitleLanguage} onChange={(e) => set('subtitleLanguage', (e.target as HTMLInputElement).value.slice(0, 2).toLowerCase())} placeholder="en" />
      </label>
      <p class="muted small">
        Connection right now: {net.quality} · {fmtBps(net.bandwidthBps)}
        {net.rttMs ? ` · ${Math.round(net.rttMs)} ms latency` : ''} · stability {Math.round(net.stability * 100)}%. Measured from real downloads; it can't make your
        connection faster, only help the player ask for the right amount.
      </p>
    </section>
  );
}

export function Settings() {
  return (
    <div class="page settings">
      <h1>Settings</h1>
      <TmdbSection />
      <JellyfinSection />
      <ProvidersSection />
      <PlaybackSection />
      <section class="card-section">
        <h2>About</h2>
        <p class="muted small">
          OpenStream doesn't host any video. It plays public-domain and openly licensed works from the Internet Archive, your own Jellyfin server, and links you
          provide. Unlicensed embed/scraper sites are deliberately not supported.
        </p>
      </section>
    </div>
  );
}
