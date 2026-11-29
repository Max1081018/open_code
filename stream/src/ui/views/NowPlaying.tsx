import { useEffect, useState } from 'preact/hooks';
import type { PlayerState } from '../../core/music/player';
import { isFavorite, toggleFavorite, favorites } from '../../core/store/state';
import { usePersisted } from '../hooks';
import { Icon } from '../components/Icon';
import { Spinner } from '../components/Cards';
import { fmtDur, player } from '../components/Tracks';

const SPEEDS = [0.75, 1, 1.25, 1.5, 2];

export function NowPlaying() {
  const [p, setP] = useState<Awaited<ReturnType<typeof player>> | null>(null);
  const [st, setSt] = useState<PlayerState | null>(null);
  const [showQueue, setShowQueue] = useState(false);
  usePersisted(favorites);
  useEffect(() => void player().then(setP), []);
  useEffect(() => (p ? p.subscribe(setSt) : undefined), [p]);
  if (!p || !st) return <Spinner />;
  const t = p.current;
  if (!t)
    return (
      <div class="page"><button class="icon-btn" onClick={() => history.back()} aria-label="Back"><Icon name="down" /></button><p class="muted">Nothing is playing.</p></div>
    );
  const fav = isFavorite(t.live ? 'station' : 'track', t.id);
  const nextRepeat = st.repeat === 'off' ? 'all' : st.repeat === 'all' ? 'one' : 'off';
  const queue = p.upcoming();
  return (
    <div class="nowplaying">
      <div class="np-top">
        <button class="icon-btn" onClick={() => history.back()} aria-label="Close"><Icon name="down" /></button>
        <span class="muted small">{t.album || (t.live ? 'Live radio' : 'Now playing')}</span>
        <button class={`icon-btn ${showQueue ? 'on' : ''}`} onClick={() => setShowQueue(!showQueue)} aria-label="Queue"><Icon name="queue" /></button>
      </div>
      {showQueue ? (
        <ol class="tracks np-queue">
          {queue.map((q, i) => (
            <li key={`${q.id}-${i}`} class={`track ${i === st.index ? 'current' : ''}`}>
              <button class="track-main" onClick={() => p.jump(i)}>
                <span class="track-no">{i === st.index ? '▶' : i + 1}</span>
                <span class="track-text"><b>{q.title}</b><span class="muted small">{q.artist}</span></span>
              </button>
              <button class="icon-btn" aria-label="Move up" disabled={i === 0} onClick={() => p.move(i, -1)}><Icon name="up" size={18} /></button>
              <button class="icon-btn" aria-label="Move down" disabled={i === queue.length - 1} onClick={() => p.move(i, 1)}><Icon name="down" size={18} /></button>
              <button class="icon-btn" aria-label="Remove" disabled={i === st.index} onClick={() => p.removeAt(i)}><Icon name="close" size={18} /></button>
            </li>
          ))}
        </ol>
      ) : (
        <div class="np-art">{t.artwork ? <img src={t.artwork} alt="" /> : <Icon name={t.live ? 'radio' : 'music'} size={96} />}</div>
      )}
      <div class="np-meta">
        <div>
          <h1>{t.title}</h1>
          <p class="muted">{t.artist}</p>
        </div>
        <button class={`icon-btn ${fav ? 'on' : ''}`} aria-label="Favourite" onClick={() => toggleFavorite({ kind: t.live ? 'station' : 'track', id: t.id, name: t.title, subtitle: t.artist, image: t.artwork, data: t })}>
          <Icon name={fav ? 'heart' : 'heartline'} />
        </button>
      </div>
      {!t.live ? (
        <div class="seek np-seek">
          <input type="range" min={0} max={st.duration || 0} step={0.5} value={st.position} onInput={(e) => p.seek(+(e.target as HTMLInputElement).value)} aria-label="Seek" style={{ '--pct': `${st.duration ? (st.position / st.duration) * 100 : 0}%` } as any} />
        </div>
      ) : (
        <div class="live-badge">● LIVE</div>
      )}
      {!t.live && <div class="np-times muted small"><span>{fmtDur(st.position) || '0:00'}</span><span>{fmtDur(st.duration)}</span></div>}
      <div class="np-controls">
        <button class={`icon-btn ${st.shuffle ? 'on' : ''}`} onClick={() => p.setShuffle(!st.shuffle)} aria-label="Shuffle" aria-pressed={st.shuffle}><Icon name="shuffle" /></button>
        <button class="icon-btn lg" onClick={() => p.prev()} aria-label="Previous"><Icon name="prev" size={28} /></button>
        <button class="icon-btn xl np-play" onClick={() => p.toggle()} aria-label={st.playing ? 'Pause' : 'Play'}>{st.buffering ? <span class="spinner" /> : <Icon name={st.playing ? 'pause' : 'play'} size={36} />}</button>
        <button class="icon-btn lg" onClick={() => p.next()} aria-label="Next"><Icon name="next" size={28} /></button>
        <button class={`icon-btn ${st.repeat !== 'off' ? 'on' : ''}`} onClick={() => p.setRepeat(nextRepeat)} aria-label={`Repeat: ${st.repeat}`}><Icon name={st.repeat === 'one' ? 'repeat1' : 'repeat'} /></button>
      </div>
      <div class="np-foot">
        {!t.live && (
          <div class="chips">
            {SPEEDS.map((s) => <button key={s} class={st.speed === s ? 'chip active' : 'chip'} onClick={() => p.setSpeed(s)}>{s}×</button>)}
          </div>
        )}
        <p class="muted small">{st.error || [st.rendition, t.license ? 'Openly licensed' : null].filter(Boolean).join(' · ')}</p>
      </div>
    </div>
  );
}
