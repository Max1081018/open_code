import type { ComponentChildren } from 'preact';
import type { Title } from '../../core/types';
import { titleHref } from '../router';

/** TMDB serves fixed widths; let the browser pick by screen density and layout width. */
function tmdbSrcset(url: string): string | undefined {
  const m = url.match(/^(https:\/\/image\.tmdb\.org\/t\/p\/)w\d+(\/.+)$/);
  return m ? `${m[1]}w154${m[2]} 154w, ${m[1]}w185${m[2]} 185w, ${m[1]}w342${m[2]} 342w` : undefined;
}

export function Poster({ t, sub }: { t: Title; sub?: string }) {
  return (
    <a class="card" href={titleHref(t.key)} aria-label={`${t.title}${t.year ? ` (${t.year})` : ''}`}>
      <div class="poster">
        {t.poster ? <img src={t.poster} srcset={tmdbSrcset(t.poster)} sizes="(max-width: 600px) 30vw, 172px" alt="" loading="lazy" decoding="async" width={185} height={278} /> : <div class="poster-fallback">{t.title}</div>}
        {t.kind === 'tv' && <span class="tag">TV</span>}
      </div>
      <div class="card-title">{t.title}</div>
      <div class="card-sub">{sub ?? [t.year, t.matchedVia ? `with ${t.matchedVia}` : null].filter(Boolean).join(' · ')}</div>
    </a>
  );
}

export function Row({ title, children, action }: { title: string; children: ComponentChildren; action?: ComponentChildren }) {
  return (
    <section class="row">
      <div class="row-head">
        <h2>{title}</h2>
        {action}
      </div>
      <div class="row-scroll">{children}</div>
    </section>
  );
}

export function TitleRow({ title, items, loading, error }: { title: string; items?: Title[]; loading?: boolean; error?: string }) {
  if (error) return <Row title={title}><div class="muted pad">Couldn't load: {error}</div></Row>;
  if (loading && !items) return <Row title={title}>{Array.from({ length: 6 }, (_, i) => <div key={i} class="card skeleton"><div class="poster" /></div>)}</Row>;
  if (!items?.length) return null;
  return <Row title={title}>{items.map((t) => <Poster key={t.key} t={t} />)}</Row>;
}

export function Grid({ items }: { items: Title[] }) {
  return <div class="grid">{items.map((t) => <Poster key={t.key} t={t} />)}</div>;
}

export function Spinner({ label }: { label?: string }) {
  return (
    <div class="spinner-wrap" role="status">
      <div class="spinner" />
      {label && <span>{label}</span>}
    </div>
  );
}

export function Empty({ title, children }: { title: string; children?: ComponentChildren }) {
  return (
    <div class="empty">
      <h3>{title}</h3>
      {children}
    </div>
  );
}
