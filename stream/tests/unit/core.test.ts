import { describe, it, expect, vi, beforeEach } from 'vitest';
import { normalize, similarity, editDistance, parseQuery, typoTolerantVariant, titleKey } from '../../src/core/text';
import { parseM3u8, parseMpd, sniffContainer } from '../../src/core/sources/hlsParse';
import { score, pickRendition } from '../../src/core/sources/scoring';
import { reliability } from '../../src/core/sources/stats';
import { bufferPlan, progressiveAdvice, startLevelIndex, progressiveStartIndex } from '../../src/core/playback/policy';
import { PROFILES } from '../../src/core/playback/profiles';
import { NetworkMonitor, classify } from '../../src/core/net/monitor';
import { RequestScheduler, Priority } from '../../src/core/net/scheduler';
import { backoffDelay, withRetry, HttpError } from '../../src/core/net/http';
import { parseSubtitles } from '../../src/core/playback/subtitles';
import { groupVideos, episodeFromName, candidatesFromMetadata, baseName } from '../../src/core/providers/internetArchive';
import { matchItem } from '../../src/core/providers/jellyfin';
import { guessProtocol } from '../../src/core/providers/direct';
import { mergeTitles, rankHits } from '../../src/core/metadata/search';
import type { StreamCandidate, Title } from '../../src/core/types';
import type { ProbeResult } from '../../src/core/sources/probe';

describe('text matching', () => {
  it('normalises accents, punctuation, articles and roman numerals', () => {
    expect(normalize('Amélie')).toBe('amelie');
    expect(normalize('Rocky II')).toBe('rocky 2');
    expect(titleKey('The Matrix')).toBe('matrix');
    expect(normalize("Schindler's List")).toBe('schindlers list');
  });
  it('edit distance handles transpositions', () => {
    expect(editDistance('teh', 'the')).toBe(1);
    expect(editDistance('kitten', 'sitting')).toBe(3);
  });
  it('tolerates misspellings and partial titles', () => {
    expect(similarity('intersteller', 'Interstellar')).toBeGreaterThan(0.8);
    expect(similarity('godfath', 'The Godfather')).toBeGreaterThan(0.85);
    expect(similarity('breakin bad', 'Breaking Bad')).toBeGreaterThan(0.8);
    expect(similarity('matrix', 'Finding Nemo')).toBeLessThan(0.4);
  });
  it('parses structured queries', () => {
    expect(parseQuery('dark s01e03')).toMatchObject({ text: 'dark', season: 1, episode: 3, kind: 'tv' });
    expect(parseQuery('the matrix 1999')).toMatchObject({ text: 'the matrix', year: 1999 });
    expect(parseQuery('1917')).toMatchObject({ text: '1917' });
    expect(parseQuery('breaking bad season 2')).toMatchObject({ text: 'breaking bad', season: 2 });
  });
  it('builds a typo-tolerant variant', () => {
    expect(typoTolerantVariant('intersteller')).toBe('interst');
  });
});

describe('manifest parsing', () => {
  const master = `#EXTM3U
#EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720,CODECS="avc1.4d401f,mp4a.40.2"
720/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=400000,RESOLUTION=426x240,CODECS="avc1.42c015,mp4a.40.2"
240/index.m3u8
`;
  it('reads a master playlist sorted by bandwidth with absolute URIs', () => {
    const p = parseM3u8(master, 'https://x.test/a/master.m3u8');
    expect(p.type).toBe('master');
    if (p.type !== 'master') return;
    expect(p.variants.map((v) => v.height)).toEqual([240, 720]);
    expect(p.variants[0].uri).toBe('https://x.test/a/240/index.m3u8');
  });
  it('reads media playlists with byte ranges and init maps', () => {
    const p = parseM3u8(`#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXT-X-MAP:URI="init.mp4"\n#EXTINF:4.0,\n#EXT-X-BYTERANGE:1000@0\nseg.mp4\n#EXTINF:4.0,\n#EXT-X-BYTERANGE:1000\nseg.mp4\n#EXT-X-ENDLIST`, 'https://x.test/v/p.m3u8');
    expect(p.type).toBe('media');
    if (p.type !== 'media') return;
    expect(p.initUri).toBe('https://x.test/v/init.mp4');
    expect(p.segments[1].byterange).toEqual({ length: 1000, offset: 1000 });
    expect(p.ended).toBe(true);
  });
  it('reads DASH representations and duration', () => {
    const d = parseMpd(`<?xml version="1.0"?><MPD mediaPresentationDuration="PT1H2M3.5S"><Period><AdaptationSet mimeType="video/mp4"><Representation id="1" bandwidth="800000" height="480" codecs="avc1.4d401e"/><Representation id="2" bandwidth="300000" height="240"/></AdaptationSet></Period></MPD>`);
    expect(d.representations.map((r) => r.bandwidth)).toEqual([300000, 800000]);
    expect(d.durationSec).toBeCloseTo(3723.5);
  });
  it('sniffs containers and rejects HTML error pages', () => {
    const mp4 = new Uint8Array([0, 0, 0, 0x20, 0x66, 0x74, 0x79, 0x70, 0x69, 0x73, 0x6f, 0x6d]);
    expect(sniffContainer(mp4)).toBe('mp4');
    expect(sniffContainer(new TextEncoder().encode('<!DOCTYPE html><html>nope'))).toBe('html');
    const ts = new Uint8Array(200);
    ts[0] = 0x47;
    ts[188] = 0x47;
    expect(sniffContainer(ts)).toBe('ts');
    expect(sniffContainer(new Uint8Array([0x1a, 0x45, 0xdf, 0xa3]))).toBe('webm');
  });
});

const cand = (over: Partial<StreamCandidate> = {}): StreamCandidate => ({
  id: 'c',
  providerId: 'p',
  providerName: 'P',
  url: 'https://h.test/v.mp4',
  protocol: 'progressive',
  label: 'x',
  subtitles: [],
  ...over,
});
const probeOk = (over: Partial<ProbeResult> = {}): ProbeResult => ({ ok: true, verified: 'media', ttfbMs: 200, throughputBps: 2_000_000, bytes: 256000, totalMs: 1200, rangeSupport: true, ...over });

describe('source scoring', () => {
  it('prefers sustainable throughput over a fast first byte', () => {
    const fastButThin = score({ candidate: cand({ bitrate: 1_500_000, height: 480 }), probe: probeOk({ ttfbMs: 30, throughputBps: 700_000 }), networkBps: 0, stability: 0.6, reliability: 0.66 });
    const slowerButFat = score({ candidate: cand({ bitrate: 1_500_000, height: 480 }), probe: probeOk({ ttfbMs: 450, throughputBps: 4_000_000 }), networkBps: 0, stability: 0.6, reliability: 0.66 });
    expect(slowerButFat.total).toBeGreaterThan(fastButThin.total);
  });
  it('penalises sources with a bad playback history', () => {
    const a = score({ candidate: cand(), probe: probeOk(), networkBps: 2e6, stability: 0.7, reliability: 0.9 });
    const b = score({ candidate: cand(), probe: probeOk(), networkBps: 2e6, stability: 0.7, reliability: 0.2 });
    expect(a.total).toBeGreaterThan(b.total);
  });
  it('rates adaptive HLS higher than a single heavy file on a weak link', () => {
    const net = { networkBps: 900_000, stability: 0.3, reliability: 0.66 };
    const hls = score({ candidate: cand({ protocol: 'hls' }), probe: probeOk({ throughputBps: 900_000, variants: [{ bandwidth: 300_000, height: 240, uri: '' }, { bandwidth: 2_500_000, height: 720, uri: '' }] }), ...net });
    const file = score({ candidate: cand({ bitrate: 2_500_000, height: 720 }), probe: probeOk({ throughputBps: 900_000 }), ...net });
    expect(hls.total).toBeGreaterThan(file.total);
  });
  it('crushes failed probes', () => {
    const s = score({ candidate: cand(), probe: probeOk({ ok: false, error: 'HTTP 403' }), networkBps: 5e6, stability: 1, reliability: 1 });
    expect(s.total).toBeLessThan(0.06);
  });
  it('picks the richest rendition that fits', () => {
    const ladder = [{ bandwidth: 300e3, height: 240 }, { bandwidth: 800e3, height: 480 }, { bandwidth: 3e6, height: 1080 }];
    expect(pickRendition(ladder, 1e6)?.height).toBe(480);
    expect(pickRendition(ladder, 100e3)?.height).toBe(240);
    expect(pickRendition(ladder, 10e6, 480)?.height).toBe(480);
  });
  it('reliability reacts to stalls and failures', () => {
    const base = { attempts: 0, successes: 0, failures: 0, stalls: 0, stallSeconds: 0, watchSeconds: 0, startupMsTotal: 0, updatedAt: 0 };
    expect(reliability(base)).toBeCloseTo(0.667, 2);
    expect(reliability({ ...base, attempts: 10, successes: 10, watchSeconds: 600 })).toBeGreaterThan(0.85);
    expect(reliability({ ...base, attempts: 10, successes: 10, watchSeconds: 600, stalls: 20, stallSeconds: 120 })).toBeLessThan(0.6);
  });
});

describe('network monitor', () => {
  it('estimates conservatively and detects sudden drops', () => {
    let t = 0;
    const m = new NetworkMonitor(() => t);
    for (let i = 0; i < 10; i++) {
      t += 1000;
      m.addTransfer(500_000, 1000); // 4 Mb/s
    }
    expect(m.snapshot().bandwidthBps).toBeGreaterThan(3_500_000);
    for (let i = 0; i < 3; i++) {
      t += 1000;
      m.addTransfer(50_000, 1000); // 0.4 Mb/s
    }
    const s = m.snapshot();
    expect(s.bandwidthBps).toBeLessThan(2_000_000); // fast EWMA pulls the min down quickly
    expect(s.suddenDrop).toBe(true);
    expect(s.stability).toBeLessThan(0.7);
  });
  it('ignores tiny transfers as bandwidth samples', () => {
    const m = new NetworkMonitor(() => 0);
    m.addTransfer(2000, 5);
    expect(m.snapshot().samples).toBe(0);
  });
  it('classifies quality', () => {
    expect(classify(false, 1e7, 10)).toBe('offline');
    expect(classify(true, 300_000, 100)).toBe('very-poor');
    expect(classify(true, 5e6, 50)).toBe('good');
  });
});

describe('scheduler and retry', () => {
  it('limits concurrency and runs playback work first', async () => {
    const s = new RequestScheduler(1);
    const order: string[] = [];
    let release!: () => void;
    const gate = new Promise<void>((r) => (release = r));
    const a = s.schedule(async () => { order.push('a'); await gate; }, Priority.Background);
    const b = s.schedule(async () => { order.push('b'); }, Priority.Background);
    const c = s.schedule(async () => { order.push('c'); }, Priority.Playback);
    expect(s.running).toBe(2); // playback gets one slot over the cap
    release();
    await Promise.all([a, b, c]);
    expect(order).toEqual(['a', 'c', 'b']);
  });
  it('backs off exponentially with jitter, capped', () => {
    expect(backoffDelay(0, 400, 8000, () => 0)).toBe(200);
    expect(backoffDelay(3, 400, 8000, () => 1)).toBe(3200);
    expect(backoffDelay(10, 400, 8000, () => 1)).toBe(8000);
  });
  it('does not retry client errors', async () => {
    const fn = vi.fn(async () => { throw new HttpError('nope', 404, 'u'); });
    await expect(withRetry(fn, { retries: 3, baseDelayMs: 1 })).rejects.toThrow('nope');
    expect(fn).toHaveBeenCalledTimes(1);
  });
  it('retries server errors', async () => {
    let n = 0;
    const r = await withRetry(async () => { if (n++ < 2) throw new HttpError('x', 503, 'u'); return 'ok'; }, { retries: 3, baseDelayMs: 1 });
    expect(r).toBe('ok');
  });
});

describe('playback policy', () => {
  const net = (o: any = {}) => ({ bandwidthBps: 2e6, fastBps: 2e6, slowBps: 2e6, rttMs: 100, stability: 0.8, quality: 'fair', online: true, saveData: false, samples: 5, suddenDrop: false, failures: 0, ...o });
  it('buffers deeper on unstable links and respects memory', () => {
    const lowEnd = { memoryGb: 1, cores: 2, lowEnd: true };
    const p = bufferPlan(net({ stability: 0.2 }) as any, lowEnd, PROFILES.balanced);
    expect(p.forwardSec).toBe(45);
    expect(p.maxBytes).toBeLessThanOrEqual(12e6);
    expect(bufferPlan(net() as any, lowEnd, PROFILES['data-saver']).forwardSec).toBe(20);
  });
  it('starts at the lowest rung when bandwidth is unknown', () => {
    expect(startLevelIndex([{ bandwidth: 3e5 }, { bandwidth: 1e6 }], net({ bandwidthBps: 0 }) as any)).toBe(0);
    expect(startLevelIndex([{ bandwidth: 3e5 }, { bandwidth: 1e6 }, { bandwidth: 5e6 }], net({ bandwidthBps: 2e6 }) as any)).toBe(1);
  });
  it('progressive: down on stalls, up only with big headroom', () => {
    const base = { ladderBitrates: [400e3, 1.2e6], currentIndex: 1, bandwidthBps: 2e6, stability: 0.8, recentStalls: 0, bufferAheadSec: 30, secondsSinceSwitch: 120 };
    expect(progressiveAdvice({ ...base, recentStalls: 2 })).toBe('down');
    expect(progressiveAdvice({ ...base, currentIndex: 0, bandwidthBps: 3e6 })).toBe('up');
    expect(progressiveAdvice({ ...base, currentIndex: 0, bandwidthBps: 1.5e6 })).toBe('stay');
    expect(progressiveStartIndex([400e3, 1.2e6], 1.5e6, [240, 480])).toBe(0);
    expect(progressiveStartIndex([400e3, 1.2e6], 3e6, [240, 480])).toBe(1);
  });
});

describe('subtitles', () => {
  it('parses SRT and VTT, keeping basic formatting only', () => {
    const srt = `1\n00:00:01,000 --> 00:00:02,500\n<font color="red">Hello</font> <i>there</i>\n\n2\n00:01:00,000 --> 00:01:02,000\nSecond`;
    const c = parseSubtitles(srt);
    expect(c).toHaveLength(2);
    expect(c[0]).toEqual({ start: 1, end: 2.5, text: 'Hello <i>there</i>' });
    const vtt = `WEBVTT\n\n00:00:03.000 --> 00:00:04.000 align:start\nHi`;
    expect(parseSubtitles(vtt)[0]).toEqual({ start: 3, end: 4, text: 'Hi' });
  });
});

describe('Internet Archive file analysis', () => {
  // Shape copied from https://archive.org/metadata/night_of_the_living_dead_dvd (trimmed)
  const files = [
    { name: 'Night.asr.srt', format: 'SubRip' },
    { name: 'Night.mp4', format: 'h.264', size: '596399542', height: '480', length: '5731.83' },
    { name: 'Night.ogv', format: 'Ogg Video', size: '441276820', height: '300', length: '5731.78' },
    { name: 'VIDEO_TS.mp4', format: 'h.264', size: '879152', height: '480', length: '10.01' },
    { name: 'VIDEO_TS_512Kb.mp4', format: '512Kb MPEG4', size: '721545', height: '240', length: '10.01' },
  ];
  it('groups renditions and drops short extras', () => {
    const g = groupVideos(files);
    expect(g).toHaveLength(1);
    expect(g[0].base).toBe('night');
    expect(baseName('Night_512kb.mp4')).toBe('night');
  });
  it('builds candidates per mirror with a quality ladder and subtitles', () => {
    const meta = { d1: 'dn1.us.archive.org', d2: 'dn2.ca.archive.org', dir: '/0/items/x', files, metadata: { identifier: 'x', title: 'Night' } };
    const c = candidatesFromMetadata('x', meta as any, { kind: 'movie' });
    expect(c).toHaveLength(3); // d1, d2, archive.org/download
    expect(c[0].url).toBe('https://dn1.us.archive.org/0/items/x/Night.mp4');
    expect(c[0].bitrate).toBeGreaterThan(800_000);
    expect(c[0].subtitles[0].format).toBe('srt');
    expect(c[0].variants!.length).toBeGreaterThanOrEqual(1);
  });
  it('detects episode numbers in file names', () => {
    expect(episodeFromName('Show_S02E05_Title')).toEqual({ season: 2, episode: 5 });
    expect(episodeFromName('show episode 7')).toEqual({ episode: 7 });
  });
});

describe('Jellyfin matching', () => {
  const items = [
    { Id: '1', Name: 'Night of the Living Dead', Type: 'Movie', ProductionYear: 1968, ProviderIds: { Tmdb: '10331' } },
    { Id: '2', Name: 'Night of the Living Dead', Type: 'Movie', ProductionYear: 1990, ProviderIds: { Tmdb: '10189' } },
  ];
  it('prefers provider ids, then title + year', () => {
    expect(matchItem(items, { kind: 'movie', title: 'x', tmdbId: 10189 })?.Id).toBe('2');
    expect(matchItem(items, { kind: 'movie', title: 'Night of the Living Dead', year: 1968 })?.Id).toBe('1');
    expect(matchItem(items, { kind: 'movie', title: 'Totally Different' })).toBeNull();
  });
});

describe('direct links', () => {
  it('guesses protocol', () => {
    expect(guessProtocol('https://a/b/master.m3u8?x=1')).toBe('hls');
    expect(guessProtocol('https://a/b/manifest.mpd')).toBe('dash');
    expect(guessProtocol('https://a/b/movie.mp4')).toBe('progressive');
    expect(guessProtocol('https://a/b/x', 'application/vnd.apple.mpegurl')).toBe('hls');
  });
});

describe('search merge and rank', () => {
  const t = (o: Partial<Title>): Title => ({ key: o.key || Math.random().toString(), kind: 'movie', title: 'x', source: 'tmdb', ...o });
  it('merges the same work across sources and keeps every id', () => {
    const merged = mergeTitles([
      { source: 'tmdb', items: [t({ key: 'tmdb:movie:10331', title: 'Night of the Living Dead', year: 1968, tmdbId: 10331, popularity: 20 })] },
      { source: 'ia', items: [t({ key: 'ia:n', title: 'Night of the Living Dead', year: 1968, iaId: 'n', source: 'ia' })] },
      { source: 'jellyfin', items: [t({ key: 'tmdb:movie:10331', title: 'Night of the Living Dead', tmdbId: 10331, jellyfinId: 'j', source: 'jellyfin' })] },
    ]);
    expect(merged).toHaveLength(1);
    expect(merged[0]).toMatchObject({ tmdbId: 10331, iaId: 'n', jellyfinId: 'j', source: 'tmdb' });
    expect(merged[0].sources.sort()).toEqual(['ia', 'jellyfin', 'tmdb']);
  });
  it('ranks close spellings and matching years first', () => {
    const items = mergeTitles([
      { source: 'tmdb', items: [t({ title: 'Interstellar', year: 2014, popularity: 100, tmdbId: 1 }), t({ title: 'Interstate 60', year: 2002, popularity: 5, tmdbId: 2 })] },
    ]);
    const r = rankHits(parseQuery('intersteller'), items);
    expect(r[0].title).toBe('Interstellar');
  });
});

beforeEach(() => vi.restoreAllMocks());
