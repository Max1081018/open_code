// Renders public/icon.svg into the PNG icons Android/iOS install flows need.
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');
const pub = path.join(__dirname, '..', '..', 'public');
const svg = fs.readFileSync(path.join(pub, 'icon.svg'), 'utf8');
const out = (process.argv[2] && path.resolve(process.argv[2])) || path.join(pub, 'icons');
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage();
  const render = async (size, file, { maskable = false, bg = 'transparent', inset = 0 } = {}) => {
    await p.setViewportSize({ width: size, height: size });
    const pad = maskable ? Math.round(size * 0.1) : inset;
    // Maskable icons: full-bleed background, artwork inside the 80% safe zone.
    const inner = maskable ? svg.replace(/<rect[^>]*\/>/, '') : svg;
    await p.setContent(`<html><body style="margin:0;background:${maskable ? '#0b0b0f' : bg}"><div style="width:${size}px;height:${size}px;padding:${pad}px;box-sizing:border-box">${inner.replace('<svg ', `<svg width="${size - pad * 2}" height="${size - pad * 2}" `)}</div></body></html>`);
    await p.screenshot({ path: file, omitBackground: !maskable && bg === 'transparent' });
  };
  fs.mkdirSync(out, { recursive: true });
  for (const s of [48, 72, 96, 144, 192, 512]) await render(s, path.join(out, `icon-${s}.png`));
  await render(192, path.join(out, 'maskable-192.png'), { maskable: true });
  await render(512, path.join(out, 'maskable-512.png'), { maskable: true });
  await render(180, path.join(out, 'apple-touch-icon.png'), { maskable: true });
  await b.close();
  console.log('icons written to', out);
})();
