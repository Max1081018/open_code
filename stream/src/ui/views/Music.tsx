import { useState } from 'preact/hooks';
import { iaMusicSearch, jellyfinMusicSearch, radioSearch, directTrack, isAudioUrl, commonsMusicSearch, jamendoSearch } from '../../core/music/providers';
import { settings } from '../../core/store/state';
import { mbSearch } from '../../core/music/musicbrainz';
import { favorites, played, playlists } from '../../core/store/state';
import { jellyfinProvider } from '../../core/providers/jellyfin';
import { activeProfile } from '../../core/quality';
import { useAsync, useDebounced, usePersisted } from '../hooks';
import { Row, Spinner, Empty } from '../components/Cards';
import { AlbumCard, StationCard, TrackList, player } from '../components/Tracks';
import { Icon } from '../components/Icon';
import { href, go } from '../router';
import type { Track } from '../../core/music/types';

const TABS = [
  { id: 'discover', label: 'Discover' },
  { id: 'radio', label: 'Radio' },
  { id: 'favorites', label: 'Favourites' },
  { id: 'playlists', label: 'Playlists' },
  { id: 'recent', label: 'Recent' },
];

const GENRES = ['jazz', 'classical', 'rock', 'electronic', 'blues', 'folk', 'ambient', 'hip hop'];
const RADIO_TAGS = ['news', 'jazz', 'classical', 'pop', 'rock', 'lofi', 'talk', 'ambient'];

function Discover() {
  const p = activeProfile();
  const live = useAsync((s) => iaMusicSearch('', { rows: 18, signal: s, extra: 'mediatype:(etree)' }), []);
  const net = useAsync((s) => iaMusicSearch('', { rows: 18, signal: s, extra: 'collection:(netlabels)' }), []);
  const records = useAsync((s) => iaMusicSearch('', { rows: 18, signal: s, extra: 'collection:(georgeblood)' }), []);
  const radio = useAsync((s) => radioSearch({ limit: 18, signal: s, profile: p }), []);
  const jf = useAsync((s) => (jellyfinProvider.isConfigured() ? jellyfinMusicSearch('', s) : Promise.resolve([])), []);
  const jam = useAsync((s) => (settings.get().jamendoClientId ? jamendoSearch('', s).catch(() => []) : Promise.resolve([])), []);
  return (
    <>
      <div class="chips">
        {GENRES.map((g) => (
          <a key={g} class="chip" href={href('music/search', { q: g })}>{g}</a>
        ))}
      </div>
      {!!jf.data?.length && (
        <section class="row">
          <div class="row-head"><h2>From your Jellyfin library</h2></div>
          <TrackList tracks={jf.data.slice(0, 8)} showArt />
        </section>
      )}
      {!!jam.data?.length && (
        <section class="row">
          <div class="row-head"><h2>Popular on Jamendo this week</h2></div>
          <TrackList tracks={jam.data.slice(0, 8)} showArt />
        </section>
      )}
      <AlbumRow title="Live concerts" r={live} />
      <AlbumRow title="Netlabel releases (Creative Commons)" r={net} />
      {radio.data && !!radio.data.length && (
        <Row title="Popular radio" action={<a class="link" href="#/music/radio">More</a>}>
          {radio.data.map((t) => <StationCard key={t.id} t={t} list={radio.data!} />)}
        </Row>
      )}
      <AlbumRow title="78 rpm records" r={records} />
    </>
  );
}

function AlbumRow({ title, r }: { title: string; r: { data?: any[]; loading: boolean; error?: string } }) {
  if (r.error) return <Row title={title}><div class="muted pad">Couldn't load: {r.error}</div></Row>;
  if (!r.data) return <Row title={title}>{Array.from({ length: 6 }, (_, i) => <div key={i} class="card album skeleton"><div class="poster square" /></div>)}</Row>;
  if (!r.data.length) return null;
  return <Row title={title}>{r.data.map((a) => <AlbumCard key={a.id} a={a} />)}</Row>;
}

function Radio() {
  const [tag, setTag] = useState('news');
  const r = useAsync((s) => radioSearch({ tag, limit: 40, signal: s, profile: activeProfile() }), [tag]);
  return (
    <>
      <div class="chips">
        {RADIO_TAGS.map((t) => (
          <button key={t} class={t === tag ? 'chip active' : 'chip'} onClick={() => setTag(t)}>{t}</button>
        ))}
      </div>
      <p class="muted small">Stations' own public streams via the Radio Browser directory. Secure (HTTPS) streams only{activeProfile().saveData ? '; low-bitrate stations preferred for your data profile' : ''}.</p>
      {r.loading && <Spinner />}
      {r.error && <Empty title="Radio directory unavailable">{r.error}</Empty>}
      {r.data && <TrackList tracks={r.data} showArt />}
    </>
  );
}

function MusicSearch({ q }: { q: string }) {
  const [text, setText] = useState(q);
  const d = useDebounced(text.trim(), 350);
  const url = isAudioUrl(d) ? d : '';
  const albums = useAsync((s) => (d.length > 1 && !url ? iaMusicSearch(d, { rows: 18, signal: s }) : Promise.resolve([])), [d]);
  const jf = useAsync((s) => (d.length > 1 && !url && jellyfinProvider.isConfigured() ? jellyfinMusicSearch(d, s) : Promise.resolve([])), [d]);
  const radio = useAsync((s) => (d.length > 1 && !url ? radioSearch({ name: d, limit: 12, signal: s, profile: activeProfile() }) : Promise.resolve([])), [d]);
  const meta = useAsync((s) => (d.length > 2 && !url ? mbSearch(d, s) : Promise.resolve([])), [d]);
  const commons = useAsync((s) => (d.length > 2 && !url ? commonsMusicSearch(d, s).catch(() => []) : Promise.resolve([])), [d]);
  const jamendo = useAsync((s) => (d.length > 1 && !url && settings.get().jamendoClientId ? jamendoSearch(d, s) : Promise.resolve([])), [d]);
  return (
    <>
      <form class="searchbar" onSubmit={(e) => e.preventDefault()}>
        <Icon name="search" />
        <input type="search" placeholder="Artists, albums, songs, genres — or an audio URL" value={text} onInput={(e) => setText((e.target as HTMLInputElement).value)} aria-label="Search music" />
      </form>
      {url && (
        <button class="url-card" onClick={async () => (await player()).playQueue([directTrack(url)], 0)}>
          <Icon name="play" />
          <div><b>Play this audio link</b><div class="muted small">{url}</div></div>
        </button>
      )}
      {!!jf.data?.length && <section class="row"><div class="row-head"><h2>Your library</h2></div><TrackList tracks={jf.data} showArt /></section>}
      {!!albums.data?.length && <Row title="Playable albums & concerts">{albums.data.map((a) => <AlbumCard key={a.id} a={a} />)}</Row>}
      {!!jamendo.data?.length && <section class="row"><div class="row-head"><h2>Jamendo (Creative Commons)</h2></div><TrackList tracks={jamendo.data.slice(0, 12)} showArt /></section>}
      {!!commons.data?.length && <section class="row"><div class="row-head"><h2>Wikimedia Commons recordings</h2></div><TrackList tracks={commons.data.slice(0, 10)} /></section>}
      {!!radio.data?.length && <Row title="Radio stations">{radio.data.map((t) => <StationCard key={t.id} t={t} list={radio.data!} />)}</Row>}
      {(meta.data?.length || meta.error) && d.length > 2 ? (
        <section class="row">
          <div class="row-head"><h2>Music information</h2><span class="muted small">MusicBrainz · not playable by itself</span></div>
          {meta.error && <p class="muted small">{meta.error}</p>}
          <ul class="meta-list">
            {meta.data?.slice(0, 12).map((m) => (
              <li key={`${m.kind}:${m.id}`}>
                {m.artwork ? <img src={m.artwork} alt="" width={44} height={44} loading="lazy" onError={(e) => ((e.target as HTMLImageElement).style.visibility = 'hidden')} /> : <span class="mini-art"><Icon name={m.kind === 'artist' ? 'user' : 'music'} size={18} /></span>}
                <span class="track-text">
                  <b>{m.name}</b>
                  <span class="muted small">{[m.kind === 'album' ? 'Album' : m.kind === 'song' ? 'Song' : 'Artist', m.artist, m.year].filter(Boolean).join(' · ')}</span>
                </span>
                <button class="btn small" onClick={() => setText(m.kind === 'artist' ? m.name : `${m.artist ? `${m.artist.split(',')[0]} ` : ''}${m.name}`)}>Find playable</button>
              </li>
            ))}
          </ul>
        </section>
      ) : null}
      {d.length > 1 && !url && !albums.loading && !jf.loading && !radio.loading && !albums.data?.length && !jf.data?.length && !radio.data?.length && (
        <Empty title="No playable music found">Playable results come from your Jellyfin library, the Internet Archive's free collections and public radio. Commercial releases usually aren't available there.</Empty>
      )}
      {(albums.loading || radio.loading) && d.length > 1 && <Spinner />}
    </>
  );
}

function Favourites() {
  const f = usePersisted(favorites);
  const tracks = Object.values(f)
    .filter((x) => x.kind === 'track' || x.kind === 'station')
    .sort((a, b) => b.addedAt - a.addedAt)
    .map((x) => x.data as Track);
  if (!tracks.length) return <Empty title="No favourite songs yet">Tap the heart on any track or station.</Empty>;
  return <TrackList tracks={tracks} showArt />;
}

function Playlists() {
  const pls = usePersisted(playlists);
  const [open, setOpen] = useState<string | null>(null);
  const list = Object.values(pls).sort((a, b) => b.updatedAt - a.updatedAt);
  if (!list.length) return <Empty title="No playlists yet">Use “Add to playlist…” in any track's menu.</Empty>;
  const cur = open ? pls[open] : null;
  if (cur) {
    const tracks = cur.tracks as Track[];
    const save = (t: Track[]) => playlists.set(cur.id, { ...cur, tracks: t, updatedAt: Date.now() });
    return (
      <>
        <div class="row-head"><button class="link" onClick={() => setOpen(null)}>‹ Playlists</button></div>
        <h2>{cur.name}</h2>
        <div class="hero-actions">
          <button class="btn primary" disabled={!tracks.length} onClick={async () => (await player()).playQueue(tracks, 0)}><Icon name="play" size={18} /> Play</button>
          <button class="btn" disabled={!tracks.length} onClick={async () => { const p = await player(); p.setShuffle(true); p.playQueue(tracks, Math.floor(Math.random() * tracks.length)); }}><Icon name="shuffle" size={18} /> Shuffle</button>
          <button class="btn" onClick={() => { playlists.delete(cur.id); setOpen(null); }}><Icon name="trash" size={18} /> Delete</button>
        </div>
        <ol class="tracks">
          {tracks.map((t, i) => (
            <li class="track" key={t.id}>
              <button class="track-main" onClick={async () => (await player()).playQueue(tracks, i)}>
                <span class="track-no">{i + 1}</span>
                <span class="track-text"><b>{t.title}</b><span class="muted small">{t.artist}</span></span>
              </button>
              <button class="icon-btn" aria-label="Move up" disabled={i === 0} onClick={() => { const n = [...tracks]; [n[i - 1], n[i]] = [n[i], n[i - 1]]; save(n); }}><Icon name="up" size={18} /></button>
              <button class="icon-btn" aria-label="Move down" disabled={i === tracks.length - 1} onClick={() => { const n = [...tracks]; [n[i + 1], n[i]] = [n[i], n[i + 1]]; save(n); }}><Icon name="down" size={18} /></button>
              <button class="icon-btn" aria-label="Remove" onClick={() => save(tracks.filter((_, j) => j !== i))}><Icon name="close" size={18} /></button>
            </li>
          ))}
        </ol>
      </>
    );
  }
  return (
    <ul class="meta-list">
      {list.map((p) => (
        <li key={p.id}>
          <span class="mini-art"><Icon name="queue" size={18} /></span>
          <button class="track-text" onClick={() => setOpen(p.id)}><b>{p.name}</b><span class="muted small">{p.tracks.length} tracks</span></button>
          <button class="icon-btn" aria-label="Play" onClick={async () => (await player()).playQueue(p.tracks as Track[], 0)}><Icon name="play" size={18} /></button>
        </li>
      ))}
    </ul>
  );
}

function Recent() {
  const r = usePersisted(played);
  const tracks = Object.values(r).sort((a, b) => b.at - a.at).map((x) => x.track as Track);
  if (!tracks.length) return <Empty title="Nothing played yet" />;
  return <TrackList tracks={tracks.slice(0, 60)} showArt />;
}

export function Music({ tab, q }: { tab: string; q: string }) {
  return (
    <div class="page">
      <div class="page-head">
        <h1>Music</h1>
        <button class="icon-btn" aria-label="Search music" onClick={() => go('music/search')}><Icon name="search" /></button>
      </div>
      <div class="tabs">
        {TABS.map((t) => (
          <a key={t.id} class={t.id === tab ? 'active' : ''} href={href(`music/${t.id}`)}>{t.label}</a>
        ))}
      </div>
      {tab === 'discover' && <Discover />}
      {tab === 'radio' && <Radio />}
      {tab === 'search' && <MusicSearch q={q} />}
      {tab === 'favorites' && <Favourites />}
      {tab === 'playlists' && <Playlists />}
      {tab === 'recent' && <Recent />}
    </div>
  );
}
