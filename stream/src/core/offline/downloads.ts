/**
 * Download manager (OPFS).
 *
 * Only for media you're entitled to keep: public-domain / openly licensed files,
 * your own server's library (when the server allows downloads), direct links you
 * own. Reading bytes requires the host to allow cross-origin reads (CORS); hosts
 * that don't are reported honestly instead of pretending.
 *
 * Built for slow, unstable links:
 *  - Range-chunked: chunk size follows measured speed (~8 s of data, 256 KB–8 MB).
 *  - Each chunk retries with backoff; going offline pauses (state "waiting") and
 *    the download continues by itself when the connection returns.
 *  - Bytes are written in place and flushed per chunk (sync access handles in a
 *    worker), so nothing already received is downloaded twice — even after the
 *    app was closed.
 *  - One download at a time on slow links (parallel downloads would only slow
 *    each other and playback), two on fast ones.
 *  - The same file is never downloaded twice; storage is checked first.
 */
import { readJson, writeJson } from '../store/kv';
import { networkMonitor } from '../net/monitor';
import { sleep, backoffDelay } from '../net/http';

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
  /** Quality label chosen by the user, e.g. "480p VP9". */
  quality?: string;
  /** Licence / permission that allows keeping a copy. */
  permission?: string;
  /** Size from metadata, before the server tells us. */
  expectedBytes?: number;
}

export type DownloadState = 'queued' | 'downloading' | 'waiting' | 'paused' | 'done' | 'error';

export interface DownloadEntry extends DownloadMeta {
  file: string;
  bytes: number;
  total?: number;
  state: DownloadState;
  error?: string;
  addedAt: number;
  completedAt?: number;
  /** Smoothed transfer rate, bytes/s. */
  speed?: number;
  resumable?: boolean;
}

export interface HistoryEntry {
  id: string;
  title: string;
  subtitle?: string;
  kind: 'video' | 'audio';
  bytes?: number;
  outcome: 'completed' | 'removed' | 'cancelled' | 'failed';
  at: number;
}

const KEY = 'os.downloads';
const HKEY = 'os.downloads.history';
let entries: Record<string, DownloadEntry> = readJson(KEY, {});
let history: HistoryEntry[] = readJson(HKEY, []);
const listeners = new Set<() => void>();
const controllers = new Map<string, AbortController>();

function save() {
  writeJson(KEY, entries);
  listeners.forEach((l) => l());
}

function log(e: DownloadEntry, outcome: HistoryEntry['outcome']) {
  history = [{ id: e.id, title: e.title, subtitle: e.subtitle, kind: e.kind, bytes: e.total || e.bytes, outcome, at: Date.now() }, ...history].slice(0, 200);
  writeJson(HKEY, history);
}

export const downloads = {
  get: () => entries,
  history: () => history,
  subscribe(l: () => void) {
    listeners.add(l);
    return () => listeners.delete(l);
  },
};

export function clearHistory() {
  history = [];
  writeJson(HKEY, history);
  listeners.forEach((l) => l());
}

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

// ---------------- storage backends ----------------

interface Writer {
  size(): Promise<number>;
  write(offset: number, data: Uint8Array): Promise<void>;
  truncate(n: number): Promise<void>;
  close(): Promise<void>;
}

let worker: Worker | null = null;
let seq = 0;
const pending = new Map<number, { res: (v: any) => void; rej: (e: Error) => void }>();

function workerCall(op: string, file: string, offset?: number, data?: ArrayBuffer): Promise<any> {
  if (!worker) {
    worker = new Worker(new URL('./opfsWorker.ts', import.meta.url), { type: 'module' });
    worker.onmessage = (e) => {
      const p = pending.get(e.data.id);
      if (!p) return;
      pending.delete(e.data.id);
      if (e.data.ok) p.res(e.data.result);
      else p.rej(new Error(e.data.error));
    };
  }
  const id = ++seq;
  return new Promise((res, rej) => {
    pending.set(id, { res, rej });
    worker!.postMessage({ id, op, file, offset, data }, data ? [data] : []);
  });
}

let syncHandlesOk: boolean | null = null;
async function supportsSyncHandles(): Promise<boolean> {
  if (syncHandlesOk != null) return syncHandlesOk;
  try {
    await workerCall('size', '__probe__');
    await workerCall('close', '__probe__');
    syncHandlesOk = true;
  } catch {
    syncHandlesOk = false;
  }
  return syncHandlesOk;
}

/** In-place, flushed-per-chunk writer (worker) with a createWritable fallback. */
async function openWriter(file: string): Promise<Writer> {
  if (typeof Worker !== 'undefined' && (await supportsSyncHandles())) {
    return {
      size: () => workerCall('size', file),
      write: async (offset, data) => {
        const copy = data.slice().buffer;
        await workerCall('write', file, offset, copy);
      },
      truncate: (n) => workerCall('truncate', file, n),
      close: () => workerCall('close', file),
    };
  }
  // Fallback: data is committed when the writer closes (on pause, error or completion).
  const fh = await (await dir()).getFileHandle(file, { create: true });
  let size = (await fh.getFile()).size;
  const w = await (fh as any).createWritable({ keepExistingData: true });
  return {
    size: async () => size,
    write: async (offset, data) => {
      await w.write({ type: 'write', position: offset, data });
      size = Math.max(size, offset + data.byteLength);
    },
    truncate: async (n) => {
      await w.truncate(n);
      size = n;
    },
    close: () => w.close(),
  };
}

// ---------------- queue ----------------

function maxParallel() {
  const q = networkMonitor.snapshot().quality;
  return q === 'good' || q === 'excellent' ? 2 : 1;
}

function pump() {
  const running = Object.values(entries).filter((e) => e.state === 'downloading').length;
  const next = Object.values(entries)
    .filter((e) => e.state === 'queued')
    .sort((a, b) => a.addedAt - b.addedAt);
  for (let i = 0; i < Math.max(0, maxParallel() - running) && i < next.length; i++) void run(next[i].id);
}

export interface StorageInfo {
  usedBytes?: number;
  quotaBytes?: number;
  freeBytes?: number;
  persistent?: boolean;
}

export async function storageInfo(): Promise<StorageInfo> {
  const est = await navigator.storage?.estimate?.().catch(() => undefined);
  const persistent = await navigator.storage?.persisted?.().catch(() => undefined);
  return { usedBytes: est?.usage, quotaBytes: est?.quota, freeBytes: est?.quota != null && est.usage != null ? est.quota - est.usage : undefined, persistent };
}

/** Start (or re-use) a download. Returns the entry id that holds the file. */
export async function startDownload(m: DownloadMeta): Promise<string> {
  if (!downloadsSupported()) throw new Error('This browser cannot store downloads');
  // Never download the same file twice.
  const same = Object.values(entries).find((e) => e.id === m.id || e.url === m.url);
  if (same && same.state !== 'error') {
    if (same.state === 'paused') resumeDownload(same.id);
    return same.id;
  }
  if (m.expectedBytes) {
    const st = await storageInfo();
    if (st.freeBytes != null && m.expectedBytes > st.freeBytes * 0.9) throw new Error(`Not enough storage: needs ${(m.expectedBytes / 1e6).toFixed(0)} MB, about ${(st.freeBytes / 1e6).toFixed(0)} MB free`);
  }
  entries = { ...entries, [m.id]: { ...m, file: same?.file || fileName(m.id), bytes: 0, total: m.expectedBytes, state: 'queued', addedAt: Date.now() } };
  save();
  navigator.storage.persist?.().catch(() => {});
  pump();
  return m.id;
}

async function run(id: string) {
  const e = entries[id];
  if (!e || controllers.has(id)) return;
  const ctrl = new AbortController();
  controllers.set(id, ctrl);
  update(id, { state: 'downloading', error: undefined });
  let w: Writer | null = null;
  try {
    w = await openWriter(e.file);
    let have = await w.size();
    let total = e.total;
    let resumable = e.resumable;
    let speed = e.speed || 0;
    let attempt = 0;
    for (;;) {
      if (total && have >= total) break;
      if (typeof navigator !== 'undefined' && navigator.onLine === false) {
        update(id, { state: 'waiting', error: 'Waiting for a connection' });
        await new Promise<void>((r) => window.addEventListener('online', () => r(), { once: true }));
        update(id, { state: 'downloading', error: undefined });
      }
      // ~8 s of data per request, so progress is saved often on slow links and
      // overhead stays low on fast ones.
      const chunk = Math.max(256 * 1024, Math.min(8 * 1024 * 1024, Math.round((speed || 100_000) * 8)));
      const headers: Record<string, string> = { ...(e.headers || {}) };
      const wantRange = resumable !== false;
      if (wantRange) headers.Range = `bytes=${have}-${total ? Math.min(total, have + chunk) - 1 : have + chunk - 1}`;
      const t0 = performance.now();
      let res: Response;
      try {
        res = await fetch(e.url, { headers, signal: ctrl.signal });
      } catch (err) {
        if (ctrl.signal.aborted) throw err;
        if (attempt === 0 && have === 0 && navigator.onLine !== false) throw new Error("This source doesn't allow saving for offline use (no cross-origin access).");
        if (++attempt > 8) throw new Error('Connection kept failing');
        update(id, { error: `Connection problem, retrying (${attempt})` });
        await sleep(backoffDelay(attempt, 1000, 30_000), ctrl.signal);
        continue;
      }
      if (res.status === 416) break; // nothing left
      if (res.status >= 500 || res.status === 429) {
        if (++attempt > 8) throw new Error(`Server error HTTP ${res.status}`);
        await sleep(backoffDelay(attempt, 1000, 30_000), ctrl.signal);
        continue;
      }
      if (!res.ok) throw new Error(res.status === 401 || res.status === 403 ? 'The server refused (login expired or downloads not allowed).' : `HTTP ${res.status}`);
      if (res.status === 200) {
        // Server ignored the range: it can't resume. Start over and stream it whole.
        resumable = false;
        if (have > 0) await w.truncate(0);
        have = 0;
        total = Number(res.headers.get('content-length')) || total;
      } else {
        resumable = true;
        total = Number(res.headers.get('content-range')?.split('/')[1]) || total;
      }
      if (total) {
        const st = await storageInfo();
        if (st.freeBytes != null && total - have > st.freeBytes) throw new Error('Not enough storage space on this device');
      }
      update(id, { total, resumable });
      const reader = res.body!.getReader();
      let lastUi = 0;
      let got = 0;
      try {
        for (;;) {
          const { done, value } = await reader.read();
          if (done) break;
          await w.write(have, value);
          have += value.byteLength;
          got += value.byteLength;
          const now = performance.now();
          if (now - lastUi > 500) {
            lastUi = now;
            const inst = (got * 1000) / Math.max(1, now - t0);
            speed = speed ? speed * 0.7 + inst * 0.3 : inst;
            update(id, { bytes: have, speed });
          }
        }
      } catch (err) {
        if (ctrl.signal.aborted) throw err;
        // Mid-chunk drop: everything written so far is kept; continue from there.
        if (++attempt > 8) throw new Error('Connection kept dropping');
        update(id, { bytes: have, error: `Connection dropped, resuming (${attempt})` });
        await sleep(backoffDelay(attempt, 1000, 30_000), ctrl.signal);
        continue;
      }
      networkMonitor.addTransfer(got, performance.now() - t0);
      attempt = 0;
      update(id, { bytes: have, speed, error: undefined });
      if (!resumable) break; // whole file streamed in one response
      if (!total) {
        // Unknown size and the server returned less than asked: that was the end.
        if (got < chunk) break;
      }
    }
    await w.close();
    w = null;
    const done = { ...entries[id], state: 'done' as const, bytes: have, total: have, completedAt: Date.now(), error: undefined };
    entries = { ...entries, [id]: done };
    save();
    log(done, 'completed');
  } catch (err) {
    await w?.close().catch(() => {});
    if (ctrl.signal.aborted) {
      if (entries[id]) update(id, { state: 'paused', error: undefined });
    } else if (entries[id]) {
      update(id, { state: 'error', error: err instanceof Error ? err.message : String(err) });
      log(entries[id], 'failed');
    }
  } finally {
    controllers.delete(id);
    pump();
  }
}

export function pauseDownload(id: string) {
  controllers.get(id)?.abort();
  if (entries[id]?.state === 'queued' || entries[id]?.state === 'waiting') update(id, { state: 'paused' });
}

export function resumeDownload(id: string) {
  const e = entries[id];
  if (!e || e.state === 'done' || controllers.has(id)) return;
  update(id, { state: 'queued', error: undefined });
  pump();
}

async function deleteFile(e: DownloadEntry) {
  try {
    await workerCall('close', e.file).catch(() => {});
    await (await dir()).removeEntry(e.file);
  } catch {
    /* already gone */
  }
}

/** Stop and throw away a partial download. */
export async function cancelDownload(id: string) {
  const e = entries[id];
  if (!e) return;
  controllers.get(id)?.abort();
  await new Promise((r) => setTimeout(r, 50));
  await deleteFile(e);
  log(e, 'cancelled');
  const { [id]: _gone, ...rest } = entries;
  entries = rest;
  save();
}

export async function removeDownload(id: string) {
  const e = entries[id];
  if (!e) return;
  pauseDownload(id);
  await deleteFile(e);
  log(e, e.state === 'done' ? 'removed' : 'cancelled');
  const u = urls.get(id);
  if (u) URL.revokeObjectURL(u);
  urls.delete(id);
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

/** Find a completed download of this exact file (for playback dedupe). */
export function downloadedByUrl(url: string): DownloadEntry | undefined {
  return Object.values(entries).find((e) => e.url === url && e.state === 'done');
}

/** Save a copy outside the app (Downloads folder / chosen location where supported). */
export async function exportDownload(id: string) {
  const e = entries[id];
  if (!e || e.state !== 'done') return;
  const f = await (await (await dir()).getFileHandle(e.file)).getFile();
  const ext = (e.mime || '').includes('webm') ? 'webm' : (e.mime || '').includes('ogg') ? 'ogg' : e.kind === 'audio' ? 'mp3' : 'mp4';
  const name = `${e.title.replace(/[\\/:*?"<>|]+/g, ' ').trim()}.${ext}`;
  const picker = (window as any).showSaveFilePicker;
  if (picker) {
    try {
      const h = await picker({ suggestedName: name });
      const w = await h.createWritable();
      await f.stream().pipeTo(w);
      return;
    } catch (err) {
      if ((err as Error)?.name === 'AbortError') return;
    }
  }
  const a = document.createElement('a');
  a.href = URL.createObjectURL(f);
  a.download = name;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 60_000);
}

/** Resume interrupted downloads when the app starts or comes back online. */
export function resumeAll() {
  for (const e of Object.values(entries)) if (e.state === 'downloading' || e.state === 'waiting') update(e.id, { state: 'queued' });
  pump();
}
if (typeof window !== 'undefined') window.addEventListener('online', () => pump());
