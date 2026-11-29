/**
 * Subtitles are fetched by us (not by <track src>) so that we can send auth
 * headers, convert SRT, and shift timing live for manual sync.
 */
import type { SubtitleTrack } from '../types';
import { fetchWithTimeout } from '../net/http';

export interface Cue {
  start: number;
  end: number;
  text: string;
}

function ts(s: string): number {
  const m = s.trim().replace(',', '.').match(/(?:(\d+):)?(\d{1,2}):(\d{2}(?:\.\d+)?)/);
  if (!m) return NaN;
  return (+(m[1] || 0)) * 3600 + +m[2] * 60 + parseFloat(m[3]);
}

/** Parses both WebVTT and SRT into cues. */
export function parseSubtitles(text: string): Cue[] {
  const body = text.replace(/^﻿/, '').replace(/\r/g, '');
  const blocks = body.split(/\n{2,}/);
  const cues: Cue[] = [];
  for (const block of blocks) {
    const lines = block.split('\n');
    const i = lines.findIndex((l) => l.includes('-->'));
    if (i < 0) continue;
    const [a, b] = lines[i].split('-->');
    const start = ts(a);
    const end = ts(b.trim().split(/\s+/)[0]);
    if (!Number.isFinite(start) || !Number.isFinite(end)) continue;
    const txt = lines
      .slice(i + 1)
      .join('\n')
      .replace(/<(?!\/?(i|b|u)>)[^>]+>/g, '') // keep only i/b/u tags
      .replace(/\{\\an?\d\}/g, '')
      .trim();
    if (txt) cues.push({ start, end, text: txt });
  }
  return cues;
}

export async function loadSubtitles(t: SubtitleTrack, signal?: AbortSignal): Promise<Cue[]> {
  const res = await fetchWithTimeout(t.url, { headers: t.headers, signal, timeoutMs: 15_000 });
  if (!res.ok) throw new Error(`Subtitles HTTP ${res.status}`);
  return parseSubtitles(await res.text());
}

/** Owns one TextTrack on the video and re-populates it when the offset changes. */
export class SubtitleRenderer {
  private track: TextTrack | null = null;
  private cues: Cue[] = [];
  offset = 0;

  constructor(private video: HTMLVideoElement) {}

  show(cues: Cue[], label: string, lang = 'und') {
    this.cues = cues;
    if (!this.track) {
      this.track = this.video.addTextTrack('subtitles', label, lang);
    }
    this.track.mode = 'showing';
    this.render();
  }

  setOffset(sec: number) {
    this.offset = sec;
    this.render();
  }

  private render() {
    const t = this.track;
    if (!t) return;
    const existing = t.cues ? Array.from(t.cues) : [];
    existing.forEach((c) => t.removeCue(c));
    const Cue = (window as any).VTTCue || (window as any).TextTrackCue;
    for (const c of this.cues) {
      const s = Math.max(0, c.start + this.offset);
      const e = Math.max(s + 0.05, c.end + this.offset);
      try {
        t.addCue(new Cue(s, e, c.text));
      } catch {
        /* ignore malformed cue */
      }
    }
  }

  hide() {
    if (this.track) this.track.mode = 'hidden';
  }

  get active() {
    return !!this.track && this.track.mode === 'showing';
  }
}
