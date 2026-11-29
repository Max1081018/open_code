import { continueWatching, recentlyWatched, progress, watchlist, favorites } from '../../core/store/state';
import { downloads, removeDownload, pauseDownload, resumeDownload, cancelDownload, exportDownload, clearHistory, storageInfo, downloadsSupported, type DownloadEntry, type StorageInfo } from '../../core/offline/downloads';
import { useEffect, useState } from 'preact/hooks';
import { usePersisted } from '../hooks';
import { Grid, Empty, Poster } from '../components/Cards';
import { Icon } from '../components/Icon';
import { href, watchHref } from '../router';
import { player } from '../components/Tracks';
import { ServerLibrary } from './ServerLibrary';
import type { Title } from '../../core/types';
import type { Track } from '../../core/music/types';

const TABS = [
  { id: 'watchlist', label: 'Watchlist' },
  { id: 'continue', label: 'Continue' },
  { id: 'recent', label: 'History' },
  { id: 'favorites', label: 'Favourites' },
  { id: 'downloads', label: 'Downloads' },
  { id: 'servers', label: 'Servers' },
];

const mb = (b?: number) => (!b ? '' : b > 1e9 ? `${(b / 1e9).toFixed(2)} GB` : `${(b / 1e6).toFixed(b > 1e8 ? 0 : 1)} MB`);
const mbps = (bps: number) => (bps > 1e6 ? `${(bps / 1e6).toFixed(1)} MB/s` : `${Math.round(bps / 1e3)} KB/s`);

function eta(e: DownloadEntry) {
  if (!e.speed || !e.total) return '';
  const s = (e.total - e.bytes) / e.speed;
  return s > 3600 ? `${Math.floor(s / 3600)} h ${Math.round((s % 3600) / 60)} min left` : s > 60 ? `${Math.round(s / 60)} min left` : `${Math.max(1, Math.round(s))} s left`;
}

function DownloadRow({ e }: { e: DownloadEntry }) {
  const pct = e.total ? Math.round((e.bytes / e.total) * 100) : 0;
  const open = async () => {
    if (e.kind === 'audio') (await player()).playQueue([e.ref as Track], 0);
    else {
      const r = e.ref as { key: string; season?: number; episode?: number };
      location.hash = r.key.startsWith('url:') ? href('play', { url: r.key.slice(4) }) : watchHref(r.key, r.season, r.episode);
    }
  };
  const status =
    e.state === 'done'
      ? [mb(e.total), e.quality, e.completedAt ? new Date(e.completedAt).toLocaleDateString() : null].filter(Boolean).join(' · ')
      : e.state === 'error'
        ? e.error
        : e.state === 'paused'
          ? `Paused · ${pct}% · ${mb(e.bytes)}${e.total ? ` of ${mb(e.total)}` : ''}${e.resumable === false ? ' · will restart (server can\'t resume)' : ''}`
          : e.state === 'waiting'
            ? `Waiting for a connection · ${pct}%`
            : e.state === 'queued'
              ? 'Queued'
              : `${pct}% · ${mb(e.bytes)}${e.total ? ` of ${mb(e.total)}` : ''}${e.speed ? ` · ${mbps(e.speed)}` : ''}${eta(e) ? ` · ${eta(e)}` : ''}${e.error ? ` · ${e.error}` : ''}`;
  return (
    <li>
      {e.image ? <img src={e.image} alt="" width={44} height={60} loading="lazy" /> : <span class="mini-art"><Icon name={e.kind === 'audio' ? 'music' : 'film'} size={18} /></span>}
      <button class="track-text" onClick={open} disabled={e.state !== 'done'}>
        <b>{e.title}</b>
        <span class="muted small">{[e.subtitle, status].filter(Boolean).join(' · ')}</span>
        {e.state !== 'done' && e.state !== 'error' && <span class="dl-bar"><span style={{ width: `${pct}%` }} /></span>}
      </button>
      {(e.state === 'downloading' || e.state === 'queued' || e.state === 'waiting') && <button class="icon-btn" aria-label="Pause" onClick={() => pauseDownload(e.id)}><Icon name="pause" size={18} /></button>}
      {(e.state === 'paused' || e.state === 'error') && <button class="icon-btn" aria-label="Resume" onClick={() => resumeDownload(e.id)}><Icon name="download" size={18} /></button>}
      {e.state === 'done' && <button class="icon-btn" aria-label="Save a copy to device" title="Save a copy to your device" onClick={() => exportDownload(e.id)}><Icon name="up" size={18} /></button>}
      <button class="icon-btn" aria-label={e.state === 'done' ? 'Delete download' : 'Cancel download'} onClick={() => (e.state === 'done' ? removeDownload(e.id) : cancelDownload(e.id))}><Icon name={e.state === 'done' ? 'trash' : 'close'} size={18} /></button>
    </li>
  );
}

function Downloads() {
  const d = usePersisted(downloads);
  const [st, setSt] = useState<StorageInfo | null>(null);
  useEffect(() => void storageInfo().then(setSt), [Object.keys(d).length]);
  const list = Object.values(d).sort((a, b) => b.addedAt - a.addedAt);
  if (!downloadsSupported()) return <Empty title="Downloads aren't supported in this browser" />;
  const groups: [string, DownloadEntry[]][] = [
    ['Active', list.filter((e) => e.state === 'downloading' || e.state === 'queued' || e.state === 'waiting')],
    ['Paused', list.filter((e) => e.state === 'paused')],
    ['Completed', list.filter((e) => e.state === 'done')],
    ['Failed', list.filter((e) => e.state === 'error')],
  ];
  const hist = downloads.history();
  return (
    <>
      {st?.usedBytes != null && (
        <p class="muted small">
          Using {mb(st.usedBytes)}{st.freeBytes != null ? ` · ${mb(st.freeBytes)} available to the app` : ''}{st.persistent ? ' · storage protected from automatic clean-up' : ''}
        </p>
      )}
      {!list.length && (
        <Empty title="No downloads">
          Use Download on a film, episode, track or link. Offered for public-domain and openly licensed media, your own server (when it allows downloads) and direct files.
          Streams that can only be played online can't be saved.
        </Empty>
      )}
      {groups.map(([name, items]) =>
        items.length ? (
          <section key={name} class="dl-group">
            <h2>{name}</h2>
            <ul class="meta-list downloads">{items.map((e) => <DownloadRow key={e.id} e={e} />)}</ul>
          </section>
        ) : null,
      )}
      {hist.length > 0 && (
        <details class="setup">
          <summary>History ({hist.length})</summary>
          <ul class="meta-list">
            {hist.slice(0, 50).map((h, i) => (
              <li key={i}><span class="track-text"><b>{h.title}</b><span class="muted small">{h.outcome} · {mb(h.bytes)} · {new Date(h.at).toLocaleString()}</span></span></li>
            ))}
          </ul>
          <button class="link small" onClick={clearHistory}>Clear history</button>
        </details>
      )}
    </>
  );
}

export function Library({ tab = 'watchlist' }: { tab?: string }) {
  const wl = usePersisted(watchlist);
  usePersisted(progress);
  const favs = usePersisted(favorites);
  const cont = continueWatching();
  const rec = recentlyWatched();
  const favTitles = Object.values(favs)
    .filter((f) => f.kind === 'title')
    .sort((a, b) => b.addedAt - a.addedAt)
    .map((f) => f.data as Title);
  return (
    <div class="page">
      <h1 class="page-title">Library</h1>
      <div class="tabs">
        {TABS.map((t) => (
          <a key={t.id} class={t.id === tab ? 'active' : ''} href={href(`library/${t.id}`)}>
            {t.label}
          </a>
        ))}
      </div>
      {tab === 'watchlist' && (wl.length ? <Grid items={wl} /> : <Empty title="Your watchlist is empty">Tap “Watchlist” on any title to save it here.</Empty>)}
      {tab === 'continue' &&
        (cont.length ? (
          <div class="grid">
            {cont.map((p) => (
              <div key={p.key} class="lib-item">
                <Poster t={p.title} sub={`${p.season != null ? `S${p.season} E${p.episode} · ` : ''}${Math.max(1, Math.round((p.duration - p.position) / 60))} min left`} />
                <a class="btn small primary" href={p.titleKey.startsWith('url:') ? href('play', { url: p.ref.url }) : watchHref(p.titleKey, p.season, p.episode)}>Resume</a>
              </div>
            ))}
          </div>
        ) : (
          <Empty title="Nothing in progress" />
        ))}
      {tab === 'recent' &&
        (rec.length ? (
          <>
            <div class="grid">
              {rec.map((p) => (
                <Poster key={p.key} t={p.title} sub={`${p.completed ? 'Watched · ' : ''}${new Date(p.updatedAt).toLocaleDateString()}`} />
              ))}
            </div>
            <div class="center pad">
              <button class="btn" onClick={() => progress.clear()}>Clear history</button>
            </div>
          </>
        ) : (
          <Empty title="No viewing history yet" />
        ))}
      {tab === 'favorites' && (favTitles.length ? <Grid items={favTitles} /> : <Empty title="No favourite films or shows yet">Tap the heart on any title. Favourite songs are under Music.</Empty>)}
      {tab === 'downloads' && <Downloads />}
      {tab === 'servers' && <ServerLibrary serverId={new URLSearchParams(location.hash.split('?')[1] || '').get('server') || undefined} />}
    </div>
  );
}
