/**
 * Sync engine: pushes the outbox, pulls remote changes since a server cursor,
 * merges with last-writer-wins. Transport-agnostic (see supabase.ts) so it can be
 * tested against an in-memory remote with the same semantics as the SQL function.
 *
 * Guarantees:
 *  - local writes never wait for the network and are never dropped: a record
 *    leaves the outbox only after the server accepted (or already had newer) data,
 *    and only if it was not modified again meanwhile;
 *  - a device that was offline for a week cannot overwrite newer edits made
 *    elsewhere (server-side `updated_ms` comparison);
 *  - pulled records never overwrite newer unsynced local edits.
 */
import type { Outbox, Rec, SyncedMap } from '../store/synced';
import { readJson, writeJson } from '../store/kv';

export interface RemoteRow {
  collection: string;
  key: string;
  value: unknown;
  deleted: boolean;
  updated_ms: number;
  synced_at?: string;
}

export interface Remote {
  /** Upsert with LWW; returns the number of rows that changed. */
  push(rows: RemoteRow[]): Promise<number>;
  /** Rows with a server cursor strictly greater than `since`, oldest first. */
  pull(since: string | null, limit: number): Promise<RemoteRow[]>;
}

export type SyncState = 'signed-out' | 'idle' | 'syncing' | 'offline' | 'error';

export interface SyncStatus {
  state: SyncState;
  pending: number;
  lastSyncAt?: number;
  error?: string;
}

export class SyncEngine {
  private remote: Remote | null = null;
  private userId: string | null = null;
  private running: Promise<void> | null = null;
  private again = false;
  private timer: ReturnType<typeof setTimeout> | null = null;
  private status: SyncStatus;
  private listeners = new Set<(s: SyncStatus) => void>();

  constructor(
    private maps: Record<string, SyncedMap<any>>,
    private outbox: Outbox,
    private opts: { debounceMs?: number; online?: () => boolean; ns?: string } = {},
  ) {
    this.status = { state: 'signed-out', pending: outbox.size() };
    outbox.subscribe(() => {
      this.setStatus({ pending: outbox.size() });
      this.schedule();
    });
  }

  get snapshot() {
    return this.status;
  }

  subscribe(fn: (s: SyncStatus) => void) {
    this.listeners.add(fn);
    fn(this.status);
    return () => this.listeners.delete(fn);
  }

  private setStatus(p: Partial<SyncStatus>) {
    this.status = { ...this.status, ...p };
    this.listeners.forEach((l) => l(this.status));
  }

  private cursorKey() {
    return `${this.opts.ns ?? 'os'}.syncCursor.${this.userId}`;
  }

  /** Attach to an account. First attach for a user pulls everything and pushes all local data. */
  attach(userId: string, remote: Remote) {
    const seenKey = `${this.opts.ns ?? 'os'}.syncSeen.${userId}`;
    const first = !readJson<string | null>(seenKey, null);
    this.userId = userId;
    this.remote = remote;
    if (first) {
      // Merge this device's existing library into the account.
      for (const [name, m] of Object.entries(this.maps)) for (const k of Object.keys(m.records())) if (!m.isLocalOnly?.(k)) this.outbox.mark(name, k);
      writeJson(seenKey, '1');
    }
    this.setStatus({ state: 'idle', error: undefined });
    return this.syncNow();
  }

  detach() {
    this.remote = null;
    this.userId = null;
    this.setStatus({ state: 'signed-out' });
  }

  schedule() {
    if (!this.remote) return;
    if (this.timer) clearTimeout(this.timer);
    this.timer = setTimeout(() => void this.syncNow(), this.opts.debounceMs ?? 1500);
  }

  syncNow(): Promise<void> {
    if (!this.remote) return Promise.resolve();
    if (this.running) {
      this.again = true;
      return this.running;
    }
    this.running = this.run().finally(() => {
      this.running = null;
      if (this.again) {
        this.again = false;
        void this.syncNow();
      }
    });
    return this.running;
  }

  private async run() {
    const online = this.opts.online ?? (() => typeof navigator === 'undefined' || navigator.onLine !== false);
    if (!online()) return this.setStatus({ state: 'offline' });
    const remote = this.remote!;
    this.setStatus({ state: 'syncing' });
    try {
      // 1) push
      const items = this.outbox.entries();
      for (let i = 0; i < items.length; i += 200) {
        const batch = items.slice(i, i + 200);
        const versions = new Map<string, number>();
        const rows: RemoteRow[] = [];
        for (const it of batch) {
          const m = this.maps[it.collection];
          const r: Rec<unknown> | undefined = m?.record(it.key);
          if (!r || m.isLocalOnly?.(it.key)) continue;
          versions.set(`${it.collection}\u0000${it.key}`, r.u);
          rows.push({ collection: it.collection, key: it.key, value: r.d ? null : r.v, deleted: !!r.d, updated_ms: r.u });
        }
        if (rows.length) await remote.push(rows);
        this.outbox.clear(batch, versions, (c, k) => this.maps[c]?.record(k)?.u);
      }
      // 2) pull
      let cursor = readJson<string | null>(this.cursorKey(), null);
      for (;;) {
        const rows = await remote.pull(cursor, 1000);
        for (const row of rows) {
          this.maps[row.collection]?.applyRemote(row.key, { v: row.deleted ? null : row.value, u: Number(row.updated_ms), d: row.deleted });
          if (row.synced_at) cursor = row.synced_at;
        }
        writeJson(this.cursorKey(), cursor);
        if (rows.length < 1000) break;
      }
      this.setStatus({ state: 'idle', lastSyncAt: Date.now(), error: undefined, pending: this.outbox.size() });
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      this.setStatus({ state: online() ? 'error' : 'offline', error: msg });
      // Retry with backoff; the outbox still holds everything.
      if (this.timer) clearTimeout(this.timer);
      this.timer = setTimeout(() => void this.syncNow(), 15_000);
    }
  }
}
