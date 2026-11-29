import { describe, it, expect, beforeAll, afterAll } from 'vitest';
import http from 'node:http';
import type { AddressInfo } from 'node:net';
import { sanitizeUrl, redactUrl, inspectLink, isLocalHost } from '../../src/core/links/inspect';
import { commonsCandidates, commonsLicenceAllowsCopy, commonsTitleName, nasaCandidates } from '../../src/core/providers/libraries';
import { matchPlex, plexToTitle } from '../../src/core/providers/plex';
import { mbHeaders, mbKeyParam } from '../../src/core/providers/jellyfin';
import { addServer, removeServer, splitRef, allServers } from '../../src/core/servers/servers';
import { registry, enabledProviders, setEnabled, recordHealth, health } from '../../src/core/providers/registry';

describe('URL safety', () => {
  it('accepts http(s) only and moves embedded credentials into a header', () => {
    expect(sanitizeUrl('javascript:alert(1)').error).toMatch(/can't be played/);
    expect(sanitizeUrl('file:///etc/passwd').error).toBeTruthy();
    expect(sanitizeUrl('not a url').error).toBeTruthy();
    const s = sanitizeUrl('https://alice:s3cret@media.example/v.mp4');
    expect(s.url).toBe('https://media.example/v.mp4');
    expect(s.authHeader).toBe(`Basic ${btoa('alice:s3cret')}`);
  });
  it('redacts tokens before showing a link', () => {
    expect(redactUrl('https://cdn.example/v.m3u8?token=abc&x=1&Signature=zz')).toBe('https://cdn.example/v.m3u8?token=%E2%80%A2%E2%80%A2%E2%80%A2&x=1&Signature=%E2%80%A2%E2%80%A2%E2%80%A2');
  });
  it('recognises home-network hosts', () => {
    expect(isLocalHost('192.168.1.20')).toBe(true);
    expect(isLocalHost('nas.local')).toBe(true);
    expect(isLocalHost('example.com')).toBe(false);
  });
});

describe('link inspector', () => {
  let srv: http.Server;
  let base = '';
  const routes: Record<string, [number, string, string]> = {
    '/master.m3u8': [200, 'application/vnd.apple.mpegurl', '#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="English",LANGUAGE="en",URI="a/en.m3u8"\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="Deutsch",LANGUAGE="de",URI="a/de.m3u8"\n#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="s",NAME="English",LANGUAGE="en",URI="s/en.m3u8"\n#EXT-X-STREAM-INF:BANDWIDTH=400000,RESOLUTION=426x240,CODECS="avc1.42c015,mp4a.40.2",AUDIO="a"\nv240.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=854x480,CODECS="avc1.4d401e,mp4a.40.2",AUDIO="a"\nv480.m3u8\n'],
    '/v240.m3u8': [200, 'application/vnd.apple.mpegurl', '#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\ns0.ts\n#EXTINF:4,\ns1.ts\n#EXT-X-ENDLIST\n'],
    '/live.m3u8': [200, 'application/vnd.apple.mpegurl', '#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\ns0.ts\n'],
    '/radio.m3u8': [200, 'application/vnd.apple.mpegurl', '#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=64000,CODECS="mp4a.40.5"\nr.m3u8\n'],
    '/drm.m3u8': [200, 'application/vnd.apple.mpegurl', '#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI="skd://x",KEYFORMAT="com.apple.streamingkeydelivery"\n#EXTINF:4,\ns0.ts\n'],
    '/page.mp4': [200, 'text/html', '<!doctype html><html><body>Sign in</body></html>'],
    '/private.m3u8': [401, 'text/plain', 'auth required'],
    '/gone.mp4': [404, 'text/plain', 'nope'],
    '/manifest.mpd': [200, 'application/dash+xml', '<?xml version="1.0"?><MPD type="static" mediaPresentationDuration="PT10M"><Period><AdaptationSet contentType="video"><Representation bandwidth="300000" height="240" codecs="vp09.00.10.08"/><Representation bandwidth="900000" height="480" codecs="vp09.00.10.08"/></AdaptationSet><AdaptationSet contentType="audio" lang="en"><Representation bandwidth="64000" codecs="opus"/></AdaptationSet></Period></MPD>'],
  };
  beforeAll(async () => {
    srv = http.createServer((req, res) => {
      const r = routes[req.url!.split('?')[0]];
      if (!r) return res.writeHead(404).end();
      res.writeHead(r[0], { 'Content-Type': r[1], 'Access-Control-Allow-Origin': '*' }).end(r[2]);
    });
    await new Promise<void>((ok) => srv.listen(0, ok));
    base = `http://127.0.0.1:${(srv.address() as AddressInfo).port}`;
  });
  afterAll(() => srv.close());

  it('reads qualities, audio tracks and subtitles from an HLS master', async () => {
    const r = await inspectLink(`${base}/master.m3u8`);
    expect(r.ok).toBe(true);
    expect(r.kind).toBe('video');
    expect(r.levels.map((l) => l.height)).toEqual([240, 480]);
    expect(r.audioTracks.map((a) => a.lang)).toEqual(['en', 'de']);
    expect(r.subtitles).toHaveLength(1);
    expect(r.live).toBe(false);
    expect(r.durationSec).toBe(8);
  });
  it('detects live streams and audio-only streams', async () => {
    expect((await inspectLink(`${base}/live.m3u8`)).live).toBe(true);
    expect((await inspectLink(`${base}/radio.m3u8`)).kind).toBe('audio');
  });
  it('reads a DASH manifest', async () => {
    const r = await inspectLink(`${base}/manifest.mpd`);
    expect(r.ok).toBe(true);
    expect(r.levels.map((l) => l.height)).toEqual([240, 480]);
    expect(r.audioTracks[0].lang).toBe('en');
    expect(r.durationSec).toBe(600);
  });
  it('refuses DRM, web pages and dead links with a clear reason', async () => {
    expect((await inspectLink(`${base}/drm.m3u8`)).error).toMatch(/DRM/);
    expect((await inspectLink(`${base}/page.mp4`)).error).toMatch(/web page/);
    expect((await inspectLink(`${base}/gone.mp4`)).error).toMatch(/doesn't exist/);
    const a = await inspectLink(`${base}/private.m3u8`);
    expect(a.needsAuth).toBe(true);
  });
});

// Real response shape (trimmed) from commons.wikimedia.org for File:Nosferatu (1922).webm
const NOSFERATU = {
  url: 'https://upload.wikimedia.org/wikipedia/commons/7/78/Nosferatu_%281922%29.webm',
  size: 5027286483,
  mime: 'video/webm',
  duration: 5672,
  extmetadata: { LicenseShortName: { value: 'Public domain' } },
  derivatives: [
    { type: 'application/dash+xml', width: 1440, height: 1080, bandwidth: -1, src: 'https://upload.wikimedia.org/x/Nosferatu.webm.3x1080p.vp9.mpd' },
    { type: 'video/webm; codecs="vp9, opus"', width: 320, height: 240, bandwidth: 175528, src: 'https://upload.wikimedia.org/x/Nosferatu.webm.240p.vp9.webm' },
    { type: 'video/quicktime; codecs="mp4v"', width: 480, height: 360, bandwidth: 800608, src: 'https://upload.wikimedia.org/x/Nosferatu.webm.360p.mpeg4.mov' },
    { type: 'video/webm; codecs="vp9, opus"', width: 640, height: 480, bandwidth: 634928, src: 'https://upload.wikimedia.org/x/Nosferatu.webm.480p.vp9.webm' },
    { type: 'video/webm; codecs="vp9, opus"', width: 1440, height: 1080, bandwidth: 3166296, src: 'https://upload.wikimedia.org/x/Nosferatu.webm.1080p.vp9.webm' },
  ],
};

describe('free libraries', () => {
  it('turns Commons derivatives into a bitrate ladder, a DASH source and licensed downloads', () => {
    const c = commonsCandidates('File:Nosferatu (1922).webm', NOSFERATU as any);
    const ladder = c.find((x) => x.id.endsWith(':ladder'))!;
    expect(ladder.variants!.map((v) => v.bitrate)).toEqual([175528, 634928, 3166296]); // QuickTime dropped
    expect(ladder.variants![0].download?.permission).toBe('Public domain');
    expect(ladder.variants![0].download?.sizeBytes).toBe(Math.round((5672 * 175528) / 8));
    expect(c.find((x) => x.protocol === 'dash')).toBeTruthy();
    expect(commonsTitleName('File:Nosferatu_(1922).webm')).toBe('Nosferatu (1922)');
    expect(commonsLicenceAllowsCopy('CC BY-SA 4.0')).toBe(true);
    expect(commonsLicenceAllowsCopy('Fair use')).toBe(false);
  });
  it('orders NASA renditions smallest first and upgrades to https', () => {
    const c = nasaCandidates('X', ['http://images-assets.nasa.gov/video/X/X~orig.mp4', 'http://images-assets.nasa.gov/video/X/X.vtt', 'http://images-assets.nasa.gov/video/X/X~mobile.mp4']);
    expect(c[0].variants!.map((v) => v.label)).toEqual(['mobile', 'Original']);
    expect(c[0].url.startsWith('https://')).toBe(true);
    expect(c[0].download).toBeUndefined(); // no CORS on NASA media: streaming only
  });
});

describe('personal servers', () => {
  it('uses each server family’s auth scheme', () => {
    expect(mbHeaders('jellyfin', 'T').Authorization).toMatch(/^MediaBrowser .*Token="T"/);
    const e = mbHeaders('emby', 'T');
    expect(e['X-Emby-Token']).toBe('T');
    expect(e['X-Emby-Authorization']).toMatch(/^Emby /);
    expect(mbKeyParam({ kind: 'emby', token: 'k' } as any)).toBe('api_key=k');
    expect(mbKeyParam({ kind: 'jellyfin', token: 'k' } as any)).toBe('ApiKey=k');
  });
  it('matches Plex items by TMDB guid, then title + year', () => {
    const items = [
      { ratingKey: '1', key: '/library/metadata/1', type: 'movie', title: 'Dracula', year: 1931, Guid: [{ id: 'tmdb://138' }] },
      { ratingKey: '2', key: '/library/metadata/2', type: 'movie', title: 'Dracula', year: 1992, Guid: [{ id: 'tmdb://6114' }] },
    ];
    expect(matchPlex(items as any, { kind: 'movie', title: 'x', tmdbId: 6114 })?.ratingKey).toBe('2');
    expect(matchPlex(items as any, { kind: 'movie', title: 'Dracula', year: 1931 })?.ratingKey).toBe('1');
    const s = { id: 'p1', kind: 'plex', name: 'Home', baseUrl: 'https://h.plex.direct:32400', token: 't', addedAt: 0 } as any;
    expect(plexToTitle(s, items[0] as any).plexId).toBe('p1/1');
  });
  it('keeps several servers, each its own provider, and resolves legacy references', () => {
    const a = addServer({ kind: 'jellyfin', name: 'Living room', baseUrl: 'https://jf.home', token: 't1', userId: 'u1' });
    const b = addServer({ kind: 'emby', name: 'Cabin', baseUrl: 'https://emby.cabin', token: 't2', userId: 'u2' });
    expect(registry().filter((r) => r.info.kind === 'server').map((r) => r.adapter.id)).toEqual([`server:${a.id}`, `server:${b.id}`]);
    expect(splitRef(`${b.id}/abc`, 'mb')).toMatchObject({ itemId: 'abc', server: { id: b.id } });
    expect(splitRef('legacyItem', 'mb').server?.id).toBe(a.id); // pre-multi-server data → first server
    setEnabled(`server:${b.id}`, false);
    expect(enabledProviders().map((p) => p.id)).not.toContain(`server:${b.id}`);
    removeServer(a.id);
    removeServer(b.id);
    expect(allServers()).toHaveLength(0);
  });
  it('tracks provider health with a failure streak', () => {
    recordHealth('nasa', false, undefined, 'HTTP 503');
    recordHealth('nasa', false, undefined, 'HTTP 503');
    expect(health.get().nasa.streak).toBe(2);
    recordHealth('nasa', true, 120);
    expect(health.get().nasa).toMatchObject({ streak: 0, latencyMs: 120, oks: 1, checks: 3 });
  });
});
