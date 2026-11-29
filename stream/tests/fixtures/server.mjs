// Fixture media server with fault injection, for measuring real behaviour under
// bad conditions. URL scheme:  /m/<opts>/<file path>
//   opts is "-" or a comma list:
//     rate=<bytes/s>   throttle the body on this connection
//     ttfb=<ms>        delay before headers
//     jitter=<ms>      random extra delay 0..ms before headers
//     fail=<0..1>      probability a media response is cut off mid-body (connection reset)
//     name=<id>        source name; POST /control/kill?name=<id> makes it return 503
//     html             every response is a 200 HTML error page (a "fake" source)
// Control: POST /control/kill?name=x · /control/revive?name=x · GET /control/stats
import http from 'node:http';
import { createReadStream, statSync, existsSync } from 'node:fs';
import { join, dirname, extname, normalize } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), 'media');
const TYPES = { '.m3u8': 'application/vnd.apple.mpegurl', '.ts': 'video/mp2t', '.mp4': 'video/mp4', '.m4s': 'video/iso.segment', '.mpd': 'application/dash+xml', '.vtt': 'text/vtt', '.srt': 'text/plain', '.html': 'text/html' };
const killed = new Set();
const stats = { requests: 0, bytes: 0, cut: 0, byName: {} };

function parseOpts(s) {
  const o = {};
  if (!s || s === '-') return o;
  for (const part of s.split(',')) {
    const [k, v] = part.split('=');
    o[k] = v === undefined ? true : isNaN(+v) ? v : +v;
  }
  return o;
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function cors(res) {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Headers', 'Range, Authorization, Content-Type');
  res.setHeader('Access-Control-Expose-Headers', 'Content-Range, Content-Length, Accept-Ranges');
  res.setHeader('Cache-Control', 'no-store');
}

async function pipeThrottled(stream, res, opts, isMedia) {
  const rate = opts.rate || 0;
  const willCut = isMedia && opts.fail && Math.random() < opts.fail;
  let sent = 0;
  const cutAt = willCut ? 2000 + Math.random() * 60000 : Infinity;
  for await (const chunk of stream) {
    let off = 0;
    while (off < chunk.length) {
      const piece = chunk.subarray(off, off + (rate ? Math.max(1024, Math.floor(rate / 20)) : chunk.length));
      off += piece.length;
      if (sent + piece.length > cutAt) {
        stats.cut++;
        res.socket?.destroy(); // simulate an interrupted connection
        stream.destroy();
        return;
      }
      if (!res.write(piece)) await new Promise((r) => res.once('drain', r));
      sent += piece.length;
      stats.bytes += piece.length;
      if (rate) await sleep((piece.length / rate) * 1000);
      if (res.destroyed) {
        stream.destroy();
        return;
      }
    }
  }
  res.end();
}

export function createServer() {
  return http.createServer(async (req, res) => {
    cors(res);
    if (req.method === 'OPTIONS') return res.writeHead(204).end();
    const url = new URL(req.url, 'http://x');
    if (url.pathname.startsWith('/control/')) {
      const name = url.searchParams.get('name');
      if (url.pathname === '/control/kill') killed.add(name);
      if (url.pathname === '/control/revive') killed.delete(name);
      if (url.pathname === '/control/reset') {
        killed.clear();
        Object.assign(stats, { requests: 0, bytes: 0, cut: 0, byName: {} });
      }
      res.setHeader('Content-Type', 'application/json');
      return res.end(JSON.stringify({ killed: [...killed], ...stats }));
    }
    const m = url.pathname.match(/^\/m\/([^/]+)\/(.+)$/);
    if (!m) return res.writeHead(404).end('not found');
    const opts = parseOpts(decodeURIComponent(m[1]));
    const rel = normalize(decodeURIComponent(m[2])).replace(/^(\.\.[/\\])+/, '');
    let file = join(ROOT, rel);
    stats.requests++;
    if (opts.name) stats.byName[opts.name] = (stats.byName[opts.name] || 0) + 1;
    if (opts.ttfb) await sleep(opts.ttfb);
    if (opts.jitter) await sleep(Math.random() * opts.jitter);
    if (opts.name && killed.has(opts.name)) return res.writeHead(503).end('source down');
    if (opts.html) file = join(ROOT, 'error.html');
    if (!file.startsWith(ROOT) || !existsSync(file)) return res.writeHead(404).end('missing');
    const size = statSync(file).size;
    const ext = extname(file);
    res.setHeader('Content-Type', TYPES[ext] || 'application/octet-stream');
    res.setHeader('Accept-Ranges', 'bytes');
    const isMedia = ['.ts', '.mp4', '.m4s'].includes(ext);
    const range = req.headers.range?.match(/bytes=(\d*)-(\d*)/);
    let start = 0;
    let end = size - 1;
    if (range) {
      start = range[1] ? +range[1] : 0;
      end = range[2] ? Math.min(+range[2], size - 1) : size - 1;
      if (start >= size) return res.writeHead(416, { 'Content-Range': `bytes */${size}` }).end();
      res.writeHead(206, { 'Content-Range': `bytes ${start}-${end}/${size}`, 'Content-Length': end - start + 1 });
    } else res.writeHead(200, { 'Content-Length': size });
    if (req.method === 'HEAD') return res.end();
    await pipeThrottled(createReadStream(file, { start, end }), res, opts, isMedia).catch(() => {});
  });
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const port = +(process.env.PORT || 4300);
  createServer().listen(port, () => console.log(`fixture server on http://localhost:${port}`));
}
