import { useEffect, useState, useRef, useCallback } from 'preact/hooks';
import { networkMonitor, type NetSnapshot } from '../core/net/monitor';
import { scheduler, concurrencyFor } from '../core/net/scheduler';

export interface Observable<T> {
  get(): T;
  subscribe(l: () => void): () => void | boolean;
}

export function usePersisted<T>(p: Observable<T>): T {
  const [v, setV] = useState(p.get());
  useEffect(() => p.subscribe(() => setV(p.get())), [p]);
  return v;
}

export interface AsyncState<T> {
  data?: T;
  error?: string;
  loading: boolean;
}

/** Run an abortable async function whenever deps change. */
export function useAsync<T>(fn: (signal: AbortSignal) => Promise<T>, deps: unknown[]): AsyncState<T> & { reload: () => void } {
  const [state, setState] = useState<AsyncState<T>>({ loading: true });
  const [n, setN] = useState(0);
  useEffect(() => {
    const ctrl = new AbortController();
    setState((s) => ({ data: s.data, loading: true }));
    fn(ctrl.signal).then(
      (data) => !ctrl.signal.aborted && setState({ data, loading: false }),
      (err) => !ctrl.signal.aborted && setState({ error: err instanceof Error ? err.message : String(err), loading: false }),
    );
    return () => ctrl.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, n]);
  return { ...state, reload: useCallback(() => setN((x) => x + 1), []) };
}

export function useNet(): NetSnapshot {
  const [s, setS] = useState(networkMonitor.snapshot());
  useEffect(() => networkMonitor.subscribe(setS), []);
  return s;
}

/** Keep the shared request scheduler's concurrency in line with network quality. */
export function useAdaptiveConcurrency() {
  const net = useNet();
  useEffect(() => scheduler.setLimit(concurrencyFor(net.quality)), [net.quality]);
}

export function useDebounced<T>(value: T, ms: number): T {
  const [v, setV] = useState(value);
  useEffect(() => {
    const t = setTimeout(() => setV(value), ms);
    return () => clearTimeout(t);
  }, [value, ms]);
  return v;
}

export function useInterval(fn: () => void, ms: number | null) {
  const ref = useRef(fn);
  ref.current = fn;
  useEffect(() => {
    if (ms == null) return;
    const t = setInterval(() => ref.current(), ms);
    return () => clearInterval(t);
  }, [ms]);
}
