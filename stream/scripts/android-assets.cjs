// Generates Android launcher icons (legacy, round, adaptive foreground) and
// splash images from public/icon.svg into the Capacitor project.
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');
const root = path.join(__dirname, '..');
const res = path.join(root, 'android', 'app', 'src', 'main', 'res');
const svg = fs.readFileSync(path.join(root, 'public', 'icon.svg'), 'utf8');
const mark = svg.replace(/<rect[^>]*\/>/, ''); // logo without the rounded-square background
const BG = '#0b0b0f';
const D = { mdpi: 1, hdpi: 1.5, xhdpi: 2, xxhdpi: 3, xxxhdpi: 4 };
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage();
  const shot = async (w, h, html, file, transparent = false) => {
    await p.setViewportSize({ width: w, height: h });
    await p.setContent(`<html><body style="margin:0;width:${w}px;height:${h}px;${transparent ? '' : `background:${BG};`}display:grid;place-items:center;overflow:hidden">${html}</body></html>`);
    fs.mkdirSync(path.dirname(file), { recursive: true });
    await p.screenshot({ path: file, omitBackground: transparent });
  };
  const logo = (px) => mark.replace('<svg ', `<svg width="${px}" height="${px}" `);
  for (const [d, k] of Object.entries(D)) {
    const legacy = Math.round(48 * k);
    const fg = Math.round(108 * k);
    await shot(legacy, legacy, `<div style="width:${legacy}px;height:${legacy}px;border-radius:22%;background:${BG};display:grid;place-items:center">${logo(Math.round(legacy * 0.78))}</div>`, path.join(res, `mipmap-${d}`, 'ic_launcher.png'), true);
    await shot(legacy, legacy, `<div style="width:${legacy}px;height:${legacy}px;border-radius:50%;background:${BG};display:grid;place-items:center">${logo(Math.round(legacy * 0.74))}</div>`, path.join(res, `mipmap-${d}`, 'ic_launcher_round.png'), true);
    // Adaptive icon: 108dp canvas, keep the mark inside the 66dp safe zone.
    await shot(fg, fg, logo(Math.round(fg * 0.56)), path.join(res, `mipmap-${d}`, 'ic_launcher_foreground.png'), true);
    const [pw, ph] = [Math.round(320 * k), Math.round(480 * k)];
    await shot(pw, ph, logo(Math.round(pw * 0.32)), path.join(res, `drawable-port-${d}`, 'splash.png'));
    await shot(ph, pw, logo(Math.round(pw * 0.32)), path.join(res, `drawable-land-${d}`, 'splash.png'));
  }
  await shot(480, 320, logo(110), path.join(res, 'drawable', 'splash.png'));
  await b.close();
  console.log('android assets written');
})();
