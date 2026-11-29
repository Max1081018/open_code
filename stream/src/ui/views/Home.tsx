import * as tmdb from '../../core/metadata/tmdb';
import { publicDomainRows } from '../../core/metadata/catalog';
import { jellyfinBrowse, jellyfinProvider } from '../../core/providers/jellyfin';
import { continueWatching, progress, settings } from '../../core/store/state';
import { useAsync, usePersisted } from '../hooks';
import { Row, TitleRow, Poster } from '../components/Cards';
import { titleHref, watchHref, href } from '../router';
import { Icon } from '../components/Icon';
import type { Title } from '../../core/types';

function Hero({ t }: { t: Title }) {
  return (
    <section class="hero" style={t.backdrop ? { backgroundImage: `url(${t.backdrop})` } : undefined}>
      <div class="hero-shade" />
      <div class="hero-body">
        <div class="eyebrow">Trending this week</div>
        <h1>{t.title}</h1>
        <p class="hero-meta">
          {[t.year, t.kind === 'tv' ? 'Series' : 'Film', t.rating ? `★ ${t.rating.toFixed(1)}` : null].filter(Boolean).join(' · ')}
        </p>
        <p class="hero-overview">{t.overview}</p>
        <div class="hero-actions">
          <a class="btn primary" href={titleHref(t.key)}>
            <Icon name="play" size={18} /> Watch options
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
        <a key={p.key} class="card continue" href={watchHref(p.titleKey, p.season, p.episode)}>
          <div class="poster wide">
            {p.title.backdrop || p.title.poster ? <img src={(p.title.backdrop || p.title.poster)!} alt="" loading="lazy" /> : <div class="poster-fallback">{p.title.title}</div>}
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

function TmdbHome() {
  const trending = useAsync((s) => tmdb.trending('all', 'week', s), []);
  const movies = useAsync((s) => tmdb.popular('movie', 1, s), []);
  const tv = useAsync((s) => tmdb.popular('tv', 1, s), []);
  const anime = useAsync((s) => tmdb.anime('tv', s), []);
  const docs = useAsync((s) => tmdb.discover('movie', { with_genres: tmdb.GENRE_DOCUMENTARY }, s), []);
  const hero = trending.data?.find((t) => t.backdrop);
  return (
    <>
      {hero ? <Hero t={hero} /> : <div class="hero skeleton-hero" />}
      <ContinueRow />
      <JellyfinRow />
      <TitleRow title="Trending" items={trending.data} loading={trending.loading} error={trending.error} />
      <TitleRow title="Popular films" items={movies.data} loading={movies.loading} error={movies.error} />
      <TitleRow title="Popular series" items={tv.data} loading={tv.loading} error={tv.error} />
      <TitleRow title="Anime" items={anime.data} loading={anime.loading} error={anime.error} />
      <TitleRow title="Documentaries" items={docs.data} loading={docs.loading} error={docs.error} />
      <PublicDomain />
    </>
  );
}

function JellyfinRow() {
  const s = usePersisted(settings);
  const r = useAsync((sig) => (jellyfinProvider.isConfigured() ? jellyfinBrowse(sig, 24) : Promise.resolve([])), [s.jellyfin.token]);
  if (!jellyfinProvider.isConfigured()) return null;
  return <TitleRow title="On your Jellyfin server" items={r.data} loading={r.loading} error={r.error} />;
}

function PublicDomain() {
  const r = useAsync((s) => publicDomainRows(s), []);
  if (r.error) return <TitleRow title="Public domain" error={r.error} />;
  if (!r.data) return <TitleRow title="Public-domain feature films" loading />;
  return (
    <>
      {r.data.map((row) => (
        <Row key={row.title} title={row.title}>
          {row.items.map((t) => <Poster key={t.key} t={t} />)}
        </Row>
      ))}
    </>
  );
}

export function Home() {
  const s = usePersisted(settings);
  if (s.tmdbKey) return <TmdbHome />;
  return (
    <>
      <section class="notice">
        <h1>Free films, your own library, any link.</h1>
        <p>
          You're browsing public-domain films from the Internet Archive. Add a free TMDB API key in <a href="#/settings">Settings</a> to search
          and browse every film and series. Add your Jellyfin server to play your own library.
        </p>
        <div class="hero-actions">
          <a class="btn primary" href="#/settings">Set up</a>
          <a class="btn" href="#/search"><Icon name="link" size={18} /> Paste a link</a>
        </div>
      </section>
      <ContinueRow />
      <JellyfinRow />
      <PublicDomain />
    </>
  );
}
