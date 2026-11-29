import { render } from 'preact';
import { App } from './ui/App';
import './styles.css';

render(<App />, document.getElementById('app')!);

// Non-critical startup work runs after first paint, when the main thread is idle.
const idle = (fn: () => void) => ((window as any).requestIdleCallback ? (window as any).requestIdleCallback(fn, { timeout: 3000 }) : setTimeout(fn, 1200));
idle(() => {
  // Account session + sync (supabase-js is only downloaded when a backend is configured).
  import('./core/sync/supabase').then(({ backendConfig }) => backendConfig() && import('./core/sync/account').then((m) => m.startAccount()));
  // Finish downloads that were interrupted by closing the app.
  import('./core/offline/downloads').then((m) => m.resumeAll());
});

if ('serviceWorker' in navigator && import.meta.env.PROD) {
  window.addEventListener('load', () => navigator.serviceWorker.register('./sw.js').catch(() => {}));
}
