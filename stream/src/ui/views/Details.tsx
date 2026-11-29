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
import type { Episode, TitleDetails } from '../../core/types';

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
  const id = videoDownloadId(t.key, ep?.season, ep?.episode);
  const e = dl[id];
  if (!downloadsSupported()) return null;
  if (e)
    return (
      <a class="btn" href="#/library/downloads">
        <Icon name="download" size={18} /> {e.state === 'done' ? 'Downloaded' : e.state === 'error' ? 'Download failed' : `${e.total ? Math.round((e.bytes / e.total) * 100) : 0}%`}
      </a>
    );
  // Only whole files can be saved (not adaptive streams), and only verified ones.
  const file = a.st?.sources.find((s) => s.status === 'ok' && s.candidate.protocol === 'progressive' && s.candidate.providerId !== 'offline');
  if (!file) return null;
  const c = file.candidate.variants?.[0] && settings.get().qualityProfile !== 'max' ? { ...file.candidate, ...file.candidate.variants[0], id: file.candidate.id } : file.candidate;
  return (
    <button
      class="btn"
      title={`Save ${c.label} for offline viewing`}
      onClick={() =>
        startDownload({ id, url: c.url, headers: c.headers, kind: 'video', title: t.title, subtitle: ep ? `S${ep.season} E${ep.episode}` : undefined, image: t.poster, mime: c.mimeType, ref: { key: t.key, season: ep?.season, episode: ep?.episode } }).catch(() => {})
      }
    >
      <Icon name="download" size={18} /> Download{c.sizeBytes ? ` (${Math.round(c.sizeBytes / 1e6)} MB)` : ''}
    </button>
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
