import { useEffect, useState } from 'preact/hooks';
import type { SourceSession, SessionState, RankedSource } from '../../core/sources/engine';

export function useSession(s: SourceSession | null | undefined): SessionState | null {
  const [st, setSt] = useState<SessionState | null>(s?.snapshot ?? null);
  useEffect(() => {
    if (!s) return setSt(null);
    return s.subscribe(setSt);
  }, [s]);
  return st;
}

const fmtBps = (b?: number) => (!b ? '—' : b >= 1e6 ? `${(b / 1e6).toFixed(1)} Mb/s` : `${Math.round(b / 1e3)} kb/s`);

function statusText(r: RankedSource) {
  if (r.runtimeFailed) return 'Failed during playback';
  if (r.status === 'queued') return 'Waiting to verify';
  if (r.status === 'probing') return 'Verifying…';
  if (r.status === 'failed') return r.probe?.error || 'Not playable';
  const p = r.probe!;
  if (p.verified === 'none') return 'Only source · checked during playback';
  const parts = [p.verified === 'media' ? 'Verified' : 'Manifest OK', `${Math.round(p.ttfbMs)} ms`, fmtBps(p.throughputBps)];
  if (r.score?.playHeight) parts.push(`~${r.score.playHeight}p`);
  return parts.join(' · ');
}

export function ProviderStatus({ st }: { st: SessionState }) {
  return (
    <ul class="providers">
      {st.providers.map((p) => (
        <li key={p.id} class={`prov prov-${p.status}`}>
          <span class="dot" />
          <b>{p.name}</b>
          <span class="muted small">
            {p.status === 'pending' ? 'Searching…' : p.status === 'ok' ? `${p.count} source${p.count === 1 ? '' : 's'}` : p.message}
            {p.ms != null && p.status !== 'skipped' ? ` · ${(p.ms / 1000).toFixed(1)}s` : ''}
          </span>
        </li>
      ))}
    </ul>
  );
}

export function SourceList({ st, activeId, onPick }: { st: SessionState; activeId?: string; onPick?: (r: RankedSource) => void }) {
  if (!st.sources.length)
    return <p class="muted small">{st.done ? 'No playable source was found from the enabled providers.' : 'Looking for sources…'}</p>;
  return (
    <ol class="sources">
      {st.sources.map((r) => {
        const ok = r.status === 'ok';
        return (
          <li key={r.candidate.id} class={`src ${ok ? 'ok' : r.status} ${r.candidate.id === activeId ? 'active' : ''}`}>
            <button disabled={!ok || !onPick} onClick={() => onPick?.(r)} title={r.score?.reasons.join('; ')}>
              <div class="src-top">
                <b>{r.candidate.providerName}</b>
                <span class="src-label">{r.candidate.label}</span>
                {r.score && ok && <span class="score" title="Source score">{Math.round(r.score.total * 100)}</span>}
              </div>
              <div class="muted small">
                {statusText(r)}
                {r.candidate.subtitles.length > 0 && ` · ${r.candidate.subtitles.length} subtitle track${r.candidate.subtitles.length === 1 ? '' : 's'}`}
                {r.candidate.id === activeId && ' · Playing'}
              </div>
            </button>
          </li>
        );
      })}
    </ol>
  );
}
