import { continueWatching, recentlyWatched, progress, watchlist, recent } from '../../core/store/state';
import { usePersisted } from '../hooks';
import { Grid, Empty, Poster } from '../components/Cards';
import { href, watchHref } from '../router';

const TABS = [
  { id: 'watchlist', label: 'Watchlist' },
  { id: 'continue', label: 'Continue watching' },
  { id: 'recent', label: 'Recently watched' },
];

export function Library({ tab = 'watchlist' }: { tab?: string }) {
  const wl = usePersisted(watchlist);
  usePersisted(progress);
  usePersisted(recent);
  const cont = continueWatching();
  const rec = recentlyWatched();
  return (
    <div class="page">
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
                <Poster key={p.key} t={p.title} sub={new Date(p.updatedAt).toLocaleDateString()} />
              ))}
            </div>
            <div class="center pad">
              <button class="btn" onClick={() => { progress.set({}); recent.set([]); }}>Clear history</button>
            </div>
          </>
        ) : (
          <Empty title="No viewing history yet" />
        ))}
    </div>
  );
}
