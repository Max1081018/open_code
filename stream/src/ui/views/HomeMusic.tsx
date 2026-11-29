import { iaMusicSearch } from '../../core/music/providers';
import { useAsync } from '../hooks';
import { Row } from '../components/Cards';
import { AlbumCard } from '../components/Tracks';

export function HomeMusic() {
  const r = useAsync((s) => iaMusicSearch('', { rows: 14, signal: s, extra: 'mediatype:(etree)' }), []);
  if (!r.data?.length) return null;
  return (
    <Row title="Music: live concerts" action={<a class="link" href="#/music">More music</a>}>
      {r.data.map((a) => <AlbumCard key={a.id} a={a} />)}
    </Row>
  );
}
