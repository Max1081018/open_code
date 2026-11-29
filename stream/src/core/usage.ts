/** Data-usage accounting: bytes of media actually downloaded, per month (this device). */
import { Persisted } from './store/kv';

export const usage = new Persisted<Record<string, number>>('os.usage', {});

export function addUsage(bytes: number) {
  if (!(bytes > 0)) return;
  const m = new Date().toISOString().slice(0, 7);
  usage.update((u) => ({ ...u, [m]: (u[m] || 0) + bytes }));
}

export function monthUsage(month = new Date().toISOString().slice(0, 7)) {
  return usage.get()[month] || 0;
}
