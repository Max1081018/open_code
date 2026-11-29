// Network-condition test suite. Measures — does not assume — how playback behaves
// under slow, high-latency, lossy, dropping and disconnecting connections, and
// compares the engine with a straightforward baseline player where that is
// meaningful. Writes tests/e2e/results.json and tests/e2e/REPORT.md.
//
//   node tests/fixtures/make-fixtures.mjs   (once)
//   node tests/e2e/run.mjs [--only name,name] [--online]
import { spawn } from 'node:child_process';
import { writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';
import { createServer } from '../fixtures/server.mjs';

const require = createRequire(import.meta.url);
const { chromium } = require('playwright');
const here = dirname(fileURLToPath(import.meta.url));
const appRoot = join(here, '..', '..');
const FX = 'http://localhost:4300';
const APP = 'http://localhost:5174';
const only = (process.argv.find((a) => a.startsWith('--only=')) || '').slice(7).split(',').filter(Boolean);

const kbps = (k) => (k * 1000) / 8; // CDP wants bytes/s
const NET = {
  none: null,
  '3g-slow': { latency: 300, downloadThroughput: kbps(400), uploadThroughput: kbps(200) },
  '700k': { latency: 150, downloadThroughput: kbps(700), uploadThroughput: kbps(300) },
  '1m': { latency: 120, downloadThroughput: kbps(1000), uploadThroughput: kbps(500) },
  '1.5m': { latency: 100, downloadThroughput: kbps(1500), uploadThroughput: kbps(500) },
  'high-latency': { latency: 1200, downloadThroughput: kbps(3000), uploadThroughput: kbps(1000) },
  fast: { latency: 20, downloadThroughput: kbps(20000), uploadThroughput: kbps(5000) },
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

const scenarios = [
  {
    name: 'slow-3g-hls',
    what: 'HLS ladder on a 400 kb/s, 300 ms link',
    net: '3g-slow',
    engine: { candidates: [hls()], durationMs: 60000 },
    baseline: { url: `${FX}/m/-/hls/master.m3u8`, protocol: 'hls', durationMs: 60000 },
  },
  {
    name: 'bandwidth-drop',
    what: 'HLS at 20 Mb/s that collapses to 700 kb/s after 15 s',
    net: 'fast',
    switchNet: { atMs: 15000, to: '700k' },
    engine: { candidates: [hls()], durationMs: 60000 },
    baseline: { url: `${FX}/m/-/hls/master.m3u8`, protocol: 'hls', durationMs: 60000 },
  },
  {
    name: 'lossy-jittery',
    what: 'HLS at 1.5 Mb/s; 20% of segment downloads cut mid-transfer, up to 1.5 s jitter',
    net: '1.5m',
    engine: { candidates: [hls('fail=0.2,jitter=1500')], durationMs: 60000 },
    baseline: { url: `${FX}/m/fail=0.2,jitter=1500/hls/master.m3u8`, protocol: 'hls', durationMs: 60000 },
  },
  {
    name: 'high-latency',
    what: 'HLS on a 3 Mb/s link with 1200 ms latency',
    net: 'high-latency',
    engine: { candidates: [hls()], durationMs: 40000 },
    baseline: { url: `${FX}/m/-/hls/master.m3u8`, protocol: 'hls', durationMs: 40000 },
  },
  {
    name: 'progressive-700k',
    what: 'MP4-only source (240p/480p files) on 700 kb/s; baseline plays the 480p file directly',
    net: '700k',
    engine: { candidates: [mp4Ladder()], durationMs: 60000 },
    baseline: { url: `${FX}/m/-/mp4/480p.mp4`, protocol: 'progressive', durationMs: 60000 },
  },
  {
    name: 'source-selection',
    what: 'Three sources: a fake one serving an HTML error page, a slow one (150 kB/s cap), a good one',
    net: 'fast',
    engine: { candidates: [hls('html', 'fake-html'), hls('rate=150000', 'slow-server'), hls('-', 'good')], durationMs: 15000 },
  },
  {
    name: 'multi-source-slow',
    what: 'Two equivalent HLS sources on the 400 kb/s link: measures what verifying both costs before the first frame',
    net: '3g-slow',
    engine: { candidates: [hls('-', 'mirror-1'), hls('ttfb=200', 'mirror-2')], durationMs: 40000 },
    baseline: { url: `${FX}/m/-/hls/master.m3u8`, protocol: 'hls', durationMs: 40000 },
  },
  {
    name: 'failover',
    what: 'Best source dies after 12 s (HTTP 503); engine must continue on the next source at the same position',
    net: '1.5m',
    reset: true,
    engine: { candidates: [hls('name=a', 'source-a'), mp4Ladder('name=b', 'source-b')], durationMs: 40000, killAtMs: 12000, killUrl: `${FX}/control/kill?name=a` },
  },
  {
    name: 'subtitles',
    what: 'Subtitle fetch, parse and sync offset on an HLS source',
    net: 'fast',
    engine: { candidates: [{ ...hls(), subtitles: [{ id: 's', label: 'EN', lang: 'en', url: `${FX}/m/-/subs.srt`, format: 'srt' }] }], durationMs: 5000, subtitles: true },
  },
  {
    name: 'dash',
    what: 'DASH (fMP4, 2 video representations) on 1 Mb/s',
    net: '1m',
    engine: { candidates: [cand('dash', '-/dash/manifest.mpd', 'dash')], durationMs: 40000 },
  },
  {
    name: 'low-end-device',
    what: '4x CPU throttling, 1.5 Mb/s, 360x740 viewport, HLS for 45 s',
    net: '1.5m',
    cpu: 4,
    viewport: { width: 360, height: 740 },
    engine: { candidates: [hls()], durationMs: 45000 },
    baseline: { url: `${FX}/m/-/hls/master.m3u8`, protocol: 'hls', durationMs: 45000 },
  },
];

async function withPage(sc, fn) {
  const browser = await chromium.launch({ args: ['--autoplay-policy=no-user-gesture-required'] });
  const ctx = await browser.newContext({ viewport: sc.viewport || { width: 412, height: 860 } });
  const page = await ctx.newPage();
  const cdp = await ctx.newCDPSession(page);
  await cdp.send('Network.enable');
  await cdp.send('Performance.enable');
  if (sc.cpu) await cdp.send('Emulation.setCPUThrottlingRate', { rate: sc.cpu });
  const setNet = async (k) => {
    const n = NET[k];
    await cdp.send('Network.emulateNetworkConditions', n ? { offline: false, ...n } : { offline: false, latency: 0, downloadThroughput: -1, uploadThroughput: -1 });
  };
  try {
    return await fn(page, cdp, setNet);
  } finally {
    await browser.close();
  }
}

async function heap(cdp) {
  const { metrics } = await cdp.send('Performance.getMetrics');
  const get = (n) => metrics.find((m) => m.name === n)?.value;
  return { jsHeapMB: +(get('JSHeapUsedSize') / 1e6).toFixed(1), nodes: get('Nodes') };
}

async function runHarness(sc, mode) {
  return withPage(sc, async (page, cdp, setNet) => {
    if (sc.reset) await fetch(`${FX}/control/reset`, { method: 'POST' });
    // Load the harness unthrottled (it's the test rig, not the thing under test).
    await page.goto(`${APP}/tests/e2e/harness.html`);
    await page.waitForFunction(() => window.harnessReady);
    await page.evaluate(() => window.preload());
    await setNet(sc.net);
    if (sc.switchNet) setTimeout(() => setNet(sc.switchNet.to).catch(() => {}), sc.switchNet.atMs);
    const m = mode === 'engine' ? await page.evaluate((o) => window.runEngine(o), sc.engine) : await page.evaluate((o) => window.runBaseline(o), sc.baseline);
    const q = await page.evaluate(() => {
      const v = document.querySelector('video');
      const pq = v.getVideoPlaybackQuality?.();
      return { dropped: pq?.droppedVideoFrames, total: pq?.totalVideoFrames };
    });
    return { ...m, ...q, ...(await heap(cdp)) };
  });
}

/** App-level: paste-to-play through the real UI, then a mid-play disconnection. */
async function appDisconnect() {
  const sc = { name: 'app-disconnect' };
  return withPage(sc, async (page, cdp, setNet) => {
    const url = `${FX}/m/-/hls/master.m3u8`;
    const t0 = Date.now();
    await page.goto(`${APP}/#/play?url=${encodeURIComponent(url)}`);
    await setNet('1.5m');
    await page.waitForFunction(() => document.querySelector('video')?.currentTime > 0.3, null, { timeout: 60000 });
    const ttff = Date.now() - t0;
    await page.waitForTimeout(15000);
    const before = await page.evaluate(() => document.querySelector('video').currentTime);
    await cdp.send('Network.emulateNetworkConditions', { offline: true, latency: 0, downloadThroughput: 0, uploadThroughput: 0 });
    await page.waitForTimeout(25000);
    const during = await page.evaluate(() => ({ t: document.querySelector('video').currentTime, text: document.querySelector('.center-status')?.textContent || '' }));
    await setNet('1.5m');
    const tBack = Date.now();
    await page.waitForFunction((t) => document.querySelector('video').currentTime > t + 2, during.t, { timeout: 60000 });
    const recoverMs = Date.now() - tBack;
    const after = await page.evaluate(() => ({ t: document.querySelector('video').currentTime, stats: document.querySelector('.diag')?.textContent }));
    return { ttffMs: ttff, positionBeforeOffline: before, positionWhenOffline: during.t, offlineUi: during.text.slice(0, 120), recoverMs, positionAfter: after.t, ...(await heap(cdp)) };
  });
}

/** App-level: real UI controls — manual quality switch, speed, seek, keyboard. */
async function appControls() {
  return withPage({ name: 'app-controls' }, async (page) => {
    await page.goto(`${APP}/#/play?url=${encodeURIComponent(`${FX}/m/-/hls/master.m3u8`)}`);
    await page.waitForFunction(() => document.querySelector('video')?.currentTime > 0.5, null, { timeout: 30000 });
    await page.mouse.move(200, 300);
    await page.click('.bottom-ui .chip-btn:has-text("Auto")');
    await page.click('.menu .opts button:has-text("240p")');
    await page.waitForFunction(() => document.querySelector('video').videoHeight === 240, null, { timeout: 20000 });
    const manual240 = await page.evaluate(() => document.querySelector('video').videoHeight);
    await page.mouse.move(210, 310);
    await page.click('.bottom-ui .chip-btn:has-text("1×")');
    await page.click('.menu .opts button:has-text("1.5×")');
    const rate = await page.evaluate(() => document.querySelector('video').playbackRate);
    const t1 = await page.evaluate(() => document.querySelector('video').currentTime);
    await page.keyboard.press('l');
    await page.waitForTimeout(400);
    const t2 = await page.evaluate(() => document.querySelector('video').currentTime);
    return { manualQualityHeight: manual240, playbackRate: rate, keyboardSeekDelta: +(t2 - t1).toFixed(1) };
  });
}

async function startVite() {
  const p = spawn(process.execPath, [join(appRoot, 'node_modules', 'vite', 'bin', 'vite.js'), '--port', '5174', '--strictPort'], { cwd: appRoot, stdio: ['ignore', 'pipe', 'pipe'], detached: true });
  p.stderr.on('data', (d) => process.stderr.write(d));
  await new Promise((resolve, reject) => {
    const t = setTimeout(() => reject(new Error('vite did not start')), 30000);
    p.stdout.on('data', (d) => d.toString().includes('Local') && (clearTimeout(t), resolve()));
  });
  return p;
}

const fmt = (x, d = 0) => (x == null || Number.isNaN(x) ? '—' : typeof x === 'number' ? x.toFixed(d) : x);

async function main() {
  const fx = createServer().listen(4300);
  const vite = await startVite();
  const results = [];
  try {
    for (const sc of scenarios) {
      if (only.length && !only.includes(sc.name)) continue;
      process.stdout.write(`▶ ${sc.name} … `);
      const r = { name: sc.name, what: sc.what, net: sc.net };
      try {
        r.engine = await runHarness(sc, 'engine');
        if (sc.baseline) r.baseline = await runHarness(sc, 'baseline');
      } catch (e) {
        r.error = String(e.message || e);
      }
      results.push(r);
      console.log(r.error ? `ERROR ${r.error}` : `engine ttff=${fmt(r.engine?.ttffMs)}ms stalls=${r.engine?.stalls} (${fmt(r.engine?.stallMs / 1000, 1)}s)` + (r.baseline ? ` | baseline ttff=${fmt(r.baseline.ttffMs)}ms stalls=${r.baseline.stalls} (${fmt(r.baseline.stallMs / 1000, 1)}s)` : ''));
    }
    for (const [name, fn] of [['app-disconnect', appDisconnect], ['app-controls', appControls]]) {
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
    try {
      process.kill(-vite.pid);
    } catch {
      vite.kill();
    }
    fx.close();
  }
  writeFileSync(join(here, 'results.json'), JSON.stringify(results, null, 2));
  writeFileSync(join(here, 'REPORT.md'), report(results));
  console.log('wrote tests/e2e/REPORT.md');
  const failed = results.filter((r) => r.error);
  process.exit(failed.length ? 1 : 0);
}

function report(results) {
  const lines = [
    '# Network-condition test report',
    '',
    `Generated ${new Date().toISOString()} by \`node tests/e2e/run.mjs\` (Chromium ${'via Playwright'}, network shaped with Chrome DevTools Protocol throttling plus server-side fault injection). Fixture: 120 s, 24 fps test pattern; HLS ladder 240p (330 kb/s) / 480p (1.05 Mb/s) / 720p (2.45 Mb/s); MP4 files at 240p and 480p.`,
    '',
    '"Baseline" is a straightforward player: stock `hls.js` with default settings, or a plain `<video src>` pointed at the 480p MP4. Numbers are single runs on a shared container — treat small differences as noise.',
    '',
    '| Scenario | Player | Time to first frame | Stalls | Stalled time | Played (s) | Renditions seen | Heap MB |',
    '|---|---|---|---|---|---|---|---|',
  ];
  for (const r of results) {
    if (!r.engine && !r.error) continue;
    if (r.error) {
      lines.push(`| ${r.name} | — | error: ${r.error} | | | | | |`);
      continue;
    }
    for (const [label, m] of [['engine', r.engine], ['baseline', r.baseline]]) {
      if (!m) continue;
      lines.push(`| ${r.name} | ${label} | ${m.ttffMs != null ? `${fmt(m.ttffMs)} ms` : 'never'} | ${m.stalls} | ${fmt(m.stallMs / 1000, 1)} s | ${fmt(m.played, 1)} | ${[...new Set(m.heights)].join('→') || '—'} | ${fmt(m.jsHeapMB, 1)} |`);
    }
  }
  lines.push('', '## Scenario details', '');
  for (const r of results) {
    lines.push(`### ${r.name}`, '', r.what ? `${r.what}.` : '', '');
    if (r.error) lines.push(`Error: ${r.error}`, '');
    if (r.engine?.ranking) lines.push('Source ranking after verification:', '', ...r.engine.ranking.map((x) => `- \`${x.id}\`: ${x.status}${x.score != null ? `, score ${(x.score * 100).toFixed(0)}` : ''}${x.error ? ` — ${x.error}` : ''}`), '');
    if (r.engine?.chosen) lines.push(`Chosen: \`${r.engine.chosen}\``, '');
    if (r.engine?.failovers?.length) lines.push('Failovers:', '', ...r.engine.failovers.map((f) => `- ${f.from} → ${f.to ?? 'none'} (${f.reason}); position ${fmt(f.posBefore, 1)} s → resumed at ${fmt(f.posAfter, 1)} s after ${fmt(f.recoverMs)} ms`), '');
    if (r.engine?.cues != null) lines.push(`Subtitle cues loaded: ${r.engine.cues}`, '');
    if (r.engine?.dropped != null) lines.push(`Dropped frames (engine): ${r.engine.dropped} of ${r.engine.total}`, '');
    if (r.app) lines.push('```json', JSON.stringify(r.app, null, 2), '```', '');
    if (r.engine?.log?.length) lines.push('<details><summary>Engine log</summary>', '', '```', ...r.engine.log, '```', '</details>', '');
  }
  return lines.join('\n');
}

main().catch((e) => {
  console.error(e);
  process.exit(1);
});
