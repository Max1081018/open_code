/** Tiny persistent stores. localStorage for small user state, IndexedDB for the
 *  metadata cache. Every access is guarded: private mode or a full disk must
 *  never break playback. */

const mem = new Map<string, string>();

function ls(): Storage | null {
  try {
    return typeof localStorage !== 'undefined' ? localStorage : null;
  } catch {
    return null;
  }
}

export function readJson<T>(key: string, fallback: T): T {
  try {
    const raw = ls()?.getItem(key) ?? mem.get(key) ?? null;
    return raw == null ? fallback : (JSON.parse(raw) as T);
  } catch {
    return fallback;
  }
}

export function writeJson(key: string, value: unknown) {
  const raw = JSON.stringify(value);
  mem.set(key, raw);
  try {
    ls()?.setItem(key, raw);
  } catch {
    /* quota or private mode: in-memory copy still works for this session */
  }
}

type Listener = () => void;

/** A reactive, persisted value. */
export class Persisted<T> {
  private value: T;
  private listeners = new Set<Listener>();
  constructor(
    private key: string,
    fallback: T,
  ) {
    this.value = readJson(key, fallback);
  }
  get(): T {
    return this.value;
  }
  set(v: T) {
    this.value = v;
    writeJson(this.key, v);
    this.listeners.forEach((l) => l());
  }
  update(fn: (v: T) => T) {
    this.set(fn(this.value));
  }
  subscribe(l: Listener): () => void {
    this.listeners.add(l);
    return () => this.listeners.delete(l);
  }
}

// ---------- IndexedDB TTL cache ----------

const DB = 'open-stream';
const STORE = 'cache';
let dbPromise: Promise<IDBDatabase | null> | null = null;

function openDb(): Promise<IDBDatabase | null> {
  if (dbPromise) return dbPromise;
  dbPromise = new Promise((resolve) => {
    try {
      if (typeof indexedDB === 'undefined') return resolve(null);
      const req = indexedDB.open(DB, 1);
      req.onupgradeneeded = () => req.result.createObjectStore(STORE);
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
  return dbPromise;
}

interface Entry<T> {
  v: T;
  exp: number;
}

const memCache = new Map<string, Entry<unknown>>();
const MEM_MAX = 300;

export async function cacheGet<T>(key: string): Promise<T | undefined> {
  const now = Date.now();
  const m = memCache.get(key);
  if (m && m.exp > now) {
    // refresh LRU position
    memCache.delete(key);
    memCache.set(key, m);
    return m.v as T;
  }
  const db = await openDb();
  if (!db) return undefined;
  return new Promise((resolve) => {
    try {
      const req = db.transaction(STORE, 'readonly').objectStore(STORE).get(key);
      req.onsuccess = () => {
        const e = req.result as Entry<T> | undefined;
        if (e && e.exp > now) {
          memSet(key, e);
          resolve(e.v);
        } else resolve(undefined);
      };
      req.onerror = () => resolve(undefined);
    } catch {
      resolve(undefined);
    }
  });
}

function memSet(key: string, e: Entry<unknown>) {
  memCache.set(key, e);
  if (memCache.size > MEM_MAX) memCache.delete(memCache.keys().next().value as string);
}

export async function cacheSet<T>(key: string, v: T, ttlMs: number) {
  const e = { v, exp: Date.now() + ttlMs };
  memSet(key, e);
  const db = await openDb();
  if (!db) return;
  try {
    db.transaction(STORE, 'readwrite').objectStore(STORE).put(e, key);
  } catch {
    /* ignore */
  }
}

/** Read-through cache with in-flight request de-duplication. */
const inflight = new Map<string, Promise<unknown>>();
export async function cached<T>(key: string, ttlMs: number, fn: () => Promise<T>): Promise<T> {
  const hit = await cacheGet<T>(key);
  if (hit !== undefined) return hit;
  const running = inflight.get(key);
  if (running) return running as Promise<T>;
  const p = fn()
    .then(async (v) => {
      await cacheSet(key, v, ttlMs);
      return v;
    })
    .finally(() => inflight.delete(key));
  inflight.set(key, p);
  return p;
}
