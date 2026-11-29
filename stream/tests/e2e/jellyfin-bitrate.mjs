// Measures what a real Jellyfin server actually sends for the transcode URLs the
// previous version and this version build, at the same bandwidth target.
// Uses the public demo server (demo.jellyfin.org/stable, user "demo", no password).
//   node tests/e2e/jellyfin-bitrate.mjs
import { writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const B = process.env.JF_URL || 'https://demo.jellyfin.org/stable';
const AUTH = 'MediaBrowser Client="OpenStream-bench", Device="bench", DeviceId="bench1", Version="0.2"';
const ITEM = process.env.JF_ITEM || '5e6e8380563c5211106652362c5c6843'; // Night of the Living Dead (1968)

async function login() {
  const r = await fetch(`${B}/Users/AuthenticateByName`, { method: 'POST', headers: { Authorization: AUTH, 'Content-Type': 'application/json' }, body: JSON.stringify({ Username: 'demo', Pw: '' }) });
  return (await r.json()).AccessToken;
}

// Previous version (commit 6bf8d86): only MaxStreamingBitrate.
const beforeParams = (cap, sid) => ({ MediaSourceId: ITEM, DeviceId: 'bench', PlaySessionId: sid, VideoCodec: 'h264', AudioCodec: 'aac,mp3', MaxStreamingBitrate: String(cap), SegmentContainer: 'ts', TranscodingMaxAudioChannels: '2', BreakOnNonKeyFrames: 'true' });

// This version (src/core/providers/jellyfin.ts build()): explicit video/audio bitrate and size.
const heightFor = (bps) => (bps < 300e3 ? 240 : bps < 600e3 ? 360 : bps < 1.3e6 ? 480 : bps < 2.8e6 ? 720 : 1080);
const SOURCE_BPS = 834_875; // MediaSources[0].Bitrate reported by the server for this item
const afterParams = (cap, audio, maxH, sid, saveData) => {
  const h = Math.min(heightFor(cap), maxH);
  const copy = String(!saveData && cap >= SOURCE_BPS * 2);
  return { AllowVideoStreamCopy: copy, AllowAudioStreamCopy: copy, MediaSourceId: ITEM, DeviceId: 'bench', PlaySessionId: sid, VideoCodec: 'h264', AudioCodec: 'aac,mp3', MaxStreamingBitrate: String(cap), VideoBitrate: String(Math.max(120000, cap - audio)), AudioBitRate: String(audio), MaxWidth: String(Math.round((h * 16) / 9)), MaxHeight: String(h), SegmentContainer: 'ts', SegmentLength: '4', TranscodingMaxAudioChannels: '2', BreakOnNonKeyFrames: 'true' };
};

async function measure(token, params) {
  const H = { Authorization: `${AUTH}, Token="${token}"` };
  const q = new URLSearchParams(params);
  const master = await (await fetch(`${B}/Videos/${ITEM}/master.m3u8?${q}`, { headers: H })).text();
  const variant = master.split('\n').find((l) => l && !l.startsWith('#'));
  const res = master.match(/RESOLUTION=(\d+x\d+)/)?.[1];
  const media = await (await fetch(`${B}/Videos/${ITEM}/${variant}`, { headers: H })).text();
  const lines = media.split('\n');
  const segs = [];
  for (let i = 0; i < lines.length; i++) if (lines[i].startsWith('#EXTINF:')) segs.push({ dur: parseFloat(lines[i].slice(8)), uri: lines[i + 1] });
  let bytes = 0;
  let dur = 0;
  // Segments 2-5 (skip the first: encoders often over-spend at the start).
  for (const s of segs.slice(1, 5)) {
    const buf = await (await fetch(`${B}/Videos/${ITEM}/${s.uri}`, { headers: H })).arrayBuffer();
    bytes += buf.byteLength;
    dur += s.dur;
  }
  return { resolution: res, bytes, seconds: +dur.toFixed(1), kbps: Math.round((bytes * 8) / dur / 1000) };
}

const token = await login();
const out = [];
for (const [label, cap, audio, maxH, saveData] of [
  ['Very slow (0.32 Mb/s target)', 320_000, 48_000, 360, true],
  ['Data saver (0.5 Mb/s target)', 500_000, 64_000, 480, true],
  ['Balanced (0.8 Mb/s target)', 800_000, 96_000, 720, false],
  ['Balanced (1.2 Mb/s target)', 1_200_000, 96_000, 720, false],
]) {
  const sid = Math.random().toString(36).slice(2);
  const before = await measure(token, beforeParams(cap, `b${sid}`));
  const after = await measure(token, afterParams(cap, audio, maxH, `a${sid}`, saveData));
  out.push({ profile: label, targetKbps: cap / 1000, before, after });
  console.log(label, '| before', before, '| after', after);
}
writeFileSync(join(dirname(fileURLToPath(import.meta.url)), 'jellyfin-results.json'), JSON.stringify({ server: B, measuredAt: new Date().toISOString(), results: out }, null, 2));
