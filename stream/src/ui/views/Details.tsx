import { useEffect, useMemo, useState } from 'preact/hooks';
import { getDetails, getEpisodes, contentRef } from '../../core/metadata/catalog';
import { progress, watchlist, toggleWatchlist, playbackKey, getProgress, settings } from '../../core/store/state';
import { useAsync, usePersisted, useNet } from '../hooks';
import { Spinner, Empty, TitleRow } from '../components/Cards';
import { Icon } from '../components/Icon';
import { ProviderStatus, SourceList, useSession } from '../components/SourceList';
import { watchHref } from '../router';
import { getSession, peekSession } from '../sessionCache';
import type { SourceSession } from '../../core/sources/engine';
import { downloads, downloadsSupported, startDownload } from '../../core/offline/downloads';
import { videoDownloadId, refTitleKey } from '../../core/providers/offline';
import { myLinks, addMyLink, removeMyLink, linkKey } from '../../core/providers/myLinks';
import { sanitizeUrl, redactUrl } from '../../core/links/inspect';
import { favorites, isFavorite, toggleFavorite } from '../../core/store/state';
import type { DownloadOption, Episode, TitleDetails } from '../../core/types';

const fmtDate = (d?: string) => (d ? new Date(d).toLocaleDateString(undefined, { year: 'numeric', month: 'short', day: 'numeric' }) : '');

/** Source session for a title/episode, shared by the Watch button and the sources panel. */
function useAvailability(d: TitleDetails, ep?: Episode) {
  const ref = useMemo(() => contentRef(d, ep), [d.key, ep?.season, ep?.episode]);
  const net = useNet();
  const s = usePersisted(settings);
  // Verifying costs some KB per source; on metered/very slow links wait for a tap.
  const auto = s.qualityProfile !== 'data-saver' && s.qualityProfile !== 'very-slow' && net.quality !== 'very-poor';
  const [session, setSession] = useState<SourceSession | undefined>(() => peekSession(ref) || (auto ? getSession(ref) : undefined));
  useEffect(() => setSession(peekSession(ref) || (auto ? getSession(ref) : undefined)), [ref]);
  const st = useSession(session);
  return { ref, session, st, start: () => setSession(getSession(ref)), recheck: () => setSession(getSession(ref, true)) };
}

type Avail = ReturnType<typeof useAvailability>;

/** Attach your own copy (NAS, a DRM-free purchase) to this exact title/episode. */
function AddLink({ a, ep }: { a: Avail; ep?: Episode }) {
  const [open, setOpen] = useState(false);
  const [url, setUrl] = useState('');
  const [err, setErr] = useState('');
  const key = linkKey(refTitleKey(a.ref) || '', ep?.season, ep?.episode);
  const mine = usePersisted(myLinks)[key] || [];
  return (
    <div class="add-link">
      {mine.map((l) => (
        <div key={l.url} class="small muted my-link">
          <Icon name="link" size={14} /> {redactUrl(l.url)}
          <button class="link small" onClick={() => { removeMyLink(key, l.url); a.recheck(); }}>Remove</button>
        </div>
      ))}
      {!open ? (
        <button class="link small" onClick={() => setOpen(true)}>+ Add your own link for this {ep ? 'episode' : 'title'}</button>
      ) : (
        <form
          class="field-row"
          onSubmit={(e) => {
            e.preventDefault();
            const s = sanitizeUrl(url);
            if (!s.url || s.error) return setErr(s.error || 'Invalid link');
            addMyLink(key, { url: s.url, auth: s.authHeader });
            setUrl('');
            setOpen(false);
            setErr('');
            a.recheck();
          }}
        >
          <input value={url} placeholder="https://… .m3u8 / .mpd / .mp4" onInput={(e) => setUrl((e.target as HTMLInputElement).value)} inputMode="url" autoComplete="off" />
          <button class="btn small primary">Add</button>
          {err && <span class="warn small">{err}</span>}
        </form>
      )}
    </div>
  );
}

function Availability({ a, ep }: { a: Avail; ep?: Episode }) {
  const { session, st } = a;
  return (
    <section class="availability">
      <div class="row-head">
        <h2>Playback sources{ep ? ` · S${ep.season} E${ep.episode}` : ''}</h2>
        {session && st?.done && <button class="link" onClick={a.recheck}>Re-check</button>}
      </div>
      {!session ? (
        <button class="btn" onClick={a.start}>Check available sources</button>
      ) : st ? (
        <>
          <ProviderStatus st={st} />
          <SourceList st={st} />
        </>
      ) : null}
      <AddLink a={a} ep={ep} />
      <p class="muted small">Sources come only from providers you've enabled. Finding a title's information doesn't mean a playable copy exists.</p>
    </section>
  );
}

/**
 * The Watch button never points at nothing: it's enabled only once a source has
 * been verified (or found on this device), and says so plainly when none exists.
 */
function WatchButton({ a, watch, label }: { a: Avail; watch: string; label: string }) {
  const { session, st } = a;
  if (!session)
    return (
      <button class="btn primary big" onClick={a.start}>
        <Icon name="search" size={20} /> Find a source
      </button>
    );
  const best = session.best();
  if (best)
    return (
      <a class="btn primary big" href={watch}>
        <Icon name="play" size={20} /> {label}
      </a>
    );
  if (st && st.done)
    return (
      <button class="btn big" disabled title="No enabled provider has a playable copy">
        No playable source
      </button>
    );
  return (
    <button class="btn primary big" disabled>
      <span class="spinner sm" /> Finding sources…
    </button>
  );
}

function DownloadButton({ a, t, ep }: { a: Avail; t: TitleDetails; ep?: Episode }) {
  const dl = usePersisted(downloads);
  const [pick, setPick] = useState(false);
  const [err, setErr] = useState('');
  const id = videoDownloadId(t.key, ep?.season, ep?.episode);
  const e = dl[id];
  if (!downloadsSupported()) return null;
  if (e)
    return (
      <a class="btn" href="#/library/downloads">
        <Icon name="download" size={18} /> {e.state === 'done' ? 'Downloaded' : e.state === 'error' ? 'Download failed' : `${e.total ? Math.round((e.bytes / e.total) * 100) : 0}%`}
      </a>
    );
  // Only whole files the source allows saving (licence / server permission), from verified sources.
  const opts: (DownloadOption & { provider: string })[] = [];
  for (const s of a.st?.sources || []) {
    if (s.status !== 'ok') continue;
    for (const c of [s.candidate, ...(s.candidate.variants || [])]) if (c.download && !opts.some((o) => o.url === c.download!.url)) opts.push({ ...c.download, provider: s.candidate.providerName, height: c.download.height ?? c.height });
  }
  if (!opts.length) return null;
  opts.sort((x, y) => (x.sizeBytes ?? x.bitrate ?? 0) - (y.sizeBytes ?? y.bitrate ?? 0));
  const start = (o: (typeof opts)[number]) =>
    startDownload({
      id,
      url: o.url,
      headers: o.headers,
      kind: 'video',
      title: t.title,
      subtitle: ep ? `S${ep.season} E${ep.episode}` : undefined,
      image: t.poster,
      mime: o.mime,
      quality: `${o.label} · ${o.provider}`,
      permission: o.permission,
      expectedBytes: o.sizeBytes,
      ref: { key: t.key, season: ep?.season, episode: ep?.episode },
    }).then(() => setPick(false), (x) => setErr(String(x?.message || x)));
  return (
    <span class="dl-picker">
      <button class="btn" onClick={() => (opts.length === 1 ? start(opts[0]) : setPick(!pick))}>
        <Icon name="download" size={18} /> Download{opts.length === 1 && opts[0].sizeBytes ? ` (${Math.round(opts[0].sizeBytes / 1e6)} MB)` : ''}
      </button>
      {pick && (
        <div class="sheet-inline dl-options">
          {opts.map((o) => (
            <button key={o.url} class="opt" onClick={() => start(o)}>
              <span>{o.label}{o.height ? ` · ${o.height}p` : ''} <span class="muted small">· {o.provider}{o.resumable ? '' : ' · no resume'}</span></span>
              <span class="muted small">{o.sizeBytes ? `${(o.sizeBytes / 1e6).toFixed(0)} MB` : o.bitrate ? `${Math.round(o.bitrate / 1000)} kb/s` : ''}</span>
            </button>
          ))}
          {opts[0]?.permission && <span class="muted small pad">Allowed by: {opts[0].permission}</span>}
        </div>
      )}
      {err && <span class="warn small">{err}</span>}
    </span>
  );
}

function Episodes({ d, season, onSeason }: { d: TitleDetails; season: number; onSeason: (n: number) => void }) {
  usePersisted(progress);
  const eps = useAsync((s) => getEpisodes(d, season, s), [d.key, season]);
  return (
    <section class="episodes">
      <div class="row-head">
        <h2>Episodes</h2>
        {d.seasons && d.seasons.length > 1 && (
          <select value={season} onChange={(e) => onSeason(+(e.target as HTMLSelectElement).value)} aria-label="Season">
            {d.seasons.map((s) => (
              <option key={s.season} value={s.season}>
                {s.name} ({s.episodeCount})
              </option>
            ))}
          </select>
        )}
      </div>
      {eps.loading && <Spinner />}
      {eps.error && <p class="muted">Couldn't load episodes: {eps.error}</p>}
      <ol class="ep-list">
        {eps.data?.map((e) => {
          const p = getProgress(playbackKey(d.key, e.season, e.episode));
          const aired = !e.airDate || new Date(e.airDate) <= new Date();
          return (
            <li key={`${e.season}-${e.episode}`} class={`ep ${aired ? '' : 'unaired'}`}>
              <a href={watchHref(d.key, e.season, e.episode)}>
                <div class="ep-thumb">
                  {e.still ? <img src={e.still} alt="" loading="lazy" width={160} height={90} /> : <span>{e.episode}</span>}
                  {p && p.duration > 0 && <div class="progress"><span style={{ width: `${Math.min(100, (p.position / p.duration) * 100)}%` }} /></div>}
                </div>
                <div class="ep-body">
                  <div class="ep-title">
                    {e.episode}. {e.title}
                  </div>
                  <div class="muted small">{[fmtDate(e.airDate), e.runtime ? `${e.runtime} min` : null, aired ? null : 'Not yet aired'].filter(Boolean).join(' · ')}</div>
                  {e.overview && <p class="ep-overview">{e.overview}</p>}
                </div>
              </a>
            </li>
          );
        })}
      </ol>
    </section>
  );
}

export function Details({ titleKey }: { titleKey: string }) {
  const d = useAsync((s) => getDetails(titleKey, s), [titleKey]);
  const wl = usePersisted(watchlist);
  usePersisted(progress);
  const [season, setSeason] = useState<number | null>(null);

  if (d.loading && !d.data) return <Spinner label="Loading details" />;
  if (d.error || !d.data) return <Empty title="Couldn't load this title">{d.error}</Empty>;
  return <DetailsBody t={d.data} wl={wl} season={season} setSeason={setSeason} />;
}

function DetailsBody({ t, wl, season, setSeason }: { t: TitleDetails; wl: { key: string }[]; season: number | null; setSeason: (n: number) => void }) {
  usePersisted(favorites);
  const isTv = t.kind === 'tv';
  const firstSeason = t.seasons?.find((s) => s.season > 0)?.season ?? t.seasons?.[0]?.season ?? 1;
  const curSeason = season ?? firstSeason;
  // Resume the most recently watched episode, else start at S1E1.
  const entries = Object.values(progress.get()).filter((p) => p.titleKey === t.key).sort((a, b) => b.updatedAt - a.updatedAt);
  const last = entries[0];
  const movieProgress = !isTv ? getProgress(t.key) : undefined;
  const inList = wl.some((x) => x.key === t.key);
  const watch = isTv ? watchHref(t.key, last?.season ?? firstSeason, last?.episode ?? 1) : watchHref(t.key);
  const nextEp: Episode | undefined = isTv ? { season: last?.season ?? firstSeason, episode: last?.episode ?? 1, title: '' } : undefined;
  const avail = useAvailability(t, nextEp);
  const fav = isFavorite('title', t.key);
  const resumeLabel = isTv
    ? last
      ? `Resume S${last.season} E${last.episode}`
      : `Watch S${firstSeason} E1`
    : movieProgress && movieProgress.position > 10 && movieProgress.position < movieProgress.duration - 30
      ? `Resume from ${Math.floor(movieProgress.position / 60)}:${String(Math.floor(movieProgress.position % 60)).padStart(2, '0')}`
      : 'Watch now';

  return (
    <div class="details">
      <section class={`detail-hero ${t.backdrop ? '' : 'no-backdrop'}`} style={t.backdrop ? { backgroundImage: `url(${t.backdrop})` } : undefined}>
        <div class="hero-shade" />
        <div class="detail-head">
          {t.poster && <img class="detail-poster" src={t.poster} alt="" width={185} height={278} />}
          <div>
            <h1>{t.title}</h1>
            {t.originalTitle && t.originalTitle !== t.title && <div class="muted">{t.originalTitle}</div>}
            <p class="hero-meta">
              {[t.year, isTv ? 'Series' : 'Film', t.runtime ? `${t.runtime} min` : null, t.rating ? `★ ${t.rating.toFixed(1)}` : null, ...(t.genres || []).slice(0, 3)].filter(Boolean).join(' · ')}
            </p>
            {t.tagline && <p class="tagline">{t.tagline}</p>}
            <div class="hero-actions">
              <WatchButton a={avail} watch={watch} label={resumeLabel} />
              <button class="btn" onClick={() => toggleWatchlist(t)} aria-pressed={inList}>
                <Icon name={inList ? 'check' : 'plus'} size={18} /> {inList ? 'In watchlist' : 'Watchlist'}
              </button>
              <button class={`btn icon-only ${fav ? 'on' : ''}`} aria-label={fav ? 'Remove from favourites' : 'Add to favourites'} aria-pressed={fav} onClick={() => toggleFavorite({ kind: 'title', id: t.key, name: t.title, subtitle: t.year ? String(t.year) : undefined, image: t.poster, data: { key: t.key, kind: t.kind, title: t.title, year: t.year, poster: t.poster, backdrop: t.backdrop, source: t.source, tmdbId: t.tmdbId, iaId: t.iaId, jellyfinId: t.jellyfinId } })}>
                <Icon name={fav ? 'heart' : 'heartline'} size={18} />
              </button>
              <DownloadButton a={avail} t={t} ep={nextEp} />
              {t.trailerYouTubeKey && (
                <a class="btn" href={`https://www.youtube.com/watch?v=${t.trailerYouTubeKey}`} target="_blank" rel="noopener noreferrer">
                  Trailer
                </a>
              )}
            </div>
          </div>
        </div>
      </section>
      <div class="page">
        {t.overview && <p class="overview">{t.overview}</p>}
        {!!t.crew?.length && <p class="muted small">{t.crew.map((c) => `${c.role}: ${c.name}`).join(' · ')}</p>}
        <Availability a={avail} ep={nextEp} />
        {isTv && <Episodes d={t} season={curSeason} onSeason={setSeason} />}
        {!!t.cast?.length && (
          <section class="row">
            <div class="row-head"><h2>Cast</h2></div>
            <div class="row-scroll">
              {t.cast.map((c) => (
                <a key={c.name} class="person" href={`#/search?q=${encodeURIComponent(c.name)}`}>
                  {c.profile ? <img src={c.profile} alt="" loading="lazy" width={80} height={80} /> : <span class="avatar">{c.name[0]}</span>}
                  <b>{c.name}</b>
                  <span class="muted small">{c.role}</span>
                </a>
              ))}
            </div>
          </section>
        )}
        <TitleRow title="More like this" items={t.related} />
      </div>
    </div>
  );
}
