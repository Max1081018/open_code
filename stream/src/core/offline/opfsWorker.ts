/// <reference lib="webworker" />
/**
 * OPFS writer worker. Sync access handles (worker-only) write in place and can
 * be flushed after every chunk, so an interrupted download keeps every byte it
 * already flushed — unlike createWritable(), which only commits on close().
 */
const handles = new Map<string, any>();

async function handle(file: string) {
  let h = handles.get(file);
  if (!h) {
    const root = await navigator.storage.getDirectory();
    const dir = await root.getDirectoryHandle('downloads', { create: true });
    const fh = await dir.getFileHandle(file, { create: true });
    h = await (fh as any).createSyncAccessHandle();
    handles.set(file, h);
  }
  return h;
}

self.onmessage = async (e: MessageEvent) => {
  const { id, op, file, offset, data } = e.data;
  try {
    let result: unknown = null;
    if (op === 'size') result = (await handle(file)).getSize();
    else if (op === 'write') {
      const h = await handle(file);
      h.write(new Uint8Array(data), { at: offset });
      h.flush();
      result = h.getSize();
    } else if (op === 'truncate') {
      const h = await handle(file);
      h.truncate(offset);
      h.flush();
    } else if (op === 'close') {
      handles.get(file)?.close();
      handles.delete(file);
    }
    (self as any).postMessage({ id, ok: true, result });
  } catch (err) {
    (self as any).postMessage({ id, ok: false, error: String((err as Error)?.message || err) });
  }
};
