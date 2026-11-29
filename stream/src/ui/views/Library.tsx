import { continueWatching, recentlyWatched, progress, watchlist, favorites } from '../../core/store/state';
import { downloads, removeDownload, pauseDownload, resumeDownload, downloadsSupported } from '../../core/offline/downloads';
import { usePersisted } from '../hooks';
import { Grid, Empty, Poster } from '../components/Cards';
import { Icon } from '../components/Icon';
import { href, watchHref } from '../router';
import { player } from '../components/Tracks';
import type { Title } from '../../core/types';
import type { Track } from '../../core/music/types';

const TABS = [
  { id: 'watchlist', label: 'Watchlist' },
  { id: 'continue', label: 'Continue' },
  { id: 'recent', label: 'History' },
  { id: 'favorites', label: 'Favourites' },
  { id: 'downloads', label: 'Downloads' },
];

const mb = (b?: number) => (b ? `${(b / 1e6).toFixed(b > 1e8 ? 0 : 1)} MB` : '');

function Downloads() {
  const d = usePersisted(downloads);
  const list = Object.values(d).sort((a, b) => b.addedAt - a.addedAt);
  if (!downloadsSupported()) return <Empty title="Downloads aren't supported in this browser" />;
  if (!list.length)
    return (
      <Empty title="No downloads">
        Save public-domain films, your Jellyfin media or music for offline playback with the Download button. Online-only streams can't be saved.
      </Empty>
    );
  return (
    <ul class="meta-list downloads">
      {list.map((e) => {
        const pct = e.total ? Math.round((e.bytes / e.total) * 100) : 0;
        const open = async () => {
          if (e.kind === 'audio') (await player()).playQueue([e.ref as Track], 0);
          else {
            const r = e.ref as { key: string; season?: number; episode?: number };
            location.hash = watchHref(r.key, r.season, r.episode);
          }
        };
        return (
          <li key={e.id}>
            {e.image ? <img src={e.image} alt="" width={44} height={60} loading="lazy" /> : <span class="mini-art"><Icon name={e.kind === 'audio' ? 'music' : 'film'} size={18} /></span>}
            <button class="track-text" onClick={open} disabled={e.state !== 'done'}>
              <b>{e.title}</b>
              <span class="muted small">
                {[e.subtitle, e.state === 'done' ? mb(e.total) : e.state === 'error' ? e.error : `${e.state === 'paused' ? 'Paused' : 'Downloading'} ${pct}% · ${mb(e.bytes)}${e.total ? ` of ${mb(e.total)}` : ''}`].filter(Boolean).join(' · ')}
              </span>
              {e.state !== 'done' && e.state !== 'error' && <span class="dl-bar"><span style={{ width: `${pct}%` }} /></span>}
            </button>
            {e.state === 'downloading' && <button class="icon-btn" aria-label="Pause" onClick={() => pauseDownload(e.id)}><Icon name="pause" size={18} /></button>}
            {(e.state === 'paused' || e.state === 'error') && <button class="icon-btn" aria-label="Resume" onClick={() => resumeDownload(e.id)}><Icon name="download" size={18} /></button>}
            <button class="icon-btn" aria-label="Delete download" onClick={() => removeDownload(e.id)}><Icon name="trash" size={18} /></button>
          </li>
        );
      })}
    </ul>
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
    </div>
  );
}
