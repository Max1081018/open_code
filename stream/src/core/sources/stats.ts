/**
 * Long-term reliability memory per provider and per host. A source that probes
 * fast but stalls every two minutes should lose to a slightly slower one that
 * plays through — so real playback outcomes are fed back here and into scoring.
 */
import { Persisted } from '../store/kv';

export interface SourceStats {
  attempts: number;
  successes: number; // reached first frame
  failures: number; // probe or playback failure
  stalls: number;
  stallSeconds: number;
  watchSeconds: number;
  startupMsTotal: number;
  updatedAt: number;
}

const empty = (): SourceStats => ({ attempts: 0, successes: 0, failures: 0, stalls: 0, stallSeconds: 0, watchSeconds: 0, startupMsTotal: 0, updatedAt: 0 });

export const sourceStats = new Persisted<Record<string, SourceStats>>('os.sourceStats', {});

export function statsKeys(providerId: string, url: string): string[] {
  let host = '';
  try {
    host = new URL(url).host;
  } catch {
    /* ignore */
  }
  return [`p:${providerId}`, host ? `h:${host}` : ''].filter(Boolean);
}

export function getStats(key: string): SourceStats {
  return sourceStats.get()[key] ?? empty();
}

export function recordOutcome(providerId: string, url: string, patch: Partial<Omit<SourceStats, 'updatedAt'>>) {
  sourceStats.update((all) => {
    const next = { ...all };
    for (const k of statsKeys(providerId, url)) {
      const cur = next[k] ?? empty();
      const merged: SourceStats = { ...cur, updatedAt: Date.now() };
      (Object.keys(patch) as (keyof typeof patch)[]).forEach((f) => {
        merged[f] = (cur[f] || 0) + (patch[f] || 0);
      });
      next[k] = merged;
    }
    return next;
  });
}

/**
 * 0..1 reliability with a Beta(2,1)-ish prior so a brand-new source starts
 * slightly optimistic, and a stall-rate penalty from real viewing time.
 */
export function reliability(s: SourceStats): number {
  const success = (s.successes + 2) / (s.attempts + 3);
  const minutes = s.watchSeconds / 60;
  const stallRate = minutes > 1 ? s.stalls / minutes : 0; // stalls per minute
  const stallFraction = s.watchSeconds > 30 ? s.stallSeconds / (s.watchSeconds + s.stallSeconds) : 0;
  return Math.max(0, Math.min(1, success - Math.min(0.4, stallRate * 0.4) - Math.min(0.4, stallFraction * 2)));
}

export function combinedReliability(providerId: string, url: string): number {
  const ks = statsKeys(providerId, url);
  const rs = ks.map((k) => reliability(getStats(k)));
  return rs.length ? Math.min(...rs) : 0.66;
}
