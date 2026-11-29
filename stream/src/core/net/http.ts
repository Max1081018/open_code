/**
 * Small, dependency-free HTTP helpers shared by every provider and probe.
 *
 * Everything here is cancellable: callers pass an AbortSignal and an explicit
 * timeout, and the two are merged so a slow request never outlives the screen
 * that asked for it.
 */

export class HttpError extends Error {
  constructor(
    message: string,
    readonly status: number,
    readonly url: string,
  ) {
    super(message);
    this.name = 'HttpError';
  }
  /** 4xx (other than 408/429) will not get better by retrying. */
  get retryable(): boolean {
    return this.status === 0 || this.status === 408 || this.status === 429 || this.status >= 500;
  }
}

export class TimeoutError extends Error {
  constructor(readonly url: string, readonly ms: number) {
    super(`Timed out after ${ms} ms`);
    this.name = 'TimeoutError';
  }
}

export function isAbort(err: unknown): boolean {
  return err instanceof DOMException && err.name === 'AbortError';
}

/** Combine several signals into one that aborts when any of them does. */
export function anySignal(signals: (AbortSignal | undefined)[]): { signal: AbortSignal; dispose: () => void } {
  const ctrl = new AbortController();
  const cleanups: (() => void)[] = [];
  for (const s of signals) {
    if (!s) continue;
    if (s.aborted) {
      ctrl.abort(s.reason);
      break;
    }
    const on = () => ctrl.abort(s.reason);
    s.addEventListener('abort', on, { once: true });
    cleanups.push(() => s.removeEventListener('abort', on));
  }
  return { signal: ctrl.signal, dispose: () => cleanups.forEach((c) => c()) };
}

export interface FetchOpts extends RequestInit {
  timeoutMs?: number;
  signal?: AbortSignal;
}

/** fetch() with a hard timeout that is reported as TimeoutError, not a vague abort. */
export async function fetchWithTimeout(url: string, opts: FetchOpts = {}): Promise<Response> {
  const { timeoutMs = 10_000, signal, ...init } = opts;
  const timer = new AbortController();
  const t = setTimeout(() => timer.abort(new TimeoutError(url, timeoutMs)), timeoutMs);
  const merged = anySignal([signal, timer.signal]);
  try {
    return await fetch(url, { ...init, signal: merged.signal });
  } catch (err) {
    if (timer.signal.aborted && !signal?.aborted) throw new TimeoutError(url, timeoutMs);
    throw err;
  } finally {
    clearTimeout(t);
    merged.dispose();
  }
}

export interface RetryOpts {
  retries?: number;
  baseDelayMs?: number;
  maxDelayMs?: number;
  signal?: AbortSignal;
  /** Return false to stop retrying for this error. */
  shouldRetry?: (err: unknown, attempt: number) => boolean;
}

export function sleep(ms: number, signal?: AbortSignal): Promise<void> {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) return reject(signal.reason ?? new DOMException('Aborted', 'AbortError'));
    const t = setTimeout(() => {
      signal?.removeEventListener('abort', on);
      resolve();
    }, ms);
    const on = () => {
      clearTimeout(t);
      reject(signal?.reason ?? new DOMException('Aborted', 'AbortError'));
    };
    signal?.addEventListener('abort', on, { once: true });
  });
}

/** Exponential backoff with full jitter, so many clients never retry in lockstep. */
export function backoffDelay(attempt: number, base = 400, max = 8000, rand = Math.random): number {
  const cap = Math.min(max, base * 2 ** attempt);
  return Math.round(cap / 2 + rand() * (cap / 2));
}

export function defaultShouldRetry(err: unknown): boolean {
  if (isAbort(err)) return false;
  if (err instanceof HttpError) return err.retryable;
  // TimeoutError and network TypeErrors are worth another go.
  return true;
}

export async function withRetry<T>(fn: (attempt: number) => Promise<T>, opts: RetryOpts = {}): Promise<T> {
  const { retries = 2, baseDelayMs = 400, maxDelayMs = 8000, signal, shouldRetry = defaultShouldRetry } = opts;
  let lastErr: unknown;
  for (let attempt = 0; attempt <= retries; attempt++) {
    try {
      return await fn(attempt);
    } catch (err) {
      lastErr = err;
      if (attempt === retries || !shouldRetry(err, attempt) || signal?.aborted) throw err;
      await sleep(backoffDelay(attempt, baseDelayMs, maxDelayMs), signal);
    }
  }
  throw lastErr;
}

/** GET JSON with timeout + retry. Throws HttpError on non-2xx. */
export async function getJson<T>(url: string, opts: FetchOpts & { retries?: number } = {}): Promise<T> {
  const { retries = 1, ...rest } = opts;
  return withRetry(
    async () => {
      const res = await fetchWithTimeout(url, { ...rest, headers: { Accept: 'application/json', ...(rest.headers || {}) } });
      if (!res.ok) throw new HttpError(`HTTP ${res.status}`, res.status, url);
      return (await res.json()) as T;
    },
    { retries, signal: rest.signal },
  );
}
