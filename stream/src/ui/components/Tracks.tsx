import { useState } from 'preact/hooks';
import type { Album, Track } from '../../core/music/types';
import { favorites, isFavorite, toggleFavorite, playlists, type Playlist } from '../../core/store/state';
import { usePersisted } from '../hooks';
import { Icon } from './Icon';
import { href } from '../router';
import { downloads, startDownload, downloadsSupported } from '../../core/offline/downloads';

export async function player() {
  window.dispatchEvent(new Event('os-music'));
  return (await import('../../core/music/player')).audioPlayer;
}

export const fmtDur = (s?: number) => (!s ? '' : `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`);

export function albumHref(a: Album) {
  return href(`album/${encodeURIComponent(a.id)}`);
}

export function AlbumCard({ a }: { a: Album }) {
  return (
    <a class="card album" href={albumHref(a)}>
      <div class="poster square">{a.artwork ? <img src={a.artwork} alt="" loading="lazy" decoding="async" width={160} height={160} /> : <div class="poster-fallback">{a.title}</div>}</div>
      <div class="card-title">{a.title}</div>
      <div class="card-sub">{[a.artist, a.year].filter(Boolean).join(' · ')}</div>
    </a>
  );
}

export function StationCard({ t, list }: { t: Track; list: Track[] }) {
  return (
    <button class="card album station" onClick={async () => (await player()).playQueue(list, list.indexOf(t))}>
      <div class="poster square">{t.artwork ? <img src={t.artwork} alt="" loading="lazy" width={160} height={160} onError={(e) => ((e.target as HTMLImageElement).style.display = 'none')} /> : null}<span class="station-icon"><Icon name="radio" size={30} /></span></div>
      <div class="card-title">{t.title}</div>
      <div class="card-sub">{t.renditions[0]?.label}</div>
    </button>
  );
}

function AddToPlaylist({ t, onDone }: { t: Track; onDone: () => void }) {
  const pls = usePersisted(playlists);
  const [name, setName] = useState('');
  const add = (p: Playlist) => {
    playlists.set(p.id, { ...p, tracks: [...p.tracks.filter((x: any) => x.id !== t.id), t], updatedAt: Date.now() });
    onDone();
  };
  return (
    <div class="sheet-inline">
      {Object.values(pls).map((p) => (
        <button key={p.id} class="opt" onClick={() => add(p)}>
          {p.name} <span class="muted small">{p.tracks.length}</span>
        </button>
      ))}
      <form
        class="field-row"
        onSubmit={(e) => {
          e.preventDefault();
          if (!name.trim()) return;
          const p: Playlist = { id: `pl${Date.now().toString(36)}`, name: name.trim(), tracks: [], updatedAt: Date.now() };
          add(p);
        }}
      >
        <input placeholder="New playlist name" value={name} onInput={(e) => setName((e.target as HTMLInputElement).value)} />
        <button class="btn small">Create</button>
      </form>
    </div>
  );
}

export function TrackRow({ t, list, index, showArt }: { t: Track; list: Track[]; index: number; showArt?: boolean }) {
  usePersisted(favorites);
  const dl = usePersisted(downloads);
  const [menu, setMenu] = useState<null | 'menu' | 'playlist'>(null);
  const fav = isFavorite('track', t.id);
  const d = dl[`audio:${t.id}`];
  return (
    <li class="track">
      <button class="track-main" onClick={async () => (await player()).playQueue(list, index)}>
        {showArt ? t.artwork ? <img src={t.artwork} alt="" width={40} height={40} loading="lazy" /> : <span class="mini-art"><Icon name="music" size={18} /></span> : <span class="track-no">{index + 1}</span>}
        <span class="track-text">
          <b>{t.title}</b>
          <span class="muted small">{[t.artist, t.live ? 'Live' : fmtDur(t.durationSec), d?.state === 'done' ? 'Downloaded' : null].filter(Boolean).join(' · ')}</span>
        </span>
      </button>
      <button class={`icon-btn ${fav ? 'on' : ''}`} aria-label={fav ? 'Remove from favourites' : 'Favourite'} onClick={() => toggleFavorite({ kind: t.live ? 'station' : 'track', id: t.id, name: t.title, subtitle: t.artist, image: t.artwork, data: t })}>
        <Icon name={fav ? 'heart' : 'heartline'} size={20} />
      </button>
      <button class="icon-btn" aria-label="More" onClick={() => setMenu(menu ? null : 'menu')}>
        <Icon name="more" size={20} />
      </button>
      {menu === 'menu' && (
        <div class="sheet-inline">
          <button class="opt" onClick={async () => { (await player()).enqueue(t, true); setMenu(null); }}>Play next</button>
          <button class="opt" onClick={async () => { (await player()).enqueue(t); setMenu(null); }}>Add to queue</button>
          {!t.live && <button class="opt" onClick={() => setMenu('playlist')}>Add to playlist…</button>}
          {!t.live && downloadsSupported() && !d && (
            <button
              class="opt"
              onClick={() => {
                const r = t.renditions[0];
                startDownload({ id: `audio:${t.id}`, url: t.download || r.url, headers: r.headers, kind: 'audio', title: t.title, subtitle: t.artist, image: t.artwork, mime: t.download ? 'audio/mpeg' : r.mime, ref: t, permission: t.license }).catch(() => {});
                setMenu(null);
              }}
            >
              Download for offline
            </button>
          )}
          {t.albumId && <a class="opt" href={href(`album/${encodeURIComponent(t.albumId)}`)}>Go to album</a>}
        </div>
      )}
      {menu === 'playlist' && <AddToPlaylist t={t} onDone={() => setMenu(null)} />}
    </li>
  );
}

export function TrackList({ tracks, showArt }: { tracks: Track[]; showArt?: boolean }) {
  return (
    <ol class="tracks">
      {tracks.map((t, i) => (
        <TrackRow key={t.id} t={t} list={tracks} index={i} showArt={showArt} />
      ))}
    </ol>
  );
}
