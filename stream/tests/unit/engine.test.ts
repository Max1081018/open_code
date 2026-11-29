import { describe, it, expect } from 'vitest';
import { SourceSession, isTransient } from '../../src/core/sources/engine';
import { NetworkMonitor } from '../../src/core/net/monitor';
import type { ProviderAdapter } from '../../src/core/providers/types';
import type { StreamCandidate } from '../../src/core/types';

const c = (id: string): StreamCandidate => ({ id, providerId: id, providerName: id, url: `https://x.test/${id}.mp4`, protocol: 'progressive', label: id, subtitles: [] });
const provider = (id: string, cands: StreamCandidate[] | Error, delay = 0): ProviderAdapter => ({
  id,
  name: id,
  description: '',
  legal: '',
  capabilities: { movies: true, tv: true, search: false, subtitles: false, adaptive: false },
  timeoutMs: 1000,
  isConfigured: () => true,
  resolve: () => new Promise((res, rej) => setTimeout(() => (cands instanceof Error ? rej(cands) : res(cands)), delay)),
});

describe('SourceSession', () => {
  it('skips pre-verification when there is exactly one source', async () => {
    const s = new SourceSession({ kind: 'movie', title: 't' }, { providers: [provider('a', [c('only')])], monitor: new NetworkMonitor() }).start();
    const best = await s.waitForPlayable();
    expect(best?.candidate.id).toBe('only');
    expect(best?.probe?.verified).toBe('none');
  });
  it('isolates a failing provider and times out a hung one', async () => {
    const s = new SourceSession({ kind: 'movie', title: 't' }, {
      providers: [provider('bad', new Error('boom')), { ...provider('hung', [c('late')], 5000), timeoutMs: 50 }, provider('good', [c('g')])],
      monitor: new NetworkMonitor(),
    }).start();
    const best = await s.waitForPlayable();
    expect(best?.candidate.id).toBe('g');
    const st = Object.fromEntries(s.snapshot.providers.map((p) => [p.id, p.status]));
    expect(st).toMatchObject({ bad: 'error', hung: 'error', good: 'ok' });
  });
  it('classifies transient probe errors', () => {
    expect(isTransient('Timed out after 12000 ms')).toBe(true);
    expect(isTransient('Failed to fetch')).toBe(true);
    expect(isTransient('HTTP 503')).toBe(true);
    expect(isTransient('HTTP 404')).toBe(false);
    expect(isTransient('Not a video file (looks like html)')).toBe(false);
  });
});
