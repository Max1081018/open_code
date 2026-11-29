import { iaMusicSearch, radioSearch, jellyfinMusicSearch } from '../../core/music/providers';
import { jellyfinProvider } from '../../core/providers/jellyfin';
import { activeProfile } from '../../core/quality';
import { useAsync } from '../hooks';
import { Row } from '../components/Cards';
import { AlbumCard, StationCard, TrackList } from '../components/Tracks';
import { href } from '../router';

/** Music section of the global search (lazy: only loads once you search). */
export function SearchMusic({ q }: { q: string }) {
  const albums = useAsync((s) => (q.length > 1 ? iaMusicSearch(q, { rows: 12, signal: s }) : Promise.resolve([])), [q]);
  const jf = useAsync((s) => (q.length > 1 && jellyfinProvider.isConfigured() ? jellyfinMusicSearch(q, s) : Promise.resolve([])), [q]);
  const radio = useAsync((s) => (q.length > 2 ? radioSearch({ name: q, limit: 8, signal: s, profile: activeProfile() }) : Promise.resolve([])), [q]);
  if (!albums.data?.length && !jf.data?.length && !radio.data?.length) return null;
  return (
    <>
      <div class="row-head section-divider">
        <h2>Music</h2>
        <a class="link" href={href('music/search', { q })}>All music results</a>
      </div>
      {!!jf.data?.length && <TrackList tracks={jf.data.slice(0, 5)} showArt />}
      {!!albums.data?.length && <Row title="Albums & concerts">{albums.data.map((a) => <AlbumCard key={a.id} a={a} />)}</Row>}
      {!!radio.data?.length && <Row title="Radio">{radio.data.map((t) => <StationCard key={t.id} t={t} list={radio.data!} />)}</Row>}
    </>
  );
}
