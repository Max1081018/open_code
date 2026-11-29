import { useEffect, useState } from 'preact/hooks';

export interface Route {
  path: string[];
  query: URLSearchParams;
}

function parse(): Route {
  const h = location.hash.replace(/^#\/?/, '');
  const [p, q = ''] = h.split('?');
  return { path: p.split('/').filter(Boolean).map(decodeURIComponent), query: new URLSearchParams(q) };
}

export function useRoute(): Route {
  const [r, setR] = useState(parse());
  useEffect(() => {
    const on = () => setR(parse());
    window.addEventListener('hashchange', on);
    return () => window.removeEventListener('hashchange', on);
  }, []);
  return r;
}

export function href(path: string, query?: Record<string, string | number | undefined>): string {
  const q = query
    ? new URLSearchParams(Object.entries(query).filter(([, v]) => v !== undefined && v !== '') as [string, string][]).toString()
    : '';
  return `#/${path}${q ? `?${q}` : ''}`;
}

export function go(path: string, query?: Record<string, string | number | undefined>, replace = false) {
  const h = href(path, query);
  if (replace) history.replaceState(null, '', h);
  else history.pushState(null, '', h);
  window.dispatchEvent(new HashChangeEvent('hashchange'));
}

export const titleHref = (key: string) => href(`title/${encodeURIComponent(key)}`);
export const watchHref = (key: string, season?: number, episode?: number) => href(`watch/${encodeURIComponent(key)}`, { s: season, e: episode });
