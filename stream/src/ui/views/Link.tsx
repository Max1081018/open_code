import { useEffect, useState } from 'preact/hooks';
import { inspectLink, redactUrl, type LinkReport } from '../../core/links/inspect';
import { directTrack } from '../../core/music/providers';
import { downloads, startDownload, downloadsSupported } from '../../core/offline/downloads';
import { Spinner } from '../components/Cards';
import { Icon } from '../components/Icon';
import { go, href } from '../router';
import { player } from '../components/Tracks';
import { usePersisted } from '../hooks';
import { hostAuth } from '../../core/links/hostAuth';

const kb = (b?: number) => (!b ? '' : b > 1e9 ? `${(b / 1e9).toFixed(2)} GB` : b > 1e6 ? `${(b / 1e6).toFixed(1)} MB` : `${Math.round(b / 1e3)} KB`);
const dur = (s?: number) => (!s ? '' : s >= 3600 ? `${Math.floor(s / 3600)} h ${Math.round((s % 3600) / 60)} min` : `${Math.max(1, Math.round(s / 60))} min`);

export function Link({ url, autoplay = true }: { url: string; autoplay?: boolean }) {
  const host = (() => {
    try {
      return new URL(url).host;
    } catch {
      return '';
    }
  })();
  const [auth, setAuth] = useState(hostAuth.get()[host] || '');
  const [report, setReport] = useState<LinkReport | null>(null);
  const [n, setN] = useState(0);
  usePersisted(downloads);

  useEffect(() => {
    if (!url) return;
    const ctrl = new AbortController();
    setReport(null);
    inspectLink(url, { auth: hostAuth.get()[host], signal: ctrl.signal }).then((r) => {
      if (ctrl.signal.aborted) return;
      setReport(r);
      // Search, select, play: a clean result goes straight to the right player.
      if (r.ok && autoplay && !r.notes.length) open(r);
    }, () => {});
    return () => ctrl.abort();
  }, [url, n]);

  const open = async (r: LinkReport) => {
    if (r.kind === 'audio') {
      (await player()).playQueue([directTrack(r.url)], 0);
      go('nowplaying', undefined, true);
    } else go('play', { url: r.url }, true);
  };

  if (!url) return <div class="page"><p class="muted">No link given.</p></div>;
  return (
    <div class="page link-page">
      <h1 class="page-title">Play a link</h1>
      <p class="muted small link-url">{redactUrl(url)}</p>
      {!report && <Spinner label="Checking the link…" />}
      {report && (
        <section class={`card-section link-report ${report.ok ? 'ok' : 'bad'}`}>
          <div class="account-row">
            <span class="account-avatar"><Icon name={report.ok ? (report.kind === 'audio' ? 'music' : 'film') : 'close'} size={26} /></span>
            <div>
              <b>{report.ok ? `${report.kind === 'audio' ? 'Audio' : 'Video'} · ${report.format}` : "Can't play this link"}</b>
              <div class="muted small">{report.ok ? [dur(report.durationSec), kb(report.sizeBytes), report.live ? 'Live' : null, report.rangeSupport ? 'Seekable' : null].filter(Boolean).join(' · ') : report.error}</div>
            </div>
          </div>
          {report.ok && (
            <ul class="link-facts small">
              {report.levels.length > 0 && <li><b>Qualities:</b> {report.levels.map((l) => (l.height ? `${l.height}p` : `${Math.round(l.bandwidth / 1000)} kb/s`)).join(', ')}</li>}
              {report.audioTracks.length > 0 && <li><b>Audio tracks:</b> {report.audioTracks.map((a) => a.name + (a.lang ? ` (${a.lang})` : '')).join(', ')}</li>}
              {report.subtitles.length > 0 && <li><b>Subtitles:</b> {report.subtitles.map((a) => a.name + (a.lang ? ` (${a.lang})` : '')).join(', ')}</li>}
              {report.notes.map((x) => <li key={x} class="muted">{x}</li>)}
            </ul>
          )}
          <div class="hero-actions">
            {report.ok && <button class="btn primary big" onClick={() => open(report)}><Icon name="play" size={20} /> Play</button>}
            {report.ok && report.protocol === 'progressive' && !report.corsBlocked && downloadsSupported() && !downloads.get()[`${report.kind === 'audio' ? 'audio' : 'video'}:url:${report.url}`] && (
              <button
                class="btn"
                onClick={() =>
                  startDownload({
                    id: `${report.kind === 'audio' ? 'audio' : 'video'}:url:${report.url}`,
                    url: report.url,
                    headers: hostAuth.get()[host] ? { Authorization: hostAuth.get()[host] } : undefined,
                    kind: report.kind === 'audio' ? 'audio' : 'video',
                    title: decodeURIComponent(report.url.split(/[?#]/)[0].split('/').pop() || 'Download'),
                    subtitle: host,
                    mime: report.mime,
                    ref: report.kind === 'audio' ? directTrack(report.url) : { key: `url:${report.url}` },
                  }).catch(() => {})
                }
              >
                <Icon name="download" size={18} /> Download{report.sizeBytes ? ` (${kb(report.sizeBytes)})` : ''}
              </button>
            )}
            {!report.ok && <button class="btn" onClick={() => setN(n + 1)}>Try again</button>}
            <a class="btn" href={href('search')}>Back</a>
          </div>
          {(report.needsAuth || auth) && (
            <details class="setup" open={report.needsAuth}>
              <summary>Log in to {host}</summary>
              <p class="muted small">For servers you have an account on. The value is an HTTP Authorization header (e.g. <code>Bearer …</code> or <code>Basic …</code>), kept on this device only and sent only to {host}.</p>
              <div class="field-row">
                <input type="password" value={auth} placeholder="Bearer your-token" onInput={(e) => setAuth((e.target as HTMLInputElement).value)} autoComplete="off" />
                <button class="btn" onClick={() => { hostAuth.update((m) => ({ ...m, [host]: auth.trim() })); setN(n + 1); }}>Save &amp; retry</button>
              </div>
            </details>
          )}
        </section>
      )}
      <p class="muted small">Supported: HLS (.m3u8), DASH (.mpd), MP4, WebM, Ogg, MP3, AAC, FLAC, Opus. DRM-protected streams and web pages can't be played. Links stay on this device.</p>
    </div>
  );
}
