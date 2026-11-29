import { lazy, Suspense } from 'preact/compat';
import { useRoute, href } from './router';
import { Icon } from './components/Icon';
import { Spinner } from './components/Cards';
import { useAdaptiveConcurrency, useNet } from './hooks';
import { Home } from './views/Home';

// Everything but Home is split out so first paint downloads as little as possible.
const Browse = lazy(() => import('./views/Browse').then((m) => ({ default: m.Browse })));
const Search = lazy(() => import('./views/Search').then((m) => ({ default: m.Search })));
const Details = lazy(() => import('./views/Details').then((m) => ({ default: m.Details })));
const Watch = lazy(() => import('./views/Watch').then((m) => ({ default: m.Watch })));
const Library = lazy(() => import('./views/Library').then((m) => ({ default: m.Library })));
const Settings = lazy(() => import('./views/Settings').then((m) => ({ default: m.Settings })));

const NAV = [
  { path: '', label: 'Home', icon: 'home' },
  { path: 'browse', label: 'Browse', icon: 'grid' },
  { path: 'search', label: 'Search', icon: 'search' },
  { path: 'library', label: 'Library', icon: 'library' },
  { path: 'settings', label: 'Settings', icon: 'settings' },
];

function NetPill() {
  const n = useNet();
  if (n.quality === 'good' || n.quality === 'excellent' || (n.quality === 'fair' && n.samples === 0)) return null;
  const label = n.quality === 'offline' ? 'Offline' : n.quality === 'very-poor' ? 'Very slow connection' : n.quality === 'poor' ? 'Slow connection' : 'Fair connection';
  return (
    <span class={`net-pill q-${n.quality}`} title="Measured from your recent downloads">
      <Icon name="signal" size={14} /> {label}
    </span>
  );
}

export function App() {
  useAdaptiveConcurrency();
  const route = useRoute();
  const top = route.path[0] || '';
  const watching = top === 'watch' || top === 'play';

  let view;
  switch (top) {
    case '':
      view = <Home />;
      break;
    case 'browse':
    case 'trending':
    case 'movies':
    case 'tv':
    case 'anime':
      view = <Browse tab={top === 'browse' ? route.path[1] || 'trending' : top} genre={route.query.get('genre') || undefined} />;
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
    case 'library':
      view = <Library tab={route.path[1]} />;
      break;
    case 'settings':
      view = <Settings />;
      break;
    default:
      view = <Home />;
  }

  return (
    <div class={`app ${watching ? 'is-watching' : ''}`}>
      {!watching && (
        <header class="topbar">
          <a class="brand" href="#/">
            <span class="brand-mark">▶</span> Open<b>Stream</b>
          </a>
          <nav class="topnav">
            {NAV.map((n) => (
              <a key={n.path} href={href(n.path)} class={top === n.path || (n.path === 'browse' && ['trending', 'movies', 'tv', 'anime'].includes(top)) ? 'active' : ''}>
                {n.label}
              </a>
            ))}
          </nav>
          <NetPill />
        </header>
      )}
      <main class="main">
        <Suspense fallback={<Spinner />}>{view}</Suspense>
      </main>
      {!watching && (
        <nav class="tabbar" aria-label="Main">
          {NAV.map((n) => (
            <a key={n.path} href={href(n.path)} class={top === n.path || (n.path === 'browse' && ['trending', 'movies', 'tv', 'anime'].includes(top)) ? 'active' : ''}>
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
