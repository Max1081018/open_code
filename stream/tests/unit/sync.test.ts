import { describe, it, expect } from 'vitest';
import { SyncedMap, createOutbox } from '../../src/core/store/synced';
import { SyncEngine, type Remote, type RemoteRow } from '../../src/core/sync/engine';

/** Same semantics as supabase/migrations/0001_user_data.sql sync_push + pull. */
function fakeServer() {
  const rows = new Map<string, RemoteRow & { seq: number }>();
  let seq = 0;
  let down = false;
  const remote: Remote = {
    async push(batch) {
      if (down) throw new Error('network down');
      let n = 0;
      for (const r of batch) {
        const id = `${r.collection}\u0000${r.key}`;
        const cur = rows.get(id);
        if (!cur || cur.updated_ms < r.updated_ms) {
          rows.set(id, { ...r, seq: ++seq, synced_at: String(seq).padStart(10, '0') });
          n++;
        }
      }
      return n;
    },
    async pull(since, limit) {
      if (down) throw new Error('network down');
      return [...rows.values()].filter((r) => !since || r.synced_at! > since).sort((a, b) => a.seq - b.seq).slice(0, limit);
    },
  };
  return { remote, rows, setDown: (v: boolean) => (down = v) };
}

function device(name: string, online = () => true) {
  const outbox = createOutbox(`${name}.outbox`);
  const progress = new SyncedMap<any>('progress', `${name}.progress`, outbox);
  const watchlist = new SyncedMap<any>('watchlist', `${name}.watchlist`, outbox);
  const engine = new SyncEngine({ progress, watchlist }, outbox, { debounceMs: 1e9, online, ns: name });
  return { outbox, progress, watchlist, engine };
}

describe('local-first sync', () => {
  it('carries a library from one device to another', async () => {
    const s = fakeServer();
    const a = device('a1');
    a.progress.set('movie:1', { position: 120 });
    a.watchlist.set('tv:2', { title: 'Show' });
    await a.engine.attach('u1', s.remote);
    expect(a.outbox.size()).toBe(0);
    const b = device('b1');
    await b.engine.attach('u1', s.remote);
    expect(b.progress.value('movie:1')).toEqual({ position: 120 });
    expect(b.watchlist.value('tv:2')).toEqual({ title: 'Show' });
  });

  it('keeps changes made offline and pushes them when the connection returns', async () => {
    const s = fakeServer();
    let online = true;
    const a = device('a2', () => online);
    await a.engine.attach('u2', s.remote);
    online = false;
    s.setDown(true);
    a.progress.set('movie:1', { position: 300 });
    await a.engine.syncNow();
    expect(a.engine.snapshot.state).toBe('offline');
    expect(a.outbox.size()).toBe(1); // nothing lost
    online = true;
    s.setDown(false);
    await a.engine.syncNow();
    expect(a.outbox.size()).toBe(0);
    expect((s.rows.get('progress\u0000movie:1')!.value as any).position).toBe(300);
  });

  it('resolves conflicts by last write: a stale offline device cannot clobber newer progress', async () => {
    const s = fakeServer();
    const phone = device('p3');
    const tv = device('t3');
    await phone.engine.attach('u3', s.remote);
    await tv.engine.attach('u3', s.remote);
    phone.progress.set('movie:1', { position: 100 }, 1_000);
    tv.progress.set('movie:1', { position: 2_000 }, 5_000); // watched further, later
    await tv.engine.syncNow();
    await phone.engine.syncNow(); // phone pushes its older edit, then pulls
    expect(phone.progress.value('movie:1')).toEqual({ position: 2_000 });
    expect((s.rows.get('progress\u0000movie:1')!.value as any).position).toBe(2_000);
  });

  it('propagates deletions as tombstones', async () => {
    const s = fakeServer();
    const a = device('a4');
    const b = device('b4');
    a.watchlist.set('m:1', { t: 1 });
    await a.engine.attach('u4', s.remote);
    await b.engine.attach('u4', s.remote);
    expect(b.watchlist.value('m:1')).toBeTruthy();
    a.watchlist.delete('m:1');
    await a.engine.syncNow();
    await b.engine.syncNow();
    expect(b.watchlist.value('m:1')).toBeUndefined();
  });

  it('does not drop an edit made while a push is in flight', async () => {
    const s = fakeServer();
    const a = device('a5');
    await a.engine.attach('u5', s.remote);
    const realPush = s.remote.push;
    s.remote.push = async (rows) => {
      a.progress.set('movie:9', { position: 999 }); // user keeps watching during the request
      return realPush(rows);
    };
    a.progress.set('movie:9', { position: 1 });
    await a.engine.syncNow();
    s.remote.push = realPush;
    expect(a.outbox.size()).toBe(1); // the newer edit is still queued
    await a.engine.syncNow();
    expect((s.rows.get('progress\u0000movie:9')!.value as any).position).toBe(999);
  });
});

describe('private keys', () => {
  it('never pushes local-only records (pasted links), even on first sign-in', async () => {
    const s = fakeServer();
    const outbox = createOutbox('lo.outbox');
    const progress = new SyncedMap<any>('progress', 'lo.progress', outbox, 100, (k) => k.startsWith('url:'));
    progress.set('url:https://cdn.example/v.m3u8?token=SECRET', { position: 5 });
    progress.set('tmdb:movie:1', { position: 9 });
    const engine = new SyncEngine({ progress }, outbox, { debounceMs: 1e9, ns: 'lo' });
    await engine.attach('u9', s.remote);
    expect([...s.rows.keys()]).toEqual(['progress\u0000tmdb:movie:1']);
  });
});
