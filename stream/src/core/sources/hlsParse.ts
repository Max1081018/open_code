/** Minimal HLS / DASH manifest parsing — just enough to verify a source and
 *  understand its quality ladder before committing a player to it. */

export interface Variant {
  bandwidth: number;
  height?: number;
  width?: number;
  codecs?: string;
  uri: string;
}

export interface MasterPlaylist {
  type: 'master';
  variants: Variant[];
  audioGroups: number;
  subtitleGroups: number;
}

export interface MediaPlaylist {
  type: 'media';
  targetDuration: number;
  segments: { uri: string; duration: number; byterange?: { length: number; offset: number } }[];
  initUri?: string;
  ended: boolean;
}

function attrs(line: string): Record<string, string> {
  const out: Record<string, string> = {};
  const re = /([A-Z0-9-]+)=("[^"]*"|[^,]*)/g;
  let m: RegExpExecArray | null;
  while ((m = re.exec(line))) out[m[1]] = m[2].replace(/^"|"$/g, '');
  return out;
}

export function resolveUrl(base: string, rel: string): string {
  try {
    return new URL(rel, base).toString();
  } catch {
    return rel;
  }
}

export function parseM3u8(text: string, baseUrl: string): MasterPlaylist | MediaPlaylist {
  const lines = text.split(/\r?\n/).map((l) => l.trim());
  if (!lines[0]?.startsWith('#EXTM3U')) throw new Error('Not an HLS playlist');
  if (lines.some((l) => l.startsWith('#EXT-X-STREAM-INF'))) {
    const variants: Variant[] = [];
    let audioGroups = 0;
    let subtitleGroups = 0;
    for (let i = 0; i < lines.length; i++) {
      const l = lines[i];
      if (l.startsWith('#EXT-X-MEDIA:')) {
        const a = attrs(l);
        if (a.TYPE === 'AUDIO') audioGroups++;
        if (a.TYPE === 'SUBTITLES') subtitleGroups++;
      }
      if (l.startsWith('#EXT-X-STREAM-INF:')) {
        const a = attrs(l.slice(18));
        let uri = '';
        for (let j = i + 1; j < lines.length; j++) {
          if (lines[j] && !lines[j].startsWith('#')) {
            uri = lines[j];
            break;
          }
        }
        const [w, h] = (a.RESOLUTION || '').split('x').map((n) => parseInt(n, 10));
        variants.push({
          bandwidth: parseInt(a['AVERAGE-BANDWIDTH'] || a.BANDWIDTH || '0', 10),
          width: w || undefined,
          height: h || undefined,
          codecs: a.CODECS,
          uri: resolveUrl(baseUrl, uri),
        });
      }
    }
    variants.sort((a, b) => a.bandwidth - b.bandwidth);
    return { type: 'master', variants, audioGroups, subtitleGroups };
  }
  const segments: MediaPlaylist['segments'] = [];
  let targetDuration = 0;
  let pendingDur = 0;
  let pendingRange: { length: number; offset: number } | undefined;
  let initUri: string | undefined;
  let nextOffset = 0;
  for (const l of lines) {
    if (l.startsWith('#EXT-X-TARGETDURATION:')) targetDuration = parseFloat(l.split(':')[1]);
    else if (l.startsWith('#EXTINF:')) pendingDur = parseFloat(l.slice(8));
    else if (l.startsWith('#EXT-X-BYTERANGE:')) {
      const [len, off] = l.slice(17).split('@');
      const offset = off != null ? parseInt(off, 10) : nextOffset;
      pendingRange = { length: parseInt(len, 10), offset };
      nextOffset = offset + pendingRange.length;
    } else if (l.startsWith('#EXT-X-MAP:')) initUri = resolveUrl(baseUrl, attrs(l.slice(11)).URI);
    else if (l && !l.startsWith('#')) {
      segments.push({ uri: resolveUrl(baseUrl, l), duration: pendingDur, byterange: pendingRange });
      pendingDur = 0;
      pendingRange = undefined;
    }
  }
  return { type: 'media', targetDuration, segments, initUri, ended: lines.includes('#EXT-X-ENDLIST') };
}

/** A DASH representation is video if it says so, has a height, or uses a video codec. */
export function isVideoRep(r: { height?: number; codecs?: string; mimeType?: string }) {
  return !!(r.height || r.mimeType?.startsWith('video') || (r.codecs && /avc|hvc|hev|av01|vp0?9|vp8/.test(r.codecs)));
}

export interface DashInfo {
  representations: { bandwidth: number; height?: number; codecs?: string; mimeType?: string }[];
  durationSec?: number;
}

/** Regex-based MPD read (no DOMParser in workers / node tests). */
export function parseMpd(text: string): DashInfo {
  if (!/<MPD[\s>]/.test(text)) throw new Error('Not a DASH manifest');
  const reps: DashInfo['representations'] = [];
  const re = /<Representation\b([^>]*)>/g;
  let m: RegExpExecArray | null;
  const attr = (s: string, n: string) => s.match(new RegExp(`\\b${n}="([^"]*)"`))?.[1];
  while ((m = re.exec(text))) {
    const a = m[1];
    reps.push({
      bandwidth: parseInt(attr(a, 'bandwidth') || '0', 10),
      height: attr(a, 'height') ? parseInt(attr(a, 'height')!, 10) : undefined,
      codecs: attr(a, 'codecs'),
      mimeType: attr(a, 'mimeType'),
    });
  }
  const dur = text.match(/mediaPresentationDuration="PT(?:(\d+)H)?(?:(\d+)M)?(?:([\d.]+)S)?"/);
  const durationSec = dur ? (+(dur[1] || 0)) * 3600 + (+(dur[2] || 0)) * 60 + parseFloat(dur[3] || '0') : undefined;
  return { representations: reps.sort((a, b) => a.bandwidth - b.bandwidth), durationSec };
}

/** Identify a container from its first bytes. */
export function sniffContainer(b: Uint8Array): 'mp4' | 'webm' | 'ogg' | 'ts' | 'hls' | 'dash' | 'html' | 'unknown' {
  if (b.length >= 8) {
    const box = String.fromCharCode(b[4], b[5], b[6], b[7]);
    if (['ftyp', 'styp', 'moof', 'moov', 'mdat', 'free', 'sidx', 'wide'].includes(box)) return 'mp4';
  }
  if (b.length >= 4 && b[0] === 0x1a && b[1] === 0x45 && b[2] === 0xdf && b[3] === 0xa3) return 'webm';
  if (b.length >= 4 && String.fromCharCode(b[0], b[1], b[2], b[3]) === 'OggS') return 'ogg';
  if (b.length >= 189 && b[0] === 0x47 && b[188] === 0x47) return 'ts';
  if (b.length >= 1 && b[0] === 0x47) return 'ts';
  const head = new TextDecoder().decode(b.slice(0, 256)).trimStart();
  if (head.startsWith('#EXTM3U')) return 'hls';
  if (head.startsWith('<?xml') && head.includes('<MPD')) return 'dash';
  if (/^<!doctype html|^<html/i.test(head)) return 'html';
  // ID3-tagged TS/AAC segments
  if (b.length >= 3 && b[0] === 0x49 && b[1] === 0x44 && b[2] === 0x33) return 'ts';
  return 'unknown';
}
