/**
 * Offline downloads into the Origin Private File System (OPFS).
 *
 * Only for media you're entitled to keep: public-domain / CC files, your own
 * Jellyfin library, direct links you own. Reading the bytes requires the server
 * to allow cross-origin reads (CORS); hosts that don't (e.g. some Internet Archive
 * data nodes) are reported honestly as "this source doesn't allow saving".
 *
 * Downloads resume with HTTP Range after interruptions, ask the browser for
 * persistent storage, and check quota before starting.
 */
import { readJson, writeJson } from '../store/kv';

export interface DownloadMeta {
  id: string;
  url: string;
  headers?: Record<string, string>;
  kind: 'video' | 'audio';
  title: string;
  subtitle?: string;
  image?: string | null;
  mime?: string;
  /** Opaque data to reopen it (title key / track). */
  ref?: unknown;
}

export interface DownloadEntry extends DownloadMeta {
  file: string;
  bytes: number;
  total?: number;
  state: 'queued' | 'downloading' | 'paused' | 'done' | 'error';
  error?: string;
  addedAt: number;
}

const KEY = 'os.downloads';
let entries: Record<string, DownloadEntry> = readJson(KEY, {});
const listeners = new Set<() => void>();
const controllers = new Map<string, AbortController>();

function save() {
  writeJson(KEY, entries);
  listeners.forEach((l) => l());
}

export const downloads = {
  get: () => entries,
  subscribe(l: () => void) {
    listeners.add(l);
    return () => listeners.delete(l);
  },
};

export function downloadsSupported(): boolean {
  return typeof navigator !== 'undefined' && !!navigator.storage?.getDirectory;
}

async function dir() {
  const root = await navigator.storage.getDirectory();
  return root.getDirectoryHandle('downloads', { create: true });
}

function fileName(id: string) {
  let h = 0;
  for (let i = 0; i < id.length; i++) h = (h * 31 + id.charCodeAt(i)) | 0;
  return `d${(h >>> 0).toString(36)}${id.length.toString(36)}`;
}

function update(id: string, p: Partial<DownloadEntry>) {
  if (!entries[id]) return;
  entries = { ...entries, [id]: { ...entries[id], ...p } };
  save();
}

export async function startDownload(m: DownloadMeta): Promise<void> {
  if (!downloadsSupported()) throw new Error('This browser cannot store downloads');
  const existing = entries[m.id];
  if (existing?.state === 'done') return;
  entries = { ...entries, [m.id]: { ...m, file: existing?.file || fileName(m.id), bytes: existing?.bytes || 0, total: existing?.total, state: 'queued', addedAt: existing?.addedAt || Date.now() } };
  save();
  try {
    await navigator.storage.persist?.();
  } catch {
    /* best effort */
  }
  await run(m.id);
}

async function run(id: string) {
  const e = entries[id];
  if (!e) return;
  const ctrl = new AbortController();
  controllers.set(id, ctrl);
  update(id, { state: 'downloading', error: undefined });
  try {
    const d = await dir();
    const fh = await d.getFileHandle(e.file, { create: true });
    const existingSize = (await fh.getFile()).size;
    const headers: Record<string, string> = { ...(e.headers || {}) };
    if (existingSize > 0) headers.Range = `bytes=${existingSize}-`;
    let res: Response;
    try {
      res = await fetch(e.url, { headers, signal: ctrl.signal });
    } catch (err) {
      if (ctrl.signal.aborted) throw err;
      throw new Error("This source doesn't allow saving for offline use (no cross-origin access).");
    }
    if (res.status === 416) {
      update(id, { state: 'done', bytes: existingSize, total: existingSize });
      return;
    }
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const resumed = res.status === 206;
    const len = Number(res.headers.get('content-length') || 0);
    const total = resumed ? Number(res.headers.get('content-range')?.split('/')[1] || 0) || existingSize + len : len || undefined;
    if (total) {
      const est = await navigator.storage.estimate?.();
      if (est?.quota && est.usage != null && total - existingSize > est.quota - est.usage) throw new Error('Not enough storage space on this device');
    }
    const w = await (fh as any).createWritable({ keepExistingData: resumed });
    if (resumed) await w.seek(existingSize);
    let bytes = resumed ? existingSize : 0;
    update(id, { total, bytes });
    const reader = res.body!.getReader();
    let lastUi = 0;
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      await w.write(value);
      bytes += value.byteLength;
      if (Date.now() - lastUi > 500) {
        lastUi = Date.now();
        update(id, { bytes });
      }
    }
    await w.close();
    update(id, { state: 'done', bytes, total: total || bytes });
  } catch (err) {
    if (ctrl.signal.aborted) update(id, { state: 'paused' });
    else update(id, { state: 'error', error: err instanceof Error ? err.message : String(err) });
  } finally {
    controllers.delete(id);
  }
}

export function pauseDownload(id: string) {
  controllers.get(id)?.abort();
}

export function resumeDownload(id: string) {
  if (entries[id] && entries[id].state !== 'done') void run(id);
}

export async function removeDownload(id: string) {
  pauseDownload(id);
  const e = entries[id];
  if (e) {
    try {
      await (await dir()).removeEntry(e.file);
    } catch {
      /* already gone */
    }
  }
  const { [id]: _gone, ...rest } = entries;
  entries = rest;
  save();
}

const urls = new Map<string, string>();
/** Object URL for a finished download (seekable, works offline). */
export async function downloadedUrl(id: string): Promise<string | null> {
  const e = entries[id];
  if (!e || e.state !== 'done') return null;
  if (urls.has(id)) return urls.get(id)!;
  try {
    const f = await (await (await dir()).getFileHandle(e.file)).getFile();
    const u = URL.createObjectURL(e.mime ? new Blob([f], { type: e.mime }) : f);
    urls.set(id, u);
    return u;
  } catch {
    update(id, { state: 'error', error: 'File missing from device storage' });
    return null;
  }
}

/** Resume interrupted downloads when the app starts or comes back online. */
export function resumeAll() {
  for (const e of Object.values(entries)) if (e.state === 'downloading' || e.state === 'queued') void run(e.id);
}
if (typeof window !== 'undefined') window.addEventListener('online', resumeAll);
