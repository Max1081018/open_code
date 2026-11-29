import { iaAlbum, jellyfinAlbum } from '../../core/music/providers';
import { useAsync } from '../hooks';
import { Spinner, Empty } from '../components/Cards';
import { TrackList, player, fmtDur } from '../components/Tracks';
import { Icon } from '../components/Icon';

export function AlbumView({ id }: { id: string }) {
  const a = useAsync((s) => (id.startsWith('jf:') ? jellyfinAlbum(id.slice(3), s) : iaAlbum(id.replace(/^ia:/, ''), s)), [id]);
  if (a.loading && !a.data) return <Spinner label="Loading album" />;
  if (a.error || !a.data) return <Empty title="Couldn't load this album">{a.error}</Empty>;
  const al = a.data;
  const tracks = al.tracks || [];
  const total = tracks.reduce((s, t) => s + (t.durationSec || 0), 0);
  return (
    <div class="page album-page">
      <div class="album-head">
        {al.artwork && <img class="album-art" src={al.artwork} alt="" width={200} height={200} />}
        <div>
          <div class="eyebrow">{al.provider === 'jellyfin' ? 'Your library' : 'Internet Archive'}</div>
          <h1>{al.title}</h1>
          <p class="hero-meta">{[al.artist, al.year, `${tracks.length} tracks`, total ? fmtDur(total) : null].filter(Boolean).join(' · ')}</p>
          <div class="hero-actions">
            <button class="btn primary" disabled={!tracks.length} onClick={async () => (await player()).playQueue(tracks, 0)}><Icon name="play" size={18} /> Play</button>
            <button class="btn" disabled={!tracks.length} onClick={async () => { const p = await player(); p.setShuffle(true); p.playQueue(tracks, Math.floor(Math.random() * tracks.length)); }}><Icon name="shuffle" size={18} /> Shuffle</button>
          </div>
        </div>
      </div>
      {tracks.length ? <TrackList tracks={tracks} /> : <Empty title="No playable audio in this item">Its files are in formats this device can't play.</Empty>}
      {al.description && <p class="muted small overview">{al.description}</p>}
      {al.license && <p class="muted small">Licence: <a class="link" href={al.license} target="_blank" rel="noopener noreferrer">{al.license}</a></p>}
    </div>
  );
}
