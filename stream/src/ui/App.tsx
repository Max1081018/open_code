import { lazy, Suspense } from 'preact/compat';
import { useEffect, useState } from 'preact/hooks';
import { useRoute, href, go } from './router';
import { Icon } from './components/Icon';
import { Spinner } from './components/Cards';
import { useAdaptiveConcurrency, useNet } from './hooks';
import { Home } from './views/Home';
import { MiniPlayer } from './components/MiniPlayer';
import { Avatar } from './components/Avatar';

// Everything but Home is split out so first paint downloads as little as possible.
const Browse = lazy(() => import('./views/Browse').then((m) => ({ default: m.Browse })));
const Search = lazy(() => import('./views/Search').then((m) => ({ default: m.Search })));
const Details = lazy(() => import('./views/Details').then((m) => ({ default: m.Details })));
const Watch = lazy(() => import('./views/Watch').then((m) => ({ default: m.Watch })));
const Library = lazy(() => import('./views/Library').then((m) => ({ default: m.Library })));
const Profile = lazy(() => import('./views/Profile').then((m) => ({ default: m.Profile })));
const Music = lazy(() => import('./views/Music').then((m) => ({ default: m.Music })));
const AlbumView = lazy(() => import('./views/Album').then((m) => ({ default: m.AlbumView })));
const Sources = lazy(() => import('./views/Sources').then((m) => ({ default: m.Sources })));
const LinkView = lazy(() => import('./views/Link').then((m) => ({ default: m.Link })));
const NowPlaying = lazy(() => import('./views/NowPlaying').then((m) => ({ default: m.NowPlaying })));

/** Bottom bar on phones (5 thumb-reachable tabs); Search and Profile live in the top bar. */
const TABS = [
  { path: '', label: 'Home', icon: 'home' },
  { path: 'movies', label: 'Movies', icon: 'film' },
  { path: 'tv', label: 'TV', icon: 'tv' },
  { path: 'music', label: 'Music', icon: 'music' },
  { path: 'library', label: 'Library', icon: 'library' },
];
const DESKTOP = [...TABS.slice(0, 4), { path: 'search', label: 'Search', icon: 'search' }, TABS[4]];

function NetPill() {
  const n = useNet();
  if (n.quality === 'good' || n.quality === 'excellent' || (n.quality === 'fair' && n.samples === 0)) return null;
  const label = n.quality === 'offline' ? 'Offline' : n.quality === 'very-poor' ? 'Very slow' : n.quality === 'poor' ? 'Slow' : 'Fair';
  return (
    <span class={`net-pill q-${n.quality}`} title="Measured from your recent downloads">
      <Icon name="signal" size={14} /> {label}
    </span>
  );
}

function section(top: string, sub?: string) {
  if (top === 'browse') return sub === 'tv' ? 'tv' : 'movies';
  if (top === 'anime' || top === 'trending') return 'movies';
  if (top === 'album' || top === 'nowplaying') return 'music';
  if (top === 'settings' || top === 'sources') return 'profile';
  return top;
}

export function App() {
  useAdaptiveConcurrency();
  const route = useRoute();
  const top = route.path[0] || '';
  const watching = top === 'watch' || top === 'play';
  const cur = section(top, route.path[1]);
  const [scrolled, setScrolled] = useState(false);

  useEffect(() => {
    const on = () => setScrolled(window.scrollY > 8);
    window.addEventListener('scroll', on, { passive: true });
    return () => window.removeEventListener('scroll', on);
  }, []);
  // Paste a media link anywhere (outside text fields) to play it.
  useEffect(() => {
    const on = (e: ClipboardEvent) => {
      const t = e.target as HTMLElement;
      if (t?.closest?.('input, textarea, [contenteditable]')) return;
      const text = e.clipboardData?.getData('text')?.trim() || '';
      if (/^https?:\/\/\S+$/i.test(text)) {
        e.preventDefault();
        go('link', { url: text });
      }
    };
    document.addEventListener('paste', on);
    return () => document.removeEventListener('paste', on);
  }, []);

  // New screen starts at the top, like a native app.
  useEffect(() => window.scrollTo(0, 0), [top, route.path[1]]);

  let view;
  switch (top) {
    case '':
      view = <Home />;
      break;
    case 'movies':
    case 'tv':
    case 'anime':
    case 'trending':
      view = <Browse tab={top} genre={route.query.get('genre') || undefined} />;
      break;
    case 'browse':
      view = <Browse tab={route.path[1] || 'movies'} genre={route.query.get('genre') || undefined} />;
      break;
    case 'search':
      view = <Search initial={route.query.get('q') || ''} />;
      break;
    case 'title':
      view = <Details key={route.path[1]} titleKey={route.path[1]} />;
      break;
    case 'watch':
      view = <Watch key={`${route.path[1]}:${route.query.get('s')}:${route.query.get('e')}`} titleKey={route.path[1]} season={num(route.query.get('s'))} episode={num(route.query.get('e'))} />;
      break;
    case 'play':
      view = <Watch key={`url:${route.query.get('url')}`} url={route.query.get('url') || ''} />;
      break;
    case 'music':
      view = <Music tab={route.path[1] || 'discover'} q={route.query.get('q') || ''} />;
      break;
    case 'album':
      view = <AlbumView key={route.path[1]} id={route.path[1]} />;
      break;
    case 'nowplaying':
      view = <NowPlaying />;
      break;
    case 'library':
      view = <Library tab={route.path[1]} />;
      break;
    case 'sources':
      view = <Sources />;
      break;
    case 'link':
      view = <LinkView key={route.query.get('url')} url={route.query.get('url') || ''} />;
      break;
    case 'profile':
    case 'settings':
      view = <Profile />;
      break;
    default:
      view = <Home />;
  }

  return (
    <div class={`app ${watching ? 'is-watching' : ''}`}>
      {!watching && top !== 'nowplaying' && (
        <header class={`topbar ${scrolled ? 'scrolled' : ''}`}>
          <a class="brand" href="#/" aria-label="OpenStream home">
            <span class="brand-mark"><Icon name="play" size={14} /></span>
            <span class="brand-name">Open<b>Stream</b></span>
          </a>
          <nav class="topnav" aria-label="Sections">
            {DESKTOP.map((n) => (
              <a key={n.path} href={href(n.path)} class={cur === n.path ? 'active' : ''}>
                {n.label}
              </a>
            ))}
          </nav>
          <span class="top-actions">
            <NetPill />
            <a class={`icon-btn ${cur === 'search' ? 'on' : ''}`} href="#/search" aria-label="Search">
              <Icon name="search" />
            </a>
            <a class="icon-btn" href="#/profile" aria-label="Profile">
              <Avatar size={30} />
            </a>
          </span>
        </header>
      )}
      <main class="main">
        <Suspense fallback={<Spinner />}>{view}</Suspense>
      </main>
      {!watching && top !== 'nowplaying' && <MiniPlayer />}
      {!watching && top !== 'nowplaying' && (
        <nav class="tabbar" aria-label="Main">
          {TABS.map((n) => (
            <a key={n.path} href={href(n.path)} class={cur === n.path ? 'active' : ''} aria-current={cur === n.path ? 'page' : undefined}>
              <Icon name={n.icon} />
              <span>{n.label}</span>
            </a>
          ))}
        </nav>
      )}
    </div>
  );
}

function num(s: string | null) {
  return s != null && s !== '' ? +s : undefined;
}
