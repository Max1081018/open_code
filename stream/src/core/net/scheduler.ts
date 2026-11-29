/**
 * A priority request limiter.
 *
 * On a slow link, ten parallel requests do not finish ten times faster — they split
 * the same pipe ten ways and every one of them arrives late. The limiter caps
 * concurrency according to measured network quality, and playback-critical work
 * (priority 0) always jumps ahead of metadata and artwork.
 */
import type { NetQuality } from './monitor';

export const enum Priority {
  Playback = 0,
  Interactive = 1,
  Background = 2,
}

interface Job {
  priority: Priority;
  seq: number;
  run: () => void;
}

export function concurrencyFor(q: NetQuality): number {
  switch (q) {
    case 'offline':
      return 1;
    case 'very-poor':
      return 2;
    case 'poor':
      return 3;
    case 'fair':
      return 4;
    default:
      return 6;
  }
}

export class RequestScheduler {
  private queue: Job[] = [];
  private active = 0;
  private seq = 0;
  constructor(public limit = 4) {}

  setLimit(n: number) {
    this.limit = Math.max(1, n);
    this.pump();
  }

  get pending() {
    return this.queue.length;
  }
  get running() {
    return this.active;
  }

  schedule<T>(fn: () => Promise<T>, priority: Priority = Priority.Interactive, signal?: AbortSignal): Promise<T> {
    return new Promise<T>((resolve, reject) => {
      const job: Job = {
        priority,
        seq: this.seq++,
        run: () => {
          this.active++;
          fn()
            .then(resolve, reject)
            .finally(() => {
              this.active--;
              this.pump();
            });
        },
      };
      if (signal) {
        if (signal.aborted) return reject(signal.reason ?? new DOMException('Aborted', 'AbortError'));
        signal.addEventListener(
          'abort',
          () => {
            const i = this.queue.indexOf(job);
            if (i >= 0) {
              this.queue.splice(i, 1);
              reject(signal.reason ?? new DOMException('Aborted', 'AbortError'));
            }
          },
          { once: true },
        );
      }
      this.queue.push(job);
      this.queue.sort((a, b) => a.priority - b.priority || a.seq - b.seq);
      this.pump();
    });
  }

  private pump() {
    // Playback-priority work may exceed the cap by one so it is never stuck behind artwork.
    while (this.queue.length) {
      const head = this.queue[0];
      const cap = head.priority === Priority.Playback ? this.limit + 1 : this.limit;
      if (this.active >= cap) return;
      this.queue.shift();
      head.run();
    }
  }
}

export const scheduler = new RequestScheduler(4);
