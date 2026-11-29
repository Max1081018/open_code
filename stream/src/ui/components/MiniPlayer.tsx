import { useEffect, useState } from 'preact/hooks';
import { readJson } from '../../core/store/kv';
import { Icon } from './Icon';
import type { PlayerState } from '../../core/music/player';

type Mod = typeof import('../../core/music/player');

/**
 * Persistent mini player above the tab bar. The music engine is only downloaded
 * once music has been played (now or in a previous session).
 */
export function MiniPlayer() {
  const [mod, setMod] = useState<Mod | null>(null);
  const [st, setSt] = useState<PlayerState | null>(null);
  useEffect(() => {
    const load = () => import('../../core/music/player').then(setMod);
    if (readJson<{ queue?: unknown[] } | null>('os.music.session', null)?.queue?.length) load();
    window.addEventListener('os-music', load);
    return () => window.removeEventListener('os-music', load);
  }, []);
  useEffect(() => (mod ? mod.audioPlayer.subscribe(setSt) : undefined), [mod]);
  const p = mod?.audioPlayer;
  const t = p?.current;
  if (!p || !st || !t) return null;
  const pct = st.duration ? (st.position / st.duration) * 100 : 0;
  return (
    <div class="mini" role="region" aria-label="Now playing">
      <div class="mini-progress"><span style={{ width: `${pct}%` }} /></div>
      <a class="mini-main" href="#/nowplaying">
        {t.artwork ? <img src={t.artwork} alt="" width={44} height={44} loading="lazy" /> : <span class="mini-art"><Icon name={t.live ? 'radio' : 'music'} /></span>}
        <span class="mini-text">
          <b>{t.title}</b>
          <span class="muted small">{st.error || (st.buffering ? 'Buffering…' : t.artist || t.album || (t.live ? 'Live radio' : ''))}</span>
        </span>
      </a>
      <button class="icon-btn" onClick={() => p.toggle()} aria-label={st.playing ? 'Pause' : 'Play'}>
        <Icon name={st.playing ? 'pause' : 'play'} />
      </button>
      {!t.live && (
        <button class="icon-btn hide-xs" onClick={() => p.next()} aria-label="Next">
          <Icon name="next" />
        </button>
      )}
    </div>
  );
}
