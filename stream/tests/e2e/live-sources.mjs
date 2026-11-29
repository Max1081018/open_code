// Live check against real services (needs internet):
//  - one title, several playback providers on the same page (Jellyfin demo + Internet Archive [+ Commons])
//  - automatic selection + first frame
//  - two-way position sync with a real Jellyfin server (report → read back from the server)
//   node tests/e2e/live-sources.mjs   → tests/e2e/live-results.json
import { spawn } from 'node:child_process';
import { writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const { chromium } = require('playwright');
const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, '..', '..');
const PORT = 5176;
const APP = `http://localhost:${PORT}`;

const vite = spawn(process.execPath, [join(root, 'node_modules', 'vite', 'bin', 'vite.js'), '--port', String(PORT), '--strictPort'], { cwd: root, stdio: ['ignore', 'pipe', 'pipe'], detached: true });
await new Promise((r) => vite.stdout.on('data', (d) => d.toString().includes('Local') && r()));

const out = { at: new Date().toISOString() };
// Wikimedia rate-limits browser user agents from datacenter IPs; identify the test client.
const browser = await chromium.launch({ args: ['--autoplay-policy=no-user-gesture-required'] });
const page = await browser.newPage({ viewport: { width: 393, height: 851 }, userAgent: 'OpenStream-test-harness/0.2 (Playwright)' });
try {
  // Connect the public Jellyfin demo through the real UI.
  await page.goto(`${APP}/#/sources`);
  await page.click('button:has-text("Jellyfin")');
  await page.click('text=Use the public demo');
  await page.locator('button:has-text("Connect")').first().click();
  await page.waitForSelector('text=Connected to', { timeout: 30000 });

  // One title, several providers.
  await page.goto(`${APP}/#/search?q=night%20of%20the%20living%20dead%201968`);
  await page.waitForSelector('.grid .card', { timeout: 30000 });
  // The merged title (TMDB/IA/server), not a single library's copy.
  const hrefs = await page.locator('.grid a.card').evaluateAll((els) => els.map((e) => e.getAttribute('href')));
  const href = hrefs.find((h) => /title\/(ia|jf|tmdb)/.test(h)) || hrefs[0];
  out.firstHit = href;
  await page.goto(`${APP}/${href}`);
  await page.waitForSelector('.availability .sources .src', { timeout: 40000 });
  await page.waitForTimeout(12000);
  out.providers = await page.locator('.providers .prov').evaluateAll((els) => els.map((e) => e.textContent.trim()));
  out.sources = await page.locator('.sources .src').evaluateAll((els) => els.map((e) => e.textContent.replace(/\s+/g, ' ').trim().slice(0, 110)));
  out.watchButton = await page.locator('.hero-actions .btn').first().innerText();
  out.downloadOffered = (await page.locator('.dl-picker').count()) > 0;

  // Play: automatic selection.
  const t0 = Date.now();
  await page.click('.hero-actions .btn.primary');
  await page.waitForFunction(() => document.querySelector('video')?.currentTime > 1, null, { timeout: 60000 });
  out.firstFrameMs = Date.now() - t0;
  out.playing = await page.evaluate(() => ({ h: document.querySelector('video').videoHeight }));
  await page.mouse.move(200, 400);
  await page.click('.bottom-ui .chip-btn:has-text("Source")');
  out.playingSource = await page.locator('.menu .src.active').innerText().catch(() => '(not shown)');

  // Two-way sync with the server: report a position for a Jellyfin item, read it back.
  out.serverSync = await page.evaluate(async () => {
    const { mbServers } = await import('/src/core/servers/servers.ts');
    const jf = await import('/src/core/providers/jellyfin.ts');
    const s = mbServers()[0];
    const items = await jf.mbBrowse(s, { types: 'Movie', limit: 1 });
    const itemId = items[0].jellyfinId.split('/')[1];
    const before = await jf.mbFetch(s, `/Items/${itemId}?userId=${s.userId}`);
    // Servers ignore resume points under ~5% of the runtime, so report 40% in.
    const pos = Math.round(((before.RunTimeTicks || 0) / 1e7) * 0.4);
    await jf.mbReportProgress(s.id, { itemId }, 0, 'start');
    await jf.mbReportProgress(s.id, { itemId }, pos, 'progress');
    await jf.mbReportProgress(s.id, { itemId }, pos, 'stop');
    await new Promise((r) => setTimeout(r, 1500));
    const it = await jf.mbFetch(s, `/Items/${itemId}?userId=${s.userId}`);
    const resume = await jf.mbResumeItems(s);
    return { item: items[0].title, reportedSec: pos, serverPositionSec: (it.UserData?.PlaybackPositionTicks || 0) / 1e7, inServerResumeList: resume.some((r) => r.itemId === itemId) };
  });
} catch (e) {
  out.error = String(e.message || e);
} finally {
  await browser.close();
  try {
    process.kill(-vite.pid);
  } catch {
    vite.kill();
  }
}
writeFileSync(join(here, 'live-results.json'), JSON.stringify(out, null, 2));
console.log(JSON.stringify(out, null, 2));
