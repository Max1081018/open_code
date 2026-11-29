import { useEffect, useState } from 'preact/hooks';
import { allServers, SERVER_LABEL, type MediaServer } from '../../core/servers/servers';
import { mbBrowse } from '../../core/providers/jellyfin';
import { plexBrowse } from '../../core/providers/plex';
import { jellyfinMusicSearch } from '../../core/music/providers';
import { importServerResume } from '../../core/servers/serverSync';
import { servers } from '../../core/store/state';
import { useAsync, usePersisted } from '../hooks';
import { Grid, Spinner, Empty } from '../components/Cards';
import { TrackList } from '../components/Tracks';
import { href } from '../router';
import type { Title } from '../../core/types';
import type { Track } from '../../core/music/types';

const TYPES = [
  { id: 'Movie', label: 'Movies' },
  { id: 'Series', label: 'Shows' },
  { id: 'music', label: 'Music' },
];

function ServerShelf({ s, type }: { s: MediaServer; type: string }) {
  const r = useAsync<{ titles: Title[]; tracks: Track[] }>(
    (sig) =>
      type === 'music'
        ? jellyfinMusicSearch('', sig).then((t) => ({ tracks: t.filter((x) => x.id.includes(`${s.id}/`)), titles: [] as Title[] }))
        : s.kind === 'plex'
          ? plexBrowse(s, sig, 60).then((t) => ({ titles: t.filter((x) => (type === 'Series' ? x.kind === 'tv' : x.kind === 'movie')), tracks: [] as Track[] }))
          : mbBrowse(s, { types: type, limit: 60, sort: 'SortName', signal: sig }).then((t) => ({ titles: t, tracks: [] as Track[] })),
    [s.id, type],
  );
  if (r.loading && !r.data) return <Spinner />;
  if (r.error) return <Empty title={`Couldn't reach ${s.name}`}>{r.error}</Empty>;
  if (type === 'music') return r.data?.tracks.length ? <TrackList tracks={r.data.tracks} showArt /> : <Empty title="No music on this server" />;
  return r.data?.titles.length ? <Grid items={r.data.titles} /> : <Empty title="Nothing here yet" />;
}

export function ServerLibrary({ serverId }: { serverId?: string }) {
  usePersisted(servers);
  const list = allServers();
  const [type, setType] = useState('Movie');
  const [imported, setImported] = useState<number | null>(null);
  const s = list.find((x) => x.id === serverId) || list[0];
  useEffect(() => {
    // Bring in resume points from the server (watched on another app/TV).
    importServerResume().then(setImported, () => {});
  }, []);
  if (!list.length)
    return (
      <Empty title="No personal server connected">
        Connect Jellyfin, Emby or Plex in <a class="link" href="#/sources">Sources</a> to browse and play your own library here. Optional — everything else works without one.
      </Empty>
    );
  return (
    <>
      <div class="chips">
        {list.map((x) => (
          <a key={x.id} class={x.id === s.id ? 'chip active' : 'chip'} href={href('library/servers', { server: x.id })}>{x.name} · {SERVER_LABEL[x.kind]}</a>
        ))}
      </div>
      <div class="chips">
        {TYPES.map((t) => (
          <button key={t.id} class={t.id === type ? 'chip active' : 'chip'} onClick={() => setType(t.id)}>{t.label}</button>
        ))}
      </div>
      {imported ? <p class="muted small">Imported {imported} resume point{imported === 1 ? '' : 's'} from your server into Continue watching.</p> : null}
      <ServerShelf key={`${s.id}:${type}`} s={s} type={type} />
    </>
  );
}
