/**
 * Local-first synced storage.
 *
 * Every user-owned datum lives in a collection of records keyed by string:
 *   { v: value | null, u: last-modified ms, d: deleted }
 * Writes go to local storage immediately and mark the record dirty in a
 * persisted outbox. The sync engine pushes dirty records when an account and a
 * connection exist, and merges remote records with last-writer-wins on `u`.
 * Deletions are tombstones so they propagate between devices.
 */
import { readJson, writeJson } from './kv';

export interface Rec<T> {
  v: T | null;
  u: number;
  d?: boolean;
}

type Listener = () => void;

/** Monotonic clock: never issue the same or an older timestamp twice on this device. */
let lastClock = 0;
export function clock(): number {
  const now = Date.now();
  lastClock = now > lastClock ? now : lastClock + 1;
  return lastClock;
}

export interface Outbox {
  mark(collection: string, key: string): void;
  entries(): { collection: string; key: string }[];
  clear(items: { collection: string; key: string }[], versions: Map<string, number>, current: (c: string, k: string) => number | undefined): void;
  size(): number;
  subscribe(l: Listener): () => void;
}

export function createOutbox(storageKey = 'os.outbox'): Outbox {
  let set = new Set<string>(readJson<string[]>(storageKey, []));
  const listeners = new Set<Listener>();
  const save = () => {
    writeJson(storageKey, [...set]);
    listeners.forEach((l) => l());
  };
  return {
    mark(c, k) {
      const id = `${c}\u0000${k}`;
      if (set.has(id)) return;
      set.add(id);
      save();
    },
    entries() {
      return [...set].map((id) => {
        const [collection, key] = id.split('\u0000');
        return { collection, key };
      });
    },
    // Only clear entries whose record was not modified again while pushing.
    clear(items, versions, current) {
      for (const it of items) {
        const id = `${it.collection}\u0000${it.key}`;
        if (current(it.collection, it.key) === versions.get(id)) set.delete(id);
      }
      save();
    },
    size: () => set.size,
    subscribe(l) {
      listeners.add(l);
      return () => listeners.delete(l);
    },
  };
}

export class SyncedMap<T> {
  private recs: Record<string, Rec<T>>;
  private listeners = new Set<Listener>();
  private cache: Record<string, T> | null = null;

  constructor(
    readonly name: string,
    private storageKey: string,
    private outbox: Outbox,
    /** Upper bound on live records (oldest evicted locally; tombstones still sync). */
    private maxLive = 5000,
    /** Keys that must never leave this device (e.g. pasted links that may carry tokens). */
    private localOnly: (key: string) => boolean = () => false,
  ) {
    this.recs = readJson<Record<string, Rec<T>>>(storageKey, {});
  }

  isLocalOnly(key: string) {
    return this.localOnly(key);
  }

  /** Live (non-deleted) values. Stable object between changes (cheap for renders). */
  get(): Record<string, T> {
    if (!this.cache) {
      const out: Record<string, T> = {};
      for (const [k, r] of Object.entries(this.recs)) if (!r.d && r.v != null) out[k] = r.v;
      this.cache = out;
    }
    return this.cache;
  }

  value(key: string): T | undefined {
    const r = this.recs[key];
    return r && !r.d && r.v != null ? r.v : undefined;
  }

  record(key: string): Rec<T> | undefined {
    return this.recs[key];
  }

  records(): Record<string, Rec<T>> {
    return this.recs;
  }

  set(key: string, v: T, u = clock()) {
    this.recs = { ...this.recs, [key]: { v, u } };
    this.evict();
    this.commit([key]);
  }

  delete(key: string) {
    if (!this.recs[key] || this.recs[key].d) return;
    this.recs = { ...this.recs, [key]: { v: null, u: clock(), d: true } };
    this.commit([key]);
  }

  clear() {
    const keys = Object.keys(this.get());
    const u = clock();
    const next = { ...this.recs };
    for (const k of keys) next[k] = { v: null, u, d: true };
    this.recs = next;
    this.commit(keys);
  }

  /** Merge a remote record. Returns true when it replaced local state. */
  applyRemote(key: string, r: Rec<T>): boolean {
    const cur = this.recs[key];
    if (cur && cur.u >= r.u) return false; // local is as new or newer: keep it (it will be pushed)
    this.recs = { ...this.recs, [key]: r.d ? { v: null, u: r.u, d: true } : { v: r.v, u: r.u } };
    this.commit([], false);
    return true;
  }

  private evict() {
    const live = Object.entries(this.recs).filter(([, r]) => !r.d);
    if (live.length <= this.maxLive) return;
    live.sort((a, b) => a[1].u - b[1].u);
    const next = { ...this.recs };
    for (const [k] of live.slice(0, live.length - this.maxLive)) delete next[k];
    this.recs = next;
  }

  private commit(dirtyKeys: string[], markDirty = true) {
    this.cache = null;
    writeJson(this.storageKey, this.recs);
    if (markDirty) for (const k of dirtyKeys) if (!this.localOnly(k)) this.outbox.mark(this.name, k);
    this.listeners.forEach((l) => l());
  }

  subscribe(l: Listener): () => void {
    this.listeners.add(l);
    return () => this.listeners.delete(l);
  }
}

/** A single synced document (settings, search history) on top of a SyncedMap. */
export class SyncedDoc<T> {
  constructor(
    private map: SyncedMap<T>,
    private key: string,
    private fallback: T,
  ) {}
  get(): T {
    return this.map.value(this.key) ?? this.fallback;
  }
  set(v: T) {
    this.map.set(this.key, v);
  }
  update(fn: (v: T) => T) {
    this.set(fn(this.get()));
  }
  subscribe(l: Listener) {
    return this.map.subscribe(l);
  }
}
