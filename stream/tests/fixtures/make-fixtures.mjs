// Generates real test media with ffmpeg: a 3-rung HLS ladder, two progressive
// MP4 renditions, a DASH manifest and a subtitle file. Output: tests/fixtures/media/
import { execFileSync } from 'node:child_process';
import { mkdirSync, writeFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), 'media');
const DUR = Number(process.env.FIXTURE_SECONDS || 120);
const ffq = (args) => execFileSync('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-y', ...args], { stdio: 'inherit' });
// Small extras that later versions of the tests need (cheap to make).
mkdirSync(root, { recursive: true });
if (!existsSync(join(root, 'audio.mp3'))) ffq(['-f', 'lavfi', '-i', 'sine=frequency=330:sample_rate=44100:duration=60', '-c:a', 'libmp3lame', '-b:a', '96k', join(root, 'audio.mp3')]);
if (existsSync(join(root, 'hls', 'master.m3u8')) && !process.argv.includes('--force')) {
  console.log('fixtures exist (use --force to rebuild)');
  process.exit(0);
}
mkdirSync(root, { recursive: true });
const ff = (args) => execFileSync('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-y', ...args], { stdio: 'inherit' });
const src = ['-f', 'lavfi', '-i', `testsrc2=size=1280x720:rate=24:duration=${DUR}`, '-f', 'lavfi', '-i', `sine=frequency=440:sample_rate=44100:duration=${DUR}`];

const ladder = [
  { name: '240p', h: 240, vb: '250k', ab: '64k' },
  { name: '480p', h: 480, vb: '900k', ab: '96k' },
  { name: '720p', h: 720, vb: '2200k', ab: '128k' },
];
mkdirSync(join(root, 'hls'), { recursive: true });
for (const r of ladder) {
  const dir = join(root, 'hls', r.name);
  mkdirSync(dir, { recursive: true });
  ff([
    ...src,
    '-vf', `scale=-2:${r.h}`,
    '-c:v', 'libx264', '-profile:v', 'main', '-preset', 'veryfast', '-b:v', r.vb, '-maxrate', r.vb, '-bufsize', r.vb,
    '-g', '48', '-keyint_min', '48', '-sc_threshold', '0',
    '-c:a', 'aac', '-b:a', r.ab, '-ac', '2',
    '-f', 'hls', '-hls_time', '4', '-hls_playlist_type', 'vod', '-hls_segment_filename', join(dir, 'seg%03d.ts'), join(dir, 'index.m3u8'),
  ]);
}
const bw = { '240p': 330000, '480p': 1050000, '720p': 2450000 };
const res = { '240p': '426x240', '480p': '854x480', '720p': '1280x720' };
writeFileSync(
  join(root, 'hls', 'master.m3u8'),
  '#EXTM3U\n#EXT-X-VERSION:3\n' +
    ladder.map((r) => `#EXT-X-STREAM-INF:BANDWIDTH=${bw[r.name]},RESOLUTION=${res[r.name]},CODECS="avc1.4d401e,mp4a.40.2"\n${r.name}/index.m3u8`).join('\n') +
    '\n',
);

mkdirSync(join(root, 'mp4'), { recursive: true });
for (const r of [ladder[0], ladder[1]]) {
  ff([...src, '-vf', `scale=-2:${r.h}`, '-c:v', 'libx264', '-preset', 'veryfast', '-b:v', r.vb, '-maxrate', r.vb, '-bufsize', r.vb, '-c:a', 'aac', '-b:a', r.ab, '-movflags', '+faststart', join(root, 'mp4', `${r.name}.mp4`)]);
}

mkdirSync(join(root, 'dash'), { recursive: true });
ff([
  ...src,
  '-map', '0:v', '-map', '0:v', '-map', '1:a',
  '-c:v', 'libx264', '-preset', 'veryfast', '-g', '48', '-sc_threshold', '0',
  '-filter:v:0', 'scale=-2:240', '-b:v:0', '250k',
  '-filter:v:1', 'scale=-2:480', '-b:v:1', '900k',
  '-c:a', 'aac', '-b:a', '64k',
  '-f', 'dash', '-seg_duration', '4', '-use_template', '1', '-use_timeline', '0', '-adaptation_sets', 'id=0,streams=v id=1,streams=a',
  join(root, 'dash', 'manifest.mpd'),
]);

let vtt = 'WEBVTT\n\n';
for (let s = 0; s < DUR; s += 5) {
  const t = (x) => new Date(x * 1000).toISOString().slice(11, 23);
  vtt += `${t(s)} --> ${t(s + 4)}\nSubtitle cue at ${s}s\n\n`;
}
writeFileSync(join(root, 'subs.vtt'), vtt);
writeFileSync(join(root, 'subs.srt'), vtt.replace('WEBVTT\n\n', '').split('\n\n').filter(Boolean).map((b, i) => `${i + 1}\n${b.replace(/\./g, ',')}`).join('\n\n'));
writeFileSync(join(root, 'error.html'), '<!doctype html><html><body>Not found</body></html>');
console.log('fixtures written to', root);
