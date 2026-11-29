import { useEffect, useRef, useState, useCallback } from 'preact/hooks';
import type { SourceSession, RankedSource } from '../../core/sources/engine';
import { PlaybackController, type PlayerPhase, type PlayerStats } from '../../core/playback/controller';
import { SubtitleRenderer, loadSubtitles } from '../../core/playback/subtitles';
import type { Level, AudioTrackInfo } from '../../core/playback/engines';
import type { StreamCandidate, SubtitleTrack } from '../../core/types';
import { settings } from '../../core/store/state';
import { readJson, writeJson } from '../../core/store/kv';
import { useSession, ProviderStatus, SourceList } from '../components/SourceList';
import { Icon } from '../components/Icon';
import { usePersisted } from '../hooks';
import { reportServerProgress } from '../../core/servers/serverSync';
import { addUsage } from '../../core/usage';

export interface PlayerProps {
  session: SourceSession;
  title: string;
  subtitle?: string;
  startAt: number;
  onBack: () => void;
  onProgress?: (position: number, duration: number) => void;
  onEnded?: () => void;
  onNearEnd?: () => void;
  next?: { label: string; go: () => void };
  prev?: { label: string; go: () => void };
}

type Menu = null | 'quality' | 'speed' | 'subs' | 'audio' | 'sources';

/** Resolves when a history.back() we issued has been processed. */
let pendingBack: Promise<void> = Promise.resolve();

const SPEEDS = [0.5, 0.75, 1, 1.25, 1.5, 1.75, 2];
const fmt = (s: number) => {
  if (!Number.isFinite(s)) return '--:--';
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const sec = Math.floor(s % 60);
  return `${h ? `${h}:` : ''}${h ? String(m).padStart(2, '0') : m}:${String(sec).padStart(2, '0')}`;
};
const fmtBps = (b: number) => (!b ? '—' : b >= 1e6 ? `${(b / 1e6).toFixed(2)} Mb/s` : `${Math.round(b / 1e3)} kb/s`);

export function Player(props: PlayerProps) {
  const { session } = props;
  const conf = usePersisted(settings);
  const wrapRef = useRef<HTMLDivElement>(null);
  const videoRef = useRef<HTMLVideoElement>(null);
  const ctlRef = useRef<PlaybackController | null>(null);
  const subsRef = useRef<SubtitleRenderer | null>(null);
  const st = useSession(session);

  const [phase, setPhase] = useState<PlayerPhase>('loading');
  const [stats, setStats] = useState<PlayerStats | null>(null);
  const [active, setActive] = useState<StreamCandidate | null>(null);
  const [time, setTime] = useState({ cur: 0, dur: 0, buf: 0 });
  const [showUi, setShowUi] = useState(true);
  const [menu, setMenu] = useState<Menu>(null);
  const [levels, setLevels] = useState<Level[]>([]);
  const [curLevel, setCurLevel] = useState(-1);
  const [autoLevel, setAutoLevel] = useState(true);
  const [audio, setAudio] = useState<AudioTrackInfo[]>([]);
  const [curAudio, setCurAudio] = useState(-1);
  const [subTrack, setSubTrack] = useState<string | null>(null);
  const [subOffset, setSubOffset] = useState(0);
  const [subMsg, setSubMsg] = useState('');
  const [speed, setSpeed] = useState(1);
  const [toast, setToast] = useState('');
  const [fatal, setFatal] = useState('');
  const [fs, setFs] = useState(false);
  const [diag, setDiag] = useState(conf.showDiagnostics);
  const [brightness, setBrightness] = useState(1);
  const [volume, setVolume] = useState(1);
  const [muted, setMuted] = useState(false);
  const [ripple, setRipple] = useState<{ side: 'l' | 'r'; n: number } | null>(null);
  const [gesture, setGesture] = useState('');
  const [countdown, setCountdown] = useState<number | null>(null);
  const [mutedAutoplay, setMutedAutoplay] = useState(false);
  const usageRef = useRef(0);
  const hideTimer = useRef<ReturnType<typeof setTimeout>>();
  const triedIds = useRef(new Set<string>());
  const nearEndFired = useRef(false);

  const flash = useCallback((m: string) => {
    setToast(m);
    setTimeout(() => setToast((t) => (t === m ? '' : t)), 3500);
  }, []);

  const poke = useCallback(() => {
    setShowUi(true);
    clearTimeout(hideTimer.current);
    hideTimer.current = setTimeout(() => {
      if (!videoRef.current?.paused) setShowUi(false);
    }, 3200);
  }, []);

  const refreshTracks = useCallback(() => {
    const c = ctlRef.current;
    if (!c) return;
    setLevels(c.levels());
    setCurLevel(c.currentLevel());
    setAutoLevel(c.isAutoLevel());
    setAudio(c.audioTracks());
    setCurAudio(c.currentAudioTrack());
  }, []);

  const playSource = useCallback(async (r: RankedSource | StreamCandidate, at: number, why?: string) => {
    const c = 'candidate' in r ? r.candidate : r;
    triedIds.current.add(c.id);
    setActive(c);
    setFatal('');
    if (why) flash(why);
    await ctlRef.current?.load(c, at);
  }, [flash]);

  /** Try the next best verified source from where playback stopped. */
  const failover = useCallback(
    async (reason: string, position: number) => {
      const cur = ctlRef.current?.current;
      if (cur) session.markRuntimeFailure(cur.id);
      if (!settings.get().autoSwitchSources) {
        setFatal(`Playback problem: ${reason}. Pick another source below.`);
        setMenu('sources');
        return;
      }
      let next = session.best(triedIds.current);
      if (!next && !session.snapshot.done) next = await session.waitForPlayable();
      if (next && !triedIds.current.has(next.candidate.id)) {
        await playSource(next, position, `Switched to ${next.candidate.providerName} (${reason})`);
      } else if (cur) {
        // Nothing else to try: one more attempt on the same source after a pause.
        setFatal(`${reason}. Retrying…`);
        setTimeout(() => {
          if (ctlRef.current?.current?.id === cur.id) ctlRef.current.load(cur, position).catch(() => {});
        }, 4000);
        triedIds.current.clear();
      } else setFatal('No playable source found.');
    },
    [session, playSource],
  );

  // ---- lifecycle ----
  useEffect(() => {
    const v = videoRef.current!;
    const ctl = new PlaybackController(
      v,
      {
        onPhase: setPhase,
        onStats: (st) => {
          setStats(st);
          // Count media bytes toward this month's data usage as they arrive.
          if (st.bytes > usageRef.current) {
            addUsage(st.bytes - usageRef.current);
            usageRef.current = st.bytes;
          }
        },
        onTracks: refreshTracks,
        onFailover: (r, pos) => failover(r, pos),
        onEnded: () => props.onEnded?.(),
        onAutoplayMuted: () => setMutedAutoplay(true),
      },
      {
        profile: conf.qualityProfile,
        hasAlternative: () => settings.get().autoSwitchSources && !!session.best(new Set([...triedIds.current])),
      },
    );
    ctlRef.current = ctl;
    subsRef.current = new SubtitleRenderer(v);
    let cancelled = false;
    window.dispatchEvent(new Event('os-video-start'));
    session.waitForPlayable().then((best) => {
      if (cancelled) return;
      if (best) playSource(best, props.startAt);
      else setFatal('No playable source was found from your enabled providers.');
    });
    return () => {
      cancelled = true;
      const p = v.currentTime;
      if (p > 0 && v.duration) {
        props.onProgress?.(p, v.duration);
        reportServerProgress(ctl.current, p, v.duration, 'stop');
      }
      addUsage((ctl.stats().bytes || 0) - usageRef.current);
      ctl.destroy();
    };
  }, []);

  // Fetch the HLS/DASH engine in parallel with source verification, not after it.
  const enginePrefetched = useRef(new Set<string>());
  useEffect(() => {
    for (const s of st?.sources || []) {
      const p = s.candidate.protocol;
      if (enginePrefetched.current.has(p)) continue;
      enginePrefetched.current.add(p);
      if (p === 'hls') import('hls.js').catch(() => {});
      if (p === 'dash') import('dashjs').catch(() => {});
    }
  }, [st?.sources.length]);

  // ---- time + progress ----
  useEffect(() => {
    const v = videoRef.current!;
    let lastSave = 0;
    const on = () => {
      const buf = ctlRef.current?.bufferAhead() ?? 0;
      setTime({ cur: v.currentTime, dur: v.duration, buf: v.currentTime + buf });
      const now = Date.now();
      if (now - lastSave > 5000 && v.duration && v.currentTime > 0) {
        lastSave = now;
        props.onProgress?.(v.currentTime, v.duration);
        reportServerProgress(ctlRef.current?.current, v.currentTime, v.duration, 'progress', v.paused);
      }
      if (v.duration && v.duration - v.currentTime < 90 && !nearEndFired.current) {
        nearEndFired.current = true;
        props.onNearEnd?.();
      }
    };
    const onPause = () => {
      if (!v.duration) return;
      props.onProgress?.(v.currentTime, v.duration);
      reportServerProgress(ctlRef.current?.current, v.currentTime, v.duration, 'progress', true);
    };
    v.addEventListener('timeupdate', on);
    v.addEventListener('durationchange', on);
    v.addEventListener('loadedmetadata', on);
    v.addEventListener('pause', onPause);
    v.addEventListener('volumechange', () => {
      setVolume(v.volume);
      setMuted(v.muted);
    });
    return () => {
      v.removeEventListener('timeupdate', on);
      v.removeEventListener('pause', onPause);
    };
  }, []);

  // ---- subtitles ----
  const subtitles: SubtitleTrack[] = active?.subtitles ?? [];
  useEffect(() => {
    // Restore the user's last choice by language when a source loads.
    const want = readJson<string | null>('os.subLang', null);
    if (!want || !subtitles.length) return;
    const t = subtitles.find((s) => s.lang === want) || null;
    if (t) selectSub(t.id);
  }, [active?.id]);

  async function selectSub(id: string | null) {
    setSubTrack(id);
    setMenu(null);
    const r = subsRef.current!;
    if (!id) {
      r.hide();
      writeJson('os.subLang', null);
      return;
    }
    const t = subtitles.find((s) => s.id === id);
    if (!t) return;
    setSubMsg('Loading subtitles…');
    try {
      const cues = await loadSubtitles(t);
      r.show(cues, t.label, t.lang);
      r.setOffset(subOffset);
      writeJson('os.subLang', t.lang || null);
      setSubMsg('');
    } catch (e) {
      setSubMsg(`Subtitles failed: ${e instanceof Error ? e.message : e}`);
    }
  }
  const shiftSubs = (d: number) => {
    const o = Math.round((subOffset + d) * 10) / 10;
    setSubOffset(o);
    subsRef.current?.setOffset(o);
  };

  // ---- skip segments & autoplay ----
  const seg = active?.skipSegments?.find((s) => time.cur >= s.start && time.cur < s.end - 1);
  useEffect(() => {
    if (countdown == null) return;
    if (countdown <= 0) {
      props.next?.go();
      return;
    }
    const t = setTimeout(() => setCountdown((c) => (c == null ? null : c - 1)), 1000);
    return () => clearTimeout(t);
  }, [countdown]);
  useEffect(() => {
    if (phase === 'ended' && props.next && settings.get().autoplayNext) setCountdown(8);
  }, [phase]);

  // ---- controls ----
  const v = () => videoRef.current!;
  const togglePlay = () => {
    const el = v();
    if (el.paused) el.play().catch(() => {});
    else el.pause();
    poke();
  };
  const seekBy = (d: number) => {
    const el = v();
    el.currentTime = Math.max(0, Math.min((el.duration || Infinity) - 0.5, el.currentTime + d));
    poke();
  };
  const toggleFs = async () => {
    const w = wrapRef.current!;
    try {
      if (!document.fullscreenElement) {
        await (w.requestFullscreen?.() ?? (v() as any).webkitEnterFullscreen?.());
        await (screen.orientation as any)?.lock?.('landscape').catch(() => {});
      } else {
        await document.exitFullscreen();
        (screen.orientation as any)?.unlock?.();
      }
    } catch {
      /* not supported */
    }
  };
  useEffect(() => {
    const on = () => setFs(!!document.fullscreenElement);
    document.addEventListener('fullscreenchange', on);
    return () => document.removeEventListener('fullscreenchange', on);
  }, []);
  const togglePip = async () => {
    try {
      if (document.pictureInPictureElement) await document.exitPictureInPicture();
      else await v().requestPictureInPicture();
    } catch (e) {
      flash('Picture-in-picture is not available here');
    }
  };
  const setRate = (r: number) => {
    v().playbackRate = r;
    setSpeed(r);
    setMenu(null);
  };

  // ---- Android back button: close an open menu before leaving the player ----
  useEffect(() => {
    if (!menu) return;
    let popped = false;
    let active = true;
    const on = () => {
      popped = true;
      setMenu(null);
    };
    // A previous menu closed by a tap may still be popping its entry: wait for it,
    // or that pop would immediately close this menu.
    pendingBack.then(() => {
      if (!active) return;
      history.pushState({ osMenu: 1 }, '');
      window.addEventListener('popstate', on, { once: true });
    });
    return () => {
      active = false;
      window.removeEventListener('popstate', on);
      // Closed with a button, not Back: drop the history entry we added.
      if (!popped && history.state?.osMenu)
        pendingBack = new Promise<void>((res) => {
          window.addEventListener('popstate', () => res(), { once: true });
          history.back();
        });
    };
  }, [!!menu]);

  // ---- keyboard ----
  useEffect(() => {
    const on = (e: KeyboardEvent) => {
      if ((e.target as HTMLElement)?.tagName === 'INPUT' || (e.target as HTMLElement)?.tagName === 'SELECT') return;
      const el = v();
      const k = e.key.toLowerCase();
      if (k === ' ' || k === 'k') togglePlay();
      else if (k === 'arrowleft' || k === 'j') seekBy(k === 'j' ? -10 : -5);
      else if (k === 'arrowright' || k === 'l') seekBy(k === 'l' ? 10 : 5);
      else if (k === 'arrowup') el.volume = Math.min(1, el.volume + 0.1);
      else if (k === 'arrowdown') el.volume = Math.max(0, el.volume - 0.1);
      else if (k === 'f') toggleFs();
      else if (k === 'm') el.muted = !el.muted;
      else if (k === 'c') selectSub(subTrack ? null : subtitles[0]?.id ?? null);
      else if (k === 'n' && props.next) props.next.go();
      else if (k === 'p' && props.prev) props.prev.go();
      else if (k === 'i') setDiag((d) => !d);
      else if (k === '>' || k === '.') setRate(SPEEDS[Math.min(SPEEDS.length - 1, SPEEDS.indexOf(speed) + 1)] ?? 1);
      else if (k === '<' || k === ',') setRate(SPEEDS[Math.max(0, SPEEDS.indexOf(speed) - 1)] ?? 1);
      else if (k === 'escape') setMenu(null);
      else return;
      e.preventDefault();
      poke();
    };
    window.addEventListener('keydown', on);
    return () => window.removeEventListener('keydown', on);
  });

  // ---- touch gestures: double-tap seek, vertical swipe brightness/volume ----
  const touch = useRef<{ x: number; y: number; t: number; side: 'l' | 'r'; startVal: number; moved: boolean } | null>(null);
  const lastTap = useRef<{ t: number; side: 'l' | 'r' } | null>(null);
  const tapTimer = useRef<ReturnType<typeof setTimeout>>();
  const onTouchStart = (e: TouchEvent) => {
    const r = (e.currentTarget as HTMLElement).getBoundingClientRect();
    const tch = e.touches[0];
    const side = tch.clientX - r.left < r.width / 2 ? 'l' : 'r';
    touch.current = { x: tch.clientX, y: tch.clientY, t: Date.now(), side, startVal: side === 'l' ? brightness : v().volume, moved: false };
  };
  const onTouchMove = (e: TouchEvent) => {
    const s = touch.current;
    if (!s) return;
    const tch = e.touches[0];
    const dy = s.y - tch.clientY;
    if (!s.moved && Math.abs(dy) < 18) return;
    s.moved = true;
    const h = (e.currentTarget as HTMLElement).clientHeight || 300;
    const val = Math.max(0, Math.min(s.side === 'l' ? 1.5 : 1, s.startVal + dy / (h * 0.8)));
    if (s.side === 'l') {
      setBrightness(Math.max(0.25, val));
      setGesture(`Brightness ${Math.round(Math.max(0.25, val) * 100)}%`);
    } else {
      v().volume = val;
      v().muted = false;
      setGesture(`Volume ${Math.round(val * 100)}%`);
    }
  };
  const onTouchEnd = (e: TouchEvent) => {
    const s = touch.current;
    touch.current = null;
    setTimeout(() => setGesture(''), 600);
    if (!s || s.moved) return;
    e.preventDefault();
    const now = Date.now();
    if (lastTap.current && now - lastTap.current.t < 300 && lastTap.current.side === s.side) {
      clearTimeout(tapTimer.current);
      seekBy(s.side === 'l' ? -10 : 10);
      setRipple((r) => ({ side: s.side, n: (r?.side === s.side ? r.n : 0) + 10 }));
      setTimeout(() => setRipple(null), 700);
      lastTap.current = { t: now, side: s.side };
      return;
    }
    lastTap.current = { t: now, side: s.side };
    tapTimer.current = setTimeout(() => (showUi ? setShowUi(false) : poke()), 260);
  };

  const pct = time.dur ? (time.cur / time.dur) * 100 : 0;
  const bufPct = time.dur ? Math.min(100, (time.buf / time.dur) * 100) : 0;
  const waiting = phase === 'loading' || phase === 'buffering';
  const resolving = !active && !fatal;

  return (
    <div ref={wrapRef} class={`player ${showUi || menu || phase !== 'playing' ? 'ui-on' : 'ui-off'}`} onMouseMove={poke}>
      <video
        ref={videoRef}
        class="video"
        playsInline
        preload="auto"
        style={brightness !== 1 ? { filter: `brightness(${brightness})` } : undefined}
        onClick={togglePlay}
      />
      <div class="gesture-layer" onTouchStart={onTouchStart} onTouchMove={onTouchMove} onTouchEnd={onTouchEnd} />

      {ripple && <div class={`ripple ripple-${ripple.side}`}>{ripple.side === 'l' ? `−${ripple.n}s` : `+${ripple.n}s`}</div>}
      {gesture && <div class="gesture-hud">{gesture}</div>}
      {toast && <div class="toast">{toast}</div>}
      {mutedAutoplay && muted && (
        <button class="unmute-btn" onClick={() => { v().muted = false; setMutedAutoplay(false); }}>
          <Icon name="mute" size={18} /> Tap to unmute
        </button>
      )}

      {(resolving || (waiting && !fatal)) && (
        <div class="center-status">
          <div class="spinner" />
          <div>{resolving ? 'Finding the best source…' : phase === 'loading' ? 'Starting playback…' : 'Buffering…'}</div>
          {resolving && st && <ProviderStatus st={st} />}
          {phase === 'buffering' && stats && <div class="muted small">{fmtBps(stats.bandwidthBps)} · buffer {stats.bufferAheadSec.toFixed(1)}s</div>}
        </div>
      )}
      {phase === 'offline' && <div class="center-status"><b>You're offline.</b><div class="muted small">Playback will resume from {fmt(time.cur)} when the connection returns.</div></div>}

      {fatal && (
        <div class="center-status fatal">
          <b>{fatal}</b>
          {st && <SourceList st={st} activeId={active?.id} onPick={(r) => playSource(r, v().currentTime, `Playing ${r.candidate.providerName}`)} />}
          <button class="btn" onClick={props.onBack}>Back</button>
        </div>
      )}

      {seg && (seg.type === 'intro' || seg.type === 'recap') && (
        <button class="skip-btn" onClick={() => (v().currentTime = seg.end)}>Skip {seg.type}</button>
      )}
      {seg && seg.type === 'outro' && props.next && (
        <button class="skip-btn" onClick={() => props.next!.go()}>Next episode</button>
      )}
      {countdown != null && props.next && (
        <div class="up-next">
          <div>Up next: <b>{props.next.label}</b></div>
          <div class="hero-actions">
            <button class="btn primary" onClick={() => props.next!.go()}>Play now ({countdown})</button>
            <button class="btn" onClick={() => setCountdown(null)}>Cancel</button>
          </div>
        </div>
      )}

      <div class="top-ui">
        <button class="icon-btn" onClick={props.onBack} aria-label="Back"><Icon name="back" /></button>
        <div class="titles">
          <b>{props.title}</b>
          {props.subtitle && <span class="muted small">{props.subtitle}</span>}
        </div>
        <button class={`icon-btn ${diag ? 'on' : ''}`} onClick={() => setDiag(!diag)} aria-label="Diagnostics" title="Network & buffer diagnostics (i)"><Icon name="signal" /></button>
      </div>

      {!waiting && !fatal && phase !== 'offline' && (
        <div class="mid-ui">
          {props.prev && <button class="icon-btn lg" onClick={props.prev.go} aria-label="Previous episode"><Icon name="prev" size={28} /></button>}
          <button class="icon-btn lg" onClick={() => seekBy(-10)} aria-label="Back 10 seconds"><Icon name="rewind" size={30} /></button>
          <button class="icon-btn xl" onClick={togglePlay} aria-label={phase === 'playing' ? 'Pause' : 'Play'}><Icon name={phase === 'playing' ? 'pause' : 'play'} size={40} /></button>
          <button class="icon-btn lg" onClick={() => seekBy(10)} aria-label="Forward 10 seconds"><Icon name="forward" size={30} /></button>
          {props.next && <button class="icon-btn lg" onClick={props.next.go} aria-label="Next episode"><Icon name="next" size={28} /></button>}
        </div>
      )}

      <div class="bottom-ui">
        <div class="seek">
          <div class="seek-buf" style={{ width: `${bufPct}%` }} />
          <input
            type="range"
            min={0}
            max={time.dur || 0}
            step={0.1}
            value={time.cur}
            onInput={(e) => (v().currentTime = +(e.target as HTMLInputElement).value)}
            aria-label="Seek"
            style={{ '--pct': `${pct}%` } as any}
          />
        </div>
        <div class="ctl-row">
          <span class="time">{fmt(time.cur)} / {fmt(time.dur)}</span>
          {stats && stats.bytes > 0 && <span class="data-chip" title="Data this stream has used">{stats.bytes > 1e9 ? `${(stats.bytes / 1e9).toFixed(2)} GB` : `${Math.round(stats.bytes / 1e6)} MB`}</span>}
          <button class="icon-btn hide-sm" onClick={() => (v().muted = !v().muted)} aria-label="Mute"><Icon name={muted || volume === 0 ? 'mute' : 'volume'} /></button>
          <span class="spacer" />
          <button class="chip-btn" onClick={() => setMenu(menu === 'sources' ? null : 'sources')}>Source</button>
          {levels.length > 1 && (
            <button class="chip-btn" onClick={() => setMenu(menu === 'quality' ? null : 'quality')}>
              {autoLevel ? `Auto${levels[curLevel] ? ` (${levels[curLevel].label})` : ''}` : levels[curLevel]?.label ?? 'Quality'}
            </button>
          )}
          <button class="chip-btn" onClick={() => setMenu(menu === 'speed' ? null : 'speed')}>{speed}×</button>
          {subtitles.length > 0 && <button class={`icon-btn ${subTrack ? 'on' : ''}`} onClick={() => setMenu(menu === 'subs' ? null : 'subs')} aria-label="Subtitles"><Icon name="cc" /></button>}
          {audio.length > 1 && <button class="chip-btn" onClick={() => setMenu(menu === 'audio' ? null : 'audio')}>Audio</button>}
          {'pictureInPictureEnabled' in document && <button class="icon-btn hide-sm" onClick={togglePip} aria-label="Picture in picture"><Icon name="pip" /></button>}
          <button class="icon-btn" onClick={toggleFs} aria-label="Fullscreen"><Icon name={fs ? 'exitfs' : 'fullscreen'} /></button>
        </div>
      </div>

      {menu && (
        <div class="menu" role="dialog">
          <div class="menu-head">
            <b>{{ quality: 'Quality', speed: 'Playback speed', subs: 'Subtitles', audio: 'Audio', sources: 'Sources' }[menu]}</b>
            <button class="icon-btn" onClick={() => setMenu(null)} aria-label="Close"><Icon name="close" size={18} /></button>
          </div>
          {menu === 'quality' && (
            <ul class="opts">
              {active?.protocol !== 'progressive' && (
                <li><button class={autoLevel ? 'sel' : ''} onClick={() => { ctlRef.current?.setLevel(-1); setMenu(null); refreshTracks(); }}>Auto (adapts to your connection)</button></li>
              )}
              {[...levels].reverse().map((l) => (
                <li key={l.index}>
                  <button class={!autoLevel && curLevel === l.index ? 'sel' : active?.protocol === 'progressive' && curLevel === l.index ? 'sel' : ''} onClick={() => { ctlRef.current?.setLevel(l.index); setMenu(null); setTimeout(refreshTracks, 300); }}>
                    {l.label} <span class="muted small">{fmtBps(l.bitrate)}</span>
                  </button>
                </li>
              ))}
            </ul>
          )}
          {menu === 'speed' && (
            <ul class="opts">
              {SPEEDS.map((s) => <li key={s}><button class={s === speed ? 'sel' : ''} onClick={() => setRate(s)}>{s === 1 ? 'Normal' : `${s}×`}</button></li>)}
            </ul>
          )}
          {menu === 'subs' && (
            <>
              <ul class="opts">
                <li><button class={!subTrack ? 'sel' : ''} onClick={() => selectSub(null)}>Off</button></li>
                {subtitles.map((s) => <li key={s.id}><button class={subTrack === s.id ? 'sel' : ''} onClick={() => selectSub(s.id)}>{s.label}</button></li>)}
              </ul>
              {subTrack && (
                <div class="sync">
                  <span>Sync</span>
                  <button class="chip-btn" onClick={() => shiftSubs(-0.5)}>−0.5s</button>
                  <b>{subOffset > 0 ? '+' : ''}{subOffset.toFixed(1)}s</b>
                  <button class="chip-btn" onClick={() => shiftSubs(0.5)}>+0.5s</button>
                  {subOffset !== 0 && <button class="link" onClick={() => shiftSubs(-subOffset)}>Reset</button>}
                </div>
              )}
              {subMsg && <p class="muted small pad">{subMsg}</p>}
            </>
          )}
          {menu === 'audio' && (
            <ul class="opts">
              {audio.map((a) => <li key={a.index}><button class={curAudio === a.index ? 'sel' : ''} onClick={() => { ctlRef.current?.setAudioTrack(a.index); setMenu(null); setTimeout(refreshTracks, 200); }}>{a.label}</button></li>)}
            </ul>
          )}
          {menu === 'sources' && st && (
            <div class="menu-scroll">
              <ProviderStatus st={st} />
              <SourceList st={st} activeId={active?.id} onPick={(r) => { setMenu(null); playSource(r, v().currentTime, `Switched to ${r.candidate.providerName}`); }} />
            </div>
          )}
        </div>
      )}

      {diag && stats && (
        <div class="diag" aria-live="off">
          <div><span>Engine</span>{stats.engine ?? '—'}</div>
          <div><span>Source</span>{stats.source ?? '—'}</div>
          <div><span>Rendition</span>{stats.rendition ?? '—'}{videoRef.current?.videoHeight ? ` (${videoRef.current.videoWidth}×${videoRef.current.videoHeight})` : ''}</div>
          <div><span>Buffer</span>{stats.bufferAheadSec.toFixed(1)} s ahead</div>
          <div><span>Bandwidth</span>{fmtBps(stats.bandwidthBps)} · stability {Math.round(stats.stability * 100)}%</div>
          <div><span>Startup</span>{stats.startupMs != null ? `${Math.round(stats.startupMs)} ms` : '—'}</div>
          <div><span>Stalls</span>{stats.stalls} ({stats.stallSeconds.toFixed(1)} s)</div>
          <div><span>Data</span>{(stats.bytes / 1e6).toFixed(1)} MB · avg {Math.round(stats.avgBitrate / 1000)} kb/s · profile {stats.profile}</div>
          <div><span>Frames</span>{stats.droppedFrames ?? 0} dropped / {stats.totalFrames ?? 0}</div>
          <details>
            <summary>Log</summary>
            <pre>{stats.log.join('\n')}</pre>
          </details>
        </div>
      )}
    </div>
  );
}
