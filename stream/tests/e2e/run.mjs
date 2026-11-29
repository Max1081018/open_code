// Network-condition benchmark suite. Measures — does not assume — playback under
// slow, high-latency, lossy, unstable, dropping and disconnecting connections.
//
// Players compared under identical conditions:
//   engine    this version's source engine + playback controller
//   before    the previous version (git worktree at BEFORE_REF), same harness API
//   baseline  stock hls.js defaults or a plain <video src>
//
// Bytes are counted by the fixture server (ground truth), CPU and memory come
// from Chrome's Performance domain, buffer health is sampled every second.
//
//   npm run fixtures                       (once)
//   node tests/e2e/run.mjs [--only=a,b] [--no-before] [--quick]
//   BEFORE_ROOT=/path/to/old/stream node tests/e2e/run.mjs
import { spawn, execFileSync } from 'node:child_process';
import { writeFileSync, readFileSync, existsSync, mkdtempSync, symlinkSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { tmpdir } from 'node:os';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';
import { createServer } from '../fixtures/server.mjs';

const require = createRequire(import.meta.url);
const { chromium } = require('playwright');
const here = dirname(fileURLToPath(import.meta.url));
const appRoot = join(here, '..', '..');
const FX = 'http://localhost:4300';
const PORT = { engine: 5174, before: 5175, preview: 4174 };
const arg = (n) => process.argv.find((a) => a.startsWith(`--${n}=`))?.slice(n.length + 3);
const only = (arg('only') || '').split(',').filter(Boolean);
const quick = process.argv.includes('--quick');
const D = (ms) => (quick ? Math.min(ms, 20000) : ms);

const kbit = (k) => (k * 1000) / 8; // CDP wants bytes/s
const KBps = (k) => k * 1000; // kilobytes per second
const NET = {
  fast: { latency: 20, downloadThroughput: kbit(20000), uploadThroughput: kbit(5000) },
  '100KBps': { latency: 150, downloadThroughput: KBps(100), uploadThroughput: KBps(50) },
  '200KBps': { latency: 150, downloadThroughput: KBps(200), uploadThroughput: KBps(80) },
  '300KBps': { latency: 120, downloadThroughput: KBps(300), uploadThroughput: KBps(100) },
  '700KBps': { latency: 80, downloadThroughput: KBps(700), uploadThroughput: KBps(200) },
  '400kbps': { latency: 300, downloadThroughput: kbit(400), uploadThroughput: kbit(200) },
  '700kbps': { latency: 150, downloadThroughput: kbit(700), uploadThroughput: kbit(300) },
  '1.5Mbps': { latency: 100, downloadThroughput: kbit(1500), uploadThroughput: kbit(500) },
  'high-latency': { latency: 1200, downloadThroughput: kbit(3000), uploadThroughput: kbit(1000) },
};

const cand = (id, path, protocol, extra = {}) => ({ id, providerId: id, providerName: id, url: `${FX}/m/${path}`, protocol, label: id, subtitles: [], ...extra });
const hls = (opts = '-', id = 'hls') => cand(id, `${opts}/hls/master.m3u8`, 'hls');
const mp4Ladder = (opts = '-', id = 'mp4') =>
  cand(id, `${opts}/mp4/480p.mp4`, 'progressive', {
    bitrate: 1_000_000,
    height: 480,
    durationSec: 120,
    variants: [
      cand(`${id}-240`, `${opts}/mp4/240p.mp4`, 'progressive', { bitrate: 320_000, height: 240, label: '240p' }),
      cand(`${id}-480`, `${opts}/mp4/480p.mp4`, 'progressive', { bitrate: 1_000_000, height: 480, label: '480p' }),
    ],
  });
const stockHls = (d) => ({ url: `${FX}/m/-/hls/master.m3u8`, protocol: 'hls', durationMs: d });

const scenarios = [
  // ---- the target range: 100–700 KB/s ----
  ...['100KBps', '200KBps', '300KBps', '700KBps'].map((net) => ({
    name: `hls-${net}`,
    group: 'bandwidth',
    what: `HLS ladder (240p 0.33 / 480p 1.05 / 720p 2.45 Mb/s) on ${net.replace('KBps', ' KB/s')}`,
    net,
    engine: { candidates: [hls()], durationMs: D(60000) },
    before: true,
    baseline: stockHls(D(60000)),
  })),
  {
    name: 'data-saver-300KBps',
    group: 'bandwidth',
    what: 'Same 300 KB/s link with the Data saver profile: bytes used vs Automatic',
    net: '300KBps',
    engine: { candidates: [hls()], durationMs: D(60000), profile: 'data-saver' },
  },
  {
    name: 'very-slow-profile-100KBps',
    group: 'bandwidth',
    what: '100 KB/s with the Very slow profile',
    net: '100KBps',
    engine: { candidates: [hls()], durationMs: D(60000), profile: 'very-slow' },
  },
  {
    name: 'progressive-700kbps',
    group: 'bandwidth',
    what: 'MP4-only source (240p/480p files) on 700 kb/s; baseline plays the 480p file directly',
    net: '700kbps',
    engine: { candidates: [mp4Ladder()], durationMs: D(60000) },
    before: true,
    baseline: { url: `${FX}/m/-/mp4/480p.mp4`, protocol: 'progressive', durationMs: D(60000) },
  },
  {
    name: 'slow-3g-hls',
    group: 'bandwidth',
    what: 'HLS on 400 kb/s with 300 ms latency (the previous report’s headline scenario)',
    net: '400kbps',
    engine: { candidates: [hls()], durationMs: D(60000) },
    before: true,
    baseline: stockHls(D(60000)),
  },
  // ---- unreliable networks ----
  {
    name: 'high-latency',
    group: 'unreliable',
    what: 'HLS on 3 Mb/s with 1200 ms latency',
    net: 'high-latency',
    engine: { candidates: [hls()], durationMs: D(40000) },
    before: true,
    baseline: stockHls(D(40000)),
  },
  {
    name: 'packet-loss',
    group: 'unreliable',
    what: '1.5 Mb/s; 20% of segment transfers cut mid-body, up to 1.5 s jitter',
    net: '1.5Mbps',
    engine: { candidates: [hls('fail=0.2,jitter=1500')], durationMs: D(60000) },
    before: true,
    baseline: { url: `${FX}/m/fail=0.2,jitter=1500/hls/master.m3u8`, protocol: 'hls', durationMs: D(60000) },
  },
  {
    name: 'unstable-wifi',
    group: 'unreliable',
    what: 'Bandwidth alternates every 8 s between 300 KB/s and 40 KB/s',
    net: '300KBps',
    schedule: Array.from({ length: 8 }, (_, i) => ({ atMs: 8000 * (i + 1), net: i % 2 ? '300KBps' : { latency: 250, downloadThroughput: KBps(40), uploadThroughput: KBps(20) } })),
    engine: { candidates: [hls()], durationMs: D(70000) },
    before: true,
    baseline: stockHls(D(70000)),
  },
  {
    name: 'bandwidth-drop',
    group: 'unreliable',
    what: '20 Mb/s that collapses to 700 kb/s after 15 s',
    net: 'fast',
    schedule: [{ atMs: 15000, net: '700kbps' }],
    engine: { candidates: [hls()], durationMs: D(60000) },
    before: true,
    baseline: stockHls(D(60000)),
  },
  {
    name: 'disconnect-reconnect',
    group: 'unreliable',
    what: '300 KB/s; connection lost for 20 s after 20 s of playback, then restored',
    net: '300KBps',
    schedule: [{ atMs: 20000, net: 'offline' }, { atMs: 40000, net: '300KBps' }],
    engine: { candidates: [hls()], durationMs: D(70000) },
    before: true,
    baseline: stockHls(D(70000)),
  },
  // ---- sources ----
  {
    name: 'source-selection',
    group: 'sources',
    what: 'Three sources: a fake one serving an HTML error page, a slow one (150 kB/s cap), a good one',
    net: 'fast',
    engine: { candidates: [hls('html', 'fake-html'), hls('rate=150000', 'slow-server'), hls('-', 'good')], durationMs: D(15000) },
    before: true,
  },
  {
    name: 'multi-source-slow',
    group: 'sources',
    what: 'Two equivalent HLS sources on 400 kb/s: the cost of verifying both before the first frame',
    net: '400kbps',
    engine: { candidates: [hls('-', 'mirror-1'), hls('ttfb=200', 'mirror-2')], durationMs: D(40000) },
    before: true,
    baseline: stockHls(D(40000)),
  },
  {
    name: 'source-failure',
    group: 'sources',
    what: 'The playing source starts returning HTTP 503 after 12 s; playback must continue on the other source at the same position',
    net: '1.5Mbps',
    reset: true,
    engine: { candidates: [hls('name=a', 'source-a'), mp4Ladder('name=b', 'source-b')], durationMs: D(60000), killAtMs: 12000, killUrl: `${FX}/control/kill?name=a` },
    before: true,
  },
  // ---- features / device ----
  {
    name: 'subtitles',
    group: 'features',
    what: 'Subtitle fetch, parse and sync offset on an HLS source',
    net: 'fast',
    engine: { candidates: [{ ...hls(), subtitles: [{ id: 's', label: 'EN', lang: 'en', url: `${FX}/m/-/subs.srt`, format: 'srt' }] }], durationMs: 5000, subtitles: true },
  },
  {
    name: 'dash',
    group: 'features',
    what: 'DASH (fMP4, 2 video representations) on 1 Mb/s',
    net: '700kbps',
    engine: { candidates: [cand('dash', '-/dash/manifest.mpd', 'dash')], durationMs: D(40000) },
    before: true,
  },
  {
    name: 'low-end-device',
    group: 'device',
    what: '4x CPU throttling, 200 KB/s, 360x740 viewport, deviceMemory 2 GB',
    net: '200KBps',
    cpu: 4,
    lowMemory: true,
    viewport: { width: 360, height: 740 },
    engine: { candidates: [hls()], durationMs: D(45000) },
    before: true,
    baseline: stockHls(D(45000)),
  },
  {
    name: 'long-session',
    group: 'device',
    what: '5 minutes at 200 KB/s on a looping 2-minute stream: heap growth and stalls over time',
    net: '200KBps',
    engine: { candidates: [hls()], durationMs: quick ? 30000 : 300000, loop: true },
  },
];

// ---------------- infrastructure ----------------

async function startVite(root, port) {
  const p = spawn(process.execPath, [join(appRoot, 'node_modules', 'vite', 'bin', 'vite.js'), '--port', String(port), '--strictPort'], { cwd: root, stdio: ['ignore', 'pipe', 'pipe'], detached: true });
  await new Promise((resolve, reject) => {
    const t = setTimeout(() => reject(new Error(`vite did not start in ${root}`)), 40000);
    p.stdout.on('data', (d) => d.toString().includes('Local') && (clearTimeout(t), resolve()));
    p.on('exit', (c) => reject(new Error(`vite exited ${c}`)));
  });
  return p;
}
function kill(p) {
  try {
    process.kill(-p.pid);
  } catch {
    p?.kill();
  }
}

function beforeRoot() {
  if (process.env.BEFORE_ROOT) return process.env.BEFORE_ROOT;
  const ref = process.env.BEFORE_REF || '6bf8d86';
  const dir = mkdtempSync(join(tmpdir(), 'os-before-'));
  execFileSync('git', ['worktree', 'add', '-f', '--detach', dir, ref], { cwd: appRoot, stdio: 'ignore' });
  symlinkSync(join(appRoot, 'node_modules'), join(dir, 'stream', 'node_modules'));
  return join(dir, 'stream');
}

async function withPage(sc, fn) {
  const browser = await chromium.launch({ args: ['--autoplay-policy=no-user-gesture-required'] });
  const ctx = await browser.newContext({ viewport: sc.viewport || { width: 412, height: 860 } });
  if (sc.lowMemory) await ctx.addInitScript(() => Object.defineProperty(navigator, 'deviceMemory', { get: () => 2 }));
  const page = await ctx.newPage();
  const cdp = await ctx.newCDPSession(page);
  await cdp.send('Network.enable');
  await cdp.send('Performance.enable');
  if (sc.cpu) await cdp.send('Emulation.setCPUThrottlingRate', { rate: sc.cpu });
  const setNet = async (n) => {
    if (n === 'offline') return cdp.send('Network.emulateNetworkConditions', { offline: true, latency: 0, downloadThroughput: 0, uploadThroughput: 0 });
    const c = typeof n === 'string' ? NET[n] : n;
    return cdp.send('Network.emulateNetworkConditions', c ? { offline: false, ...c } : { offline: false, latency: 0, downloadThroughput: -1, uploadThroughput: -1 });
  };
  try {
    return await fn(page, cdp, setNet);
  } finally {
    await browser.close();
  }
}

async function perf(cdp) {
  const { metrics } = await cdp.send('Performance.getMetrics');
  const get = (n) => metrics.find((m) => m.name === n)?.value ?? 0;
  return { heapMB: +(get('JSHeapUsedSize') / 1e6).toFixed(1), taskSec: get('TaskDuration'), scriptSec: get('ScriptDuration') };
}

const fxStats = () => fetch(`${FX}/control/stats`).then((r) => r.json());
const fxReset = () => fetch(`${FX}/control/reset`, { method: 'POST' });

async function runPlayer(sc, mode) {
  const port = mode === 'before' ? PORT.before : PORT.engine;
  return withPage(sc, async (page, cdp, setNet) => {
    await fxReset();
    await page.goto(`http://localhost:${port}/tests/e2e/harness.html`);
    await page.waitForFunction(() => window.harnessReady);
    await page.evaluate(() => window.preload());
    // Buffer-health sampler (works for every player: reads the <video> directly).
    await page.evaluate((loop) => {
      const v = document.querySelector('video');
      if (loop) v.loop = true;
      window.__buf = [];
      setInterval(() => {
        if (!v.currentTime) return;
        let ahead = 0;
        for (let i = 0; i < v.buffered.length; i++) if (v.buffered.start(i) <= v.currentTime + 0.25 && v.buffered.end(i) >= v.currentTime) ahead = v.buffered.end(i) - v.currentTime;
        window.__buf.push(ahead);
      }, 1000);
    }, !!sc.engine.loop);
    await setNet(sc.net);
    const p0 = await perf(cdp);
    const t0 = Date.now();
    const timers = (sc.schedule || []).map((s) => setTimeout(() => setNet(s.net).catch(() => {}), s.atMs));
    const m = mode === 'baseline' ? await page.evaluate((o) => window.runBaseline(o), sc.baseline) : await page.evaluate((o) => window.runEngine(o), sc.engine);
    timers.forEach(clearTimeout);
    const wall = (Date.now() - t0) / 1000;
    const p1 = await perf(cdp);
    const st = await fxStats();
    const buf = await page.evaluate(() => window.__buf);
    const q = await page.evaluate(() => {
      const pq = document.querySelector('video').getVideoPlaybackQuality?.();
      return { dropped: pq?.droppedVideoFrames, total: pq?.totalVideoFrames };
    });
    const played = m.played || 0;
    return {
      ...m,
      ...q,
      bytes: st.bytes,
      // Media bits per second of content actually played.
      bitsPerPlayedSec: played > 0 ? Math.round((st.bytes * 8) / played) : null,
      bufAvg: buf.length ? +(buf.reduce((a, b) => a + b, 0) / buf.length).toFixed(1) : null,
      bufMin: buf.length ? +Math.min(...buf).toFixed(1) : null,
      cpuPct: +(((p1.taskSec - p0.taskSec) / wall) * 100).toFixed(1),
      heapMB: p1.heapMB,
      heapStartMB: p0.heapMB,
    };
  });
}

// ---------------- app-level scenarios (real UI, production build) ----------------

async function appStartup() {
  const out = {};
  for (const [label, net, cpu] of [
    ['fast', 'fast', 1],
    ['200KBps + 4x CPU', '200KBps', 4],
    ['100KBps + 4x CPU', '100KBps', 4],
  ]) {
    out[label] = await withPage({ cpu, viewport: { width: 393, height: 851 } }, async (page, cdp, setNet) => {
      await setNet(net);
      let bytes = 0;
      cdp.on('Network.loadingFinished', (e) => (bytes += e.encodedDataLength));
      const t0 = Date.now();
      await page.goto(`http://localhost:${PORT.preview}/#/library`, { waitUntil: 'commit' });
      await page.waitForSelector('.tabbar', { timeout: 60000 });
      const interactive = Date.now() - t0;
      const paint = await page.evaluate(() => {
        const fcp = performance.getEntriesByName('first-contentful-paint')[0];
        const nav = performance.getEntriesByType('navigation')[0];
        return { fcp: fcp ? Math.round(fcp.startTime) : null, dcl: nav ? Math.round(nav.domContentLoadedEventEnd) : null };
      });
      const p = await perf(cdp);
      return { firstContentfulPaintMs: paint.fcp, domContentLoadedMs: paint.dcl, appInteractiveMs: interactive, transferredKB: Math.round(bytes / 1024), heapMB: p.heapMB };
    });
  }
  return out;
}

async function appDisconnect() {
  return withPage({ name: 'app-disconnect' }, async (page, cdp, setNet) => {
    const url = `${FX}/m/-/hls/master.m3u8`;
    const t0 = Date.now();
    await page.goto(`http://localhost:${PORT.engine}/#/play?url=${encodeURIComponent(url)}`);
    await setNet('1.5Mbps');
    await page.waitForFunction(() => document.querySelector('video')?.currentTime > 0.3, null, { timeout: 60000 });
    const ttff = Date.now() - t0;
    await page.waitForTimeout(15000);
    await setNet('offline');
    await page.waitForTimeout(25000);
    const during = await page.evaluate(() => ({ t: document.querySelector('video').currentTime, text: document.querySelector('.center-status')?.textContent || '' }));
    await setNet('1.5Mbps');
    const tBack = Date.now();
    await page.waitForFunction((t) => document.querySelector('video').currentTime > t + 2, during.t, { timeout: 60000 });
    return { ttffMs: ttff, positionWhenOffline: +during.t.toFixed(1), offlineUi: during.text.slice(0, 100), recoverMs: Date.now() - tBack };
  });
}

async function appControls() {
  return withPage({ name: 'app-controls' }, async (page) => {
    await page.goto(`http://localhost:${PORT.engine}/#/play?url=${encodeURIComponent(`${FX}/m/-/hls/master.m3u8`)}`);
    await page.waitForFunction(() => document.querySelector('video')?.currentTime > 0.5, null, { timeout: 30000 });
    await page.mouse.move(200, 300);
    await page.click('.bottom-ui .chip-btn:has-text("Auto")');
    await page.click('.menu .opts button:has-text("240p")');
    await page.waitForFunction(() => document.querySelector('video').videoHeight === 240, null, { timeout: 20000 });
    await page.mouse.move(210, 310);
    await page.click('.bottom-ui .chip-btn:has-text("1×")');
    await page.click('.menu .opts button:has-text("1.5×")');
    const rate = await page.evaluate(() => document.querySelector('video').playbackRate);
    const t1 = await page.evaluate(() => document.querySelector('video').currentTime);
    await page.keyboard.press('l');
    await page.waitForTimeout(400);
    const t2 = await page.evaluate(() => document.querySelector('video').currentTime);
    // Android back button closes an open menu before leaving the player.
    await page.mouse.move(220, 320);
    await page.click('.bottom-ui .chip-btn:has-text("Source")');
    await page.waitForTimeout(300); // a person reaching for the Back button
    await page.evaluate(() => history.back()); // what the Android back button does
    await page.waitForTimeout(600);
    const stillInPlayer = await page.evaluate(() => !!document.querySelector('.player') && !document.querySelector('.menu'));
    return { manualQualityHeight: 240, playbackRate: rate, keyboardSeekDelta: +(t2 - t1).toFixed(1), backClosesMenuNotPlayer: stillInPlayer };
  });
}

async function appOfflineDownload() {
  return withPage({ name: 'offline-download' }, async (page) => {
    await fxReset();
    const url = `${FX}/m/rate=400000/mp4/240p.mp4`;
    await page.goto(`http://localhost:${PORT.engine}/#/library/downloads`);
    await page.waitForSelector('.page-title');
    // Start, interrupt and resume a download (Range), through the app's own module.
    const r = await page.evaluate(async (u) => {
      const d = await import('/src/core/offline/downloads.ts');
      const id = `video:url:${u}`;
      const p = d.startDownload({ id, url: u, kind: 'video', title: 'Fixture 240p', mime: 'video/mp4', ref: { key: `url:${u}` } });
      await new Promise((r) => setTimeout(r, 2500));
      d.pauseDownload(id);
      await p;
      const paused = d.downloads.get()[id];
      await new Promise((r) => setTimeout(r, 300));
      const t0 = performance.now();
      d.resumeDownload(id);
      while (d.downloads.get()[id].state !== 'done' && d.downloads.get()[id].state !== 'error') await new Promise((r) => setTimeout(r, 200));
      const done = d.downloads.get()[id];
      return { pausedAtBytes: paused.bytes, state: paused.state, finalState: done.state, totalBytes: done.total, resumeMs: Math.round(performance.now() - t0), error: done.error };
    }, url);
    const st = await fxStats();
    // Now make the media host unreachable and play through the normal player:
    // only the downloaded copy (offline provider) can satisfy it.
    await page.route('http://localhost:4300/**', (rt) => rt.abort('internetdisconnected'));
    await page.goto(`http://localhost:${PORT.engine}/#/play?url=${encodeURIComponent(url)}`);
    await page.waitForFunction(() => document.querySelector('video')?.currentTime > 1, null, { timeout: 30000 });
    const src = await page.evaluate(() => document.querySelector('video').currentSrc.slice(0, 5));
    return { ...r, serverBytesTotal: st.bytes, playedOfflineFrom: src };
  });
}

/** Universal link player: paste-anywhere → inspector → the right player. */
async function appLinks() {
  return withPage({ name: 'links' }, async (page) => {
    const out = {};
    await page.goto(`http://localhost:${PORT.engine}/#/library`);
    await page.waitForSelector('.page-title');
    // Paste a link anywhere (not in a text field).
    const t0 = Date.now();
    await page.evaluate((u) => {
      const dt = new DataTransfer();
      dt.setData('text/plain', u);
      document.body.dispatchEvent(new ClipboardEvent('paste', { clipboardData: dt, bubbles: true }));
    }, `${FX}/m/-/hls/master.m3u8`);
    await page.waitForFunction(() => document.querySelector('video')?.currentTime > 0.3, null, { timeout: 30000 });
    out.pasteHlsToFirstFrameMs = Date.now() - t0;
    out.hlsRoute = (await page.evaluate(() => location.hash)).slice(0, 12);
    // Audio link → music player.
    await page.goto(`http://localhost:${PORT.engine}/#/link?url=${encodeURIComponent(`${FX}/m/-/audio.mp3`)}`);
    await page.waitForFunction(() => document.querySelector('audio')?.currentTime > 0.3, null, { timeout: 30000 });
    out.audioRoute = await page.evaluate(() => location.hash);
    // Inspector details for a link with problems.
    await page.goto(`http://localhost:${PORT.engine}/#/link?url=${encodeURIComponent(`${FX}/m/html/hls/master.m3u8`)}`);
    await page.waitForSelector('.link-report', { timeout: 20000 });
    out.htmlLinkMessage = (await page.locator('.link-report').innerText()).split('\n').slice(0, 2).join(' / ');
    await page.goto(`http://localhost:${PORT.engine}/#/link?url=${encodeURIComponent('javascript:alert(1)')}`);
    await page.waitForSelector('.link-report', { timeout: 20000 });
    out.unsafeLinkMessage = (await page.locator('.link-report').innerText()).split('\n').slice(0, 2).join(' / ');
    return out;
  });
}

/** Download manager on a hostile link: throttled, 30% of transfers cut mid-body. */
async function appDownloadsV2() {
  return withPage({ name: 'downloads-v2' }, async (page) => {
    await fxReset();
    await page.goto(`http://localhost:${PORT.engine}/#/library/downloads`);
    await page.waitForSelector('.page-title');
    const url = `${FX}/m/rate=600000,fail=0.3/mp4/240p.mp4`;
    const r = await page.evaluate(async (u) => {
      const d = await import('/src/core/offline/downloads.ts');
      const t0 = performance.now();
      const id1 = await d.startDownload({ id: 'video:test-a', url: u, kind: 'video', title: 'Flaky 240p', mime: 'video/mp4', ref: { key: 'url:' + u } });
      // Same file requested again (another screen / double tap): must not download twice.
      const id2 = await d.startDownload({ id: 'video:test-b', url: u, kind: 'video', title: 'Flaky 240p again', mime: 'video/mp4' });
      let maxSpeed = 0;
      let sawEta = false;
      while (!['done', 'error'].includes(d.downloads.get()[id1].state)) {
        const e = d.downloads.get()[id1];
        maxSpeed = Math.max(maxSpeed, e.speed || 0);
        if (e.speed && e.total) sawEta = true;
        await new Promise((r) => setTimeout(r, 250));
      }
      const e = d.downloads.get()[id1];
      // Server-side byte count for this file alone (before the cancel test below).
      const served = (await (await fetch('http://localhost:4300/control/stats')).json()).bytes;
      // Cancel: start another and cancel it half-way.
      const u2 = u.replace('240p', '480p');
      await d.startDownload({ id: 'video:test-c', url: u2, kind: 'video', title: 'Cancel me' });
      await new Promise((r) => setTimeout(r, 1500));
      await d.cancelDownload('video:test-c');
      return { servedForFile: served, state: e.state, error: e.error, totalBytes: e.total, ms: Math.round(performance.now() - t0), dedupSameId: id1 === id2, entries: Object.keys(d.downloads.get()).length, maxSpeedKBps: Math.round(maxSpeed / 1000), sawEta, resumable: e.resumable, history: d.downloads.history().map((h) => h.outcome) };
    }, url);
    const st = await fxStats();
    // Overhead = bytes the server sent for this file beyond its size (re-fetched after cuts).
    return { ...r, serverSentBytesInclCancelTest: st.bytes, cutConnections: st.cut, retryOverheadPct: r.totalBytes ? +(((r.servedForFile - r.totalBytes) / r.totalBytes) * 100).toFixed(1) : null };
  });
}

/** Sources page: providers listed with health from real pings. */
async function appSources() {
  return withPage({ name: 'sources', viewport: { width: 393, height: 851 } }, async (page) => {
    await page.goto(`http://localhost:${PORT.engine}/#/sources`);
    await page.waitForSelector('.src-card');
    await page.waitForTimeout(6000);
    const cards = await page.locator('.src-card').evaluateAll((els) => els.map((e) => ({ name: e.querySelector('b')?.textContent, state: [...e.classList].find((c) => c.startsWith('st-')), metrics: e.querySelector('.src-metrics')?.textContent?.trim().slice(0, 60) })));
    return { providers: cards };
  });
}

async function searchTiming() {
  return withPage({ name: 'search' }, async (page) => {
    await page.goto(`http://localhost:${PORT.engine}/#/`);
    await page.waitForTimeout(4000); // home rows populate the local title index
    const t0 = Date.now();
    await page.goto(`http://localhost:${PORT.engine}/#/search?q=night%20of%20the%20living%20dead`);
    await page.waitForSelector('.grid .card', { timeout: 30000 });
    const online = Date.now() - t0;
    const firstHits = await page.evaluate(() => window.__firstSearchMs);
    const idx = await page.evaluate(async () => {
      const m = await import('/src/core/offline/titleIndex.ts');
      const s = await import('/src/core/metadata/search.ts');
      const t = await import('/src/core/text.ts');
      const pool = await m.indexedTitles();
      const t0 = performance.now();
      const hits = s.rankHits(t.parseQuery('nite of the livng'), pool.map((x) => ({ ...x, sources: ['saved'] })));
      return { indexed: pool.length, ms: +(performance.now() - t0).toFixed(1), top: hits[0]?.title };
    });
    return { onlineSearchToResultsMs: online, firstResultsRenderedMs: firstHits ? Math.round(firstHits) : null, offlineIndex: idx };
  });
}

// ---------------- main ----------------

const fmt = (x, d = 0) => (x == null || Number.isNaN(x) ? '—' : typeof x === 'number' ? x.toFixed(d) : x);
const kb = (b) => (b == null ? '—' : b > 1e6 ? `${(b / 1e6).toFixed(1)} MB` : `${Math.round(b / 1e3)} KB`);

async function main() {
  const fx = createServer().listen(4300);
  const procs = [];
  const results = [];
  const wantBefore = !process.argv.includes('--no-before');
  try {
    procs.push(await startVite(appRoot, PORT.engine));
    if (wantBefore) procs.push(await startVite(beforeRoot(), PORT.before));
    execFileSync(process.execPath, [join(appRoot, 'node_modules', 'vite', 'bin', 'vite.js'), 'build'], { cwd: appRoot, stdio: 'ignore' });
    procs.push(spawn(process.execPath, [join(appRoot, 'node_modules', 'vite', 'bin', 'vite.js'), 'preview', '--port', String(PORT.preview), '--strictPort'], { cwd: appRoot, stdio: 'ignore', detached: true }));
    await new Promise((r) => setTimeout(r, 1500));
    for (const sc of scenarios) {
      if (only.length && !only.includes(sc.name)) continue;
      const r = { name: sc.name, group: sc.group, what: sc.what, net: sc.net };
      for (const mode of ['engine', 'before', 'baseline']) {
        if (mode === 'before' && (!sc.before || !wantBefore)) continue;
        if (mode === 'baseline' && !sc.baseline) continue;
        process.stdout.write(`▶ ${sc.name} [${mode}] … `);
        try {
          r[mode] = await runPlayer(sc, mode);
          const m = r[mode];
          console.log(`ttff=${fmt(m.ttffMs)}ms stalls=${m.stalls} (${fmt(m.stallMs / 1000, 1)}s) bytes=${kb(m.bytes)} played=${fmt(m.played, 1)}s cpu=${m.cpuPct}%`);
        } catch (e) {
          r[mode] = { error: String(e.message || e) };
          console.log('ERROR', e.message);
        }
      }
      results.push(r);
    }
    for (const [name, fn] of [
      ['app-startup', appStartup],
      ['app-disconnect', appDisconnect],
      ['app-controls', appControls],
      ['app-offline-download', appOfflineDownload],
      ['search', searchTiming],
      ['app-links', appLinks],
      ['app-downloads-v2', appDownloadsV2],
      ['app-sources', appSources],
    ]) {
      if (only.length && !only.includes(name)) continue;
      process.stdout.write(`▶ ${name} … `);
      try {
        const r = await fn();
        results.push({ name, app: r });
        console.log(JSON.stringify(r));
      } catch (e) {
        results.push({ name, error: String(e.message || e) });
        console.log('ERROR', e.message);
      }
    }
  } finally {
    procs.forEach(kill);
    fx.close();
  }
  let final = results;
  if (only.length && process.argv.includes('--merge') && existsSync(join(here, 'results.json'))) {
    // Re-run a few scenarios and fold them into the full report.
    const prev = JSON.parse(readFileSync(join(here, 'results.json'), 'utf8'));
    final = prev.map((r) => results.find((x) => x.name === r.name) || r);
  }
  const full = !only.length || process.argv.includes('--merge');
  writeFileSync(join(here, full ? 'results.json' : 'results.partial.json'), JSON.stringify(final, null, 2));
  if (full) writeFileSync(join(here, 'REPORT.md'), report(final));
  console.log(full ? 'wrote tests/e2e/REPORT.md' : 'wrote tests/e2e/results.partial.json');
}

function row(name, label, m) {
  if (!m) return null;
  if (m.error) return `| ${name} | ${label} | error: ${m.error} |||||||||`;
  return `| ${name} | ${label} | ${m.ttffMs != null ? `${fmt(m.ttffMs)} ms` : 'never'} | ${m.stalls} | ${fmt(m.stallMs / 1000, 1)} s | ${fmt(m.played, 1)} | ${kb(m.bytes)} | ${m.bitsPerPlayedSec ? `${Math.round(m.bitsPerPlayedSec / 1000)} kb/s` : '—'} | ${[...new Set(m.heights)].join('→') || '—'} | ${fmt(m.bufAvg, 1)} / ${fmt(m.bufMin, 1)} s | ${fmt(m.cpuPct, 1)}% | ${fmt(m.heapMB, 1)} |`;
}

function report(results) {
  const L = [
    '# Network-condition benchmark report',
    '',
    `Generated ${new Date().toISOString()} by \`node tests/e2e/run.mjs\`. Real Chromium (Playwright) playing ffmpeg-generated media; the network is shaped with Chrome DevTools Protocol throttling plus server-side fault injection. Fixture: 120 s, 24 fps test pattern; HLS ladder 240p (0.33 Mb/s) / 480p (1.05 Mb/s) / 720p (2.45 Mb/s); MP4 files at 240p and 480p.`,
    '',
    '- **engine**: this version. **before**: the previous version (commit 6bf8d86) run through the same harness. **baseline**: stock `hls.js` defaults or a plain `<video src>`.',
    '- **Bytes** are counted by the media server, so they are ground truth. **Bits per played second** = bytes × 8 ÷ seconds of content actually played (it includes read-ahead buffer).',
    '- **Buffer** = average / minimum seconds buffered ahead, sampled each second after the first frame. **CPU** = main-thread busy time ÷ wall time (Chrome Performance.TaskDuration).',
    '- Single runs in a shared container: treat differences of a few hundred ms or a few % as noise.',
    '',
  ];
  const groups = [
    ['bandwidth', 'Bandwidth: 100–700 KB/s and below'],
    ['unreliable', 'Unreliable networks'],
    ['sources', 'Source selection and failover'],
    ['features', 'Features'],
    ['device', 'Low-end device and long sessions'],
  ];
  for (const [g, title] of groups) {
    const rs = results.filter((r) => r.group === g);
    if (!rs.length) continue;
    L.push(`## ${title}`, '', '| Scenario | Player | First frame | Stalls | Stalled | Played (s) | Bytes | Bits / played s | Renditions | Buffer avg / min | CPU | Heap MB |', '|---|---|---|---|---|---|---|---|---|---|---|---|');
    for (const r of rs) for (const mode of ['engine', 'before', 'baseline']) {
      const line = row(r.name, mode, r[mode]);
      if (line) L.push(line);
    }
    L.push('');
  }
  L.push('## App-level measurements', '');
  for (const r of results.filter((x) => x.app || (x.error && !x.group))) {
    L.push(`### ${r.name}`, '');
    if (r.error) L.push(`Error: ${r.error}`, '');
    else L.push('```json', JSON.stringify(r.app, null, 2), '```', '');
  }
  L.push('## Scenario details', '');
  for (const r of results.filter((x) => x.group)) {
    L.push(`### ${r.name}`, '', `${r.what}.`, '');
    const e = r.engine || {};
    if (e.ranking) L.push('Source ranking after verification:', '', ...e.ranking.map((x) => `- \`${x.id}\`: ${x.status}${x.score != null ? `, score ${(x.score * 100).toFixed(0)}` : ''}${x.error ? ` — ${x.error}` : ''}`), '');
    if (e.failovers?.length) L.push('Failovers:', '', ...e.failovers.map((f) => `- ${f.from} → ${f.to ?? 'none'} (${f.reason}); position ${fmt(f.posBefore, 1)} s → resumed at ${fmt(f.posAfter, 1)} s after ${fmt(f.recoverMs)} ms`), '');
    if (e.cues != null) L.push(`Subtitle cues loaded: ${e.cues}`, '');
    if (e.log?.length) L.push('<details><summary>Engine log</summary>', '', '```', ...e.log.slice(-25), '```', '</details>', '');
  }
  return L.join('\n');
}

main().catch((e) => {
  console.error(e);
  process.exit(1);
});
