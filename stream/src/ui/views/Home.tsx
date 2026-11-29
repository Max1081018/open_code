import * as tmdb from '../../core/metadata/tmdb';
import { publicDomainRows } from '../../core/metadata/catalog';
import { jellyfinBrowse, jellyfinProvider } from '../../core/providers/jellyfin';
import { continueWatching, progress, settings, watchlist, recentlyWatched } from '../../core/store/state';
import { useAsync, usePersisted } from '../hooks';
import { Row, TitleRow, Poster } from '../components/Cards';
import { titleHref, watchHref, href } from '../router';
import { Icon } from '../components/Icon';
import type { Title } from '../../core/types';
import { lazy, Suspense } from 'preact/compat';

// The music row pulls in the music providers; keep it out of the first paint.
const MusicRow = lazy(() => import('./HomeMusic').then((m) => ({ default: m.HomeMusic })));

function Hero({ t }: { t: Title }) {
  return (
    <section class="hero" style={t.backdrop ? { backgroundImage: `url(${t.backdrop})` } : undefined}>
      <div class="hero-shade" />
      <div class="hero-body">
        <div class="eyebrow">Trending this week</div>
        <h1>{t.title}</h1>
        <p class="hero-meta">{[t.year, t.kind === 'tv' ? 'Series' : 'Film', t.rating ? `★ ${t.rating.toFixed(1)}` : null].filter(Boolean).join(' · ')}</p>
        <p class="hero-overview">{t.overview}</p>
        <div class="hero-actions">
          <a class="btn primary" href={titleHref(t.key)}>
            <Icon name="play" size={18} /> Details &amp; sources
          </a>
        </div>
      </div>
    </section>
  );
}

function ContinueRow() {
  usePersisted(progress);
  const items = continueWatching();
  if (!items.length) return null;
  return (
    <Row title="Continue watching" action={<a class="link" href={href('library/continue')}>All</a>}>
      {items.slice(0, 12).map((p) => (
        <a key={p.key} class="card continue" href={p.titleKey.startsWith('url:') ? href('play', { url: p.ref.url }) : watchHref(p.titleKey, p.season, p.episode)}>
          <div class="poster wide">
            {p.title.backdrop || p.title.poster ? <img src={(p.title.backdrop || p.title.poster)!} alt="" loading="lazy" decoding="async" /> : <div class="poster-fallback">{p.title.title}</div>}
            <div class="progress"><span style={{ width: `${Math.min(100, (p.position / p.duration) * 100)}%` }} /></div>
            <span class="play-badge"><Icon name="play" size={16} /></span>
          </div>
          <div class="card-title">{p.title.title}</div>
          <div class="card-sub">
            {p.season != null ? `S${p.season} E${p.episode} · ` : ''}
            {Math.max(1, Math.round((p.duration - p.position) / 60))} min left
          </div>
        </a>
      ))}
    </Row>
  );
}

function WatchlistRow() {
  const wl = usePersisted(watchlist);
  if (!wl.length) return null;
  return <Row title="Your watchlist" action={<a class="link" href={href('library/watchlist')}>All</a>}>{wl.slice(0, 18).map((t) => <Poster key={t.key} t={t} />)}</Row>;
}

/** "Because you watched X": TMDB recommendations for the most recent title. */
function Recommended() {
  usePersisted(progress);
  const last = recentlyWatched().find((p) => p.title.tmdbId);
  const r = useAsync((s) => (last ? tmdb.details(last.title.kind, last.title.tmdbId!, s).then((d) => d.related || []) : Promise.resolve([])), [last?.titleKey]);
  if (!last) return null;
  return <TitleRow title={`Because you watched ${last.title.title}`} items={r.data} loading={r.loading} error={r.error} />;
}

function JellyfinRow() {
  const s = usePersisted(settings);
  const r = useAsync((sig) => (jellyfinProvider.isConfigured() ? jellyfinBrowse(sig, 24) : Promise.resolve([])), [s.jellyfin.token]);
  if (!jellyfinProvider.isConfigured()) return null;
  return <TitleRow title="Recently added to your server" items={r.data} loading={r.loading} error={r.error} />;
}

function PublicDomain({ limit = 3 }: { limit?: number }) {
  const r = useAsync((s) => publicDomainRows(s), []);
  if (r.error) return <TitleRow title="Public domain" error={r.error} />;
  if (!r.data) return <TitleRow title="Free films" loading />;
  return (
    <>
      {r.data.slice(0, limit).map((row) => (
        <Row key={row.title} title={row.title}>
          {row.items.map((t) => <Poster key={t.key} t={t} />)}
        </Row>
      ))}
    </>
  );
}

function TmdbHome() {
  const trending = useAsync((s) => tmdb.trending('all', 'week', s), []);
  const movies = useAsync((s) => tmdb.popular('movie', 1, s), []);
  const tv = useAsync((s) => tmdb.popular('tv', 1, s), []);
  const hero = trending.data?.find((t) => t.backdrop);
  return (
    <>
      {hero ? <Hero t={hero} /> : <div class="hero skeleton-hero" />}
      <ContinueRow />
      <JellyfinRow />
      <TitleRow title="Trending" items={trending.data} loading={trending.loading} error={trending.error} />
      <Recommended />
      <TitleRow title="Popular films" items={movies.data} loading={movies.loading} error={movies.error} />
      <TitleRow title="Popular series" items={tv.data} loading={tv.loading} error={tv.error} />
      <Suspense fallback={null}><MusicRow /></Suspense>
      <WatchlistRow />
      <PublicDomain limit={1} />
    </>
  );
}

export function Home() {
  const s = usePersisted(settings);
  if (s.tmdbKey) return <TmdbHome />;
  return (
    <>
      <section class="notice">
        <h1>Free films, music and your own library.</h1>
        <p>
          Public-domain films and music from the Internet Archive, live radio, your Jellyfin server and any link — tuned for slow connections. Add a free TMDB key in{' '}
          <a href="#/profile">Profile</a> to browse every film and series.
        </p>
        <div class="hero-actions">
          <a class="btn primary" href="#/search"><Icon name="search" size={18} /> Search or paste a link</a>
          <a class="btn" href="#/profile">Set up</a>
        </div>
      </section>
      <ContinueRow />
      <JellyfinRow />
      <PublicDomain />
      <Suspense fallback={null}><MusicRow /></Suspense>
      <WatchlistRow />
    </>
  );
}
