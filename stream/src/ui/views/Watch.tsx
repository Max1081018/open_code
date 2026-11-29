import { useMemo } from 'preact/hooks';
import { getDetails, getEpisodes, contentRef } from '../../core/metadata/catalog';
import { playbackKey, resumePosition, saveProgress } from '../../core/store/state';
import { useAsync } from '../hooks';
import { Spinner, Empty } from '../components/Cards';
import { Player } from '../player/Player';
import { go, titleHref } from '../router';
import { getSession } from '../sessionCache';
import type { ContentRef, Episode, Title, TitleDetails } from '../../core/types';

interface Props {
  titleKey?: string;
  season?: number;
  episode?: number;
  url?: string;
}

function back(fallback: string) {
  if (history.length > 1) history.back();
  else location.hash = fallback;
}

function UrlPlayer({ url }: { url: string }) {
  const ref: ContentRef = useMemo(() => ({ kind: 'movie', title: url, url }), [url]);
  const session = useMemo(() => getSession(ref, true), [ref]);
  const name = decodeURIComponent(url.split(/[?#]/)[0].split('/').pop() || 'Direct link');
  const t: Title = { key: `url:${url}`, kind: 'movie', title: name, source: 'tmdb' };
  const key = `url:${url}`;
  return (
    <Player
      session={session}
      title={name}
      subtitle={new URL(url).host}
      startAt={resumePosition(key)}
      onBack={() => back('#/search')}
      onProgress={(position, duration) => saveProgress({ key, titleKey: key, title: t, ref, position, duration })}
    />
  );
}

/** Episode list spanning the current season and the first episode of the next. */
async function loadEpisodeContext(d: TitleDetails, season: number, signal: AbortSignal) {
  const eps = await getEpisodes(d, season, signal);
  let nextSeasonFirst: Episode | undefined;
  const seasons = (d.seasons || []).map((s) => s.season).filter((s) => s > 0).sort((a, b) => a - b);
  const after = seasons.find((s) => s > season);
  if (after != null) {
    const n = await getEpisodes(d, after, signal).catch(() => []);
    nextSeasonFirst = n[0];
  }
  let prevSeasonLast: Episode | undefined;
  const before = [...seasons].reverse().find((s) => s < season);
  if (before != null) {
    const p = await getEpisodes(d, before, signal).catch(() => []);
    prevSeasonLast = p[p.length - 1];
  }
  return { eps, nextSeasonFirst, prevSeasonLast };
}

function TitlePlayer({ titleKey, season, episode }: Required<Pick<Props, 'titleKey'>> & Props) {
  const d = useAsync((s) => getDetails(titleKey, s), [titleKey]);
  const isTv = d.data?.kind === 'tv';
  const ctx = useAsync(
    (s) => (d.data && isTv ? loadEpisodeContext(d.data, season ?? 1, s) : Promise.resolve(null)),
    [d.data?.key, season],
  );
  if (d.error) return <Empty title="Couldn't load this title">{d.error}</Empty>;
  if (!d.data || (isTv && !ctx.data && !ctx.error)) return <div class="player"><Spinner label="Preparing…" /></div>;
  const t = d.data;
  const eps = ctx.data?.eps || [];
  const idx = eps.findIndex((e) => e.episode === episode);
  const ep: Episode | undefined = isTv ? eps[idx] ?? { season: season ?? 1, episode: episode ?? 1, title: '' } : undefined;
  const nextEp = isTv ? (idx >= 0 && idx < eps.length - 1 ? eps[idx + 1] : ctx.data?.nextSeasonFirst) : undefined;
  const prevEp = isTv ? (idx > 0 ? eps[idx - 1] : ctx.data?.prevSeasonLast) : undefined;
  const aired = (e?: Episode) => !!e && (!e.airDate || new Date(e.airDate) <= new Date());
  return (
    <PlayerFor
      key={`${t.key}:${ep?.season}:${ep?.episode}`}
      t={t}
      ep={ep}
      next={aired(nextEp) ? nextEp : undefined}
      prev={prevEp}
    />
  );
}

function PlayerFor({ t, ep, next, prev }: { t: TitleDetails; ep?: Episode; next?: Episode; prev?: Episode }) {
  const ref = useMemo(() => contentRef(t, ep), [t.key, ep?.season, ep?.episode]);
  const session = useMemo(() => getSession(ref), [ref]);
  const key = playbackKey(t.key, ep?.season, ep?.episode);
  const goEp = (e: Episode) => go(`watch/${encodeURIComponent(t.key)}`, { s: e.season, e: e.episode }, true);
  const label = (e: Episode) => `S${e.season} E${e.episode}${e.title ? ` · ${e.title}` : ''}`;
  const snapshot: Title = { key: t.key, kind: t.kind, title: t.title, year: t.year, poster: t.poster, backdrop: t.backdrop, source: t.source, tmdbId: t.tmdbId, iaId: t.iaId, jellyfinId: t.jellyfinId };
  return (
    <Player
      session={session}
      title={t.title}
      subtitle={ep ? label(ep) : t.year ? String(t.year) : undefined}
      startAt={resumePosition(key)}
      onBack={() => back(titleHref(t.key))}
      onProgress={(position, duration) =>
        saveProgress({ key, titleKey: t.key, title: snapshot, ref, position, duration, season: ep?.season, episode: ep?.episode, episodeTitle: ep?.title })
      }
      // Resolve and verify the next episode's sources while this one finishes.
      onNearEnd={() => next && getSession(contentRef(t, next))}
      onEnded={() => undefined}
      next={next ? { label: label(next), go: () => goEp(next) } : undefined}
      prev={prev ? { label: label(prev), go: () => goEp(prev) } : undefined}
    />
  );
}

export function Watch(p: Props) {
  if (p.url) return <UrlPlayer url={p.url} />;
  if (!p.titleKey) return <Empty title="Nothing to play" />;
  return <TitlePlayer titleKey={p.titleKey} season={p.season} episode={p.episode} />;
}
