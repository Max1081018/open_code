import { useState } from 'preact/hooks';
import { settings, type Settings as S } from '../../core/store/state';
import { getJson } from '../../core/net/http';
import { usePersisted, useNet } from '../hooks';
import { PROFILE_LABELS } from '../../core/playback/profiles';
import { usage } from '../../core/usage';

const fmtBps = (b: number) => (!b ? 'not measured yet' : b >= 1e6 ? `${(b / 1e6).toFixed(2)} Mb/s` : `${Math.round(b / 1e3)} kb/s`);

function set<K extends keyof S>(k: K, v: S[K]) {
  settings.update((s) => ({ ...s, [k]: v }));
}

export function TmdbSection() {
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

export function PlaybackSection() {
  const s = usePersisted(settings);
  const net = useNet();
  const used = usePersisted(usage);
  const month = used[new Date().toISOString().slice(0, 7)] || 0;
  return (
    <section class="card-section">
      <h2>Playback</h2>
      <label class="field">
        <span>Quality &amp; data profile</span>
        <select value={s.qualityProfile} onChange={(e) => set('qualityProfile', (e.target as HTMLSelectElement).value as S['qualityProfile'])}>
          {(Object.keys(PROFILE_LABELS) as (keyof typeof PROFILE_LABELS)[]).map((k) => <option key={k} value={k}>{PROFILE_LABELS[k].label}</option>)}
        </select>
        <span>{PROFILE_LABELS[s.qualityProfile].hint}</span>
      </label>
      <label class="toggle"><input type="checkbox" checked={s.autoSwitchSources} onChange={(e) => set('autoSwitchSources', (e.target as HTMLInputElement).checked)} /><span><b>Switch sources automatically</b><div class="muted small">When a source fails or keeps stalling, continue from the same position on the next best one.</div></span></label>
      <label class="toggle"><input type="checkbox" checked={s.autoplayNext} onChange={(e) => set('autoplayNext', (e.target as HTMLInputElement).checked)} /><span><b>Autoplay next episode</b></span></label>
      <label class="toggle"><input type="checkbox" checked={s.showDiagnostics} onChange={(e) => set('showDiagnostics', (e.target as HTMLInputElement).checked)} /><span><b>Show diagnostics in player</b></span></label>
      <label class="field">
        <span>Preferred subtitle language</span>
        <input value={s.subtitleLanguage} onChange={(e) => set('subtitleLanguage', (e.target as HTMLInputElement).value.slice(0, 2).toLowerCase())} placeholder="en" />
      </label>
      <p class="small"><b>Data used this month (video and music on this device):</b> {month > 1e9 ? `${(month / 1e9).toFixed(2)} GB` : `${Math.round(month / 1e6)} MB`}</p>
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
