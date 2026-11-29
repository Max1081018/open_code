/** Title normalisation and fuzzy matching used by search and by providers. */

const ROMAN: Record<string, string> = { ii: '2', iii: '3', iv: '4', v: '5', vi: '6', vii: '7', viii: '8', ix: '9', x: '10' };

export function normalize(s: string): string {
  return s
    .normalize('NFKD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/&/g, ' and ')
    .replace(/['’`]/g, '')
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .split(' ')
    .filter(Boolean)
    .map((w) => ROMAN[w] ?? w)
    .join(' ')
    .trim();
}

/** Normalised form without leading articles, used as a dedupe key. */
export function titleKey(s: string): string {
  return normalize(s).replace(/^(the|a|an|le|la|les|el|los|las|der|die|das) /, '');
}

/** Optimal-string-alignment (restricted Damerau–Levenshtein) distance. */
export function editDistance(a: string, b: string): number {
  if (a === b) return 0;
  const m = a.length;
  const n = b.length;
  if (!m) return n;
  if (!n) return m;
  let prev2 = new Array<number>(n + 1).fill(0);
  let prev = Array.from({ length: n + 1 }, (_, j) => j);
  let cur = new Array<number>(n + 1).fill(0);
  for (let i = 1; i <= m; i++) {
    cur[0] = i;
    for (let j = 1; j <= n; j++) {
      const cost = a[i - 1] === b[j - 1] ? 0 : 1;
      cur[j] = Math.min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost);
      if (i > 1 && j > 1 && a[i - 1] === b[j - 2] && a[i - 2] === b[j - 1]) cur[j] = Math.min(cur[j], prev2[j - 2] + 1);
    }
    [prev2, prev, cur] = [prev, cur, prev2];
  }
  return prev[n];
}

function trigrams(s: string): Set<string> {
  const p = `  ${s} `;
  const out = new Set<string>();
  for (let i = 0; i < p.length - 2; i++) out.add(p.slice(i, i + 3));
  return out;
}

export function trigramSimilarity(a: string, b: string): number {
  const A = trigrams(a);
  const B = trigrams(b);
  let inter = 0;
  A.forEach((g) => B.has(g) && inter++);
  return inter / (A.size + B.size - inter || 1);
}

/**
 * 0..1 similarity between a user query and a title. Rewards prefix matches (typing
 * in progress), whole-word containment and small typo distances.
 */
export function similarity(query: string, title: string): number {
  const q = titleKey(query);
  const t = titleKey(title);
  if (!q || !t) return 0;
  if (q === t) return 1;
  if (t.startsWith(q)) return 0.9 + 0.08 * (q.length / t.length);
  const qWords = q.split(' ');
  const tWords = t.split(' ');
  // Every query word matches (prefix or small typo) some title word.
  let wordHits = 0;
  for (const w of qWords) {
    const hit = tWords.some((tw) => tw.startsWith(w) || (w.length > 3 && editDistance(w, tw) <= (w.length > 6 ? 2 : 1)));
    if (hit) wordHits++;
  }
  const wordScore = wordHits / qWords.length;
  const dist = editDistance(q, t);
  const editScore = 1 - dist / Math.max(q.length, t.length);
  const tri = trigramSimilarity(q, t);
  const coverage = Math.min(1, q.length / t.length);
  return Math.max(editScore, tri, wordScore * (0.6 + 0.3 * coverage));
}

export function bestSimilarity(query: string, names: (string | undefined)[]): number {
  let best = 0;
  for (const n of names) if (n) best = Math.max(best, similarity(query, n));
  return best;
}

export interface ParsedQuery {
  text: string;
  year?: number;
  season?: number;
  episode?: number;
  kind?: 'movie' | 'tv';
}

/** Pull structure out of free text: "dark s01e03", "matrix 1999", "breaking bad season 2". */
export function parseQuery(raw: string): ParsedQuery {
  let text = ` ${raw} `;
  const out: ParsedQuery = { text: '' };
  const se = text.match(/\bs(\d{1,2})\s*e(\d{1,3})\b/i) || text.match(/\b(\d{1,2})x(\d{1,3})\b/);
  if (se) {
    out.season = +se[1];
    out.episode = +se[2];
    out.kind = 'tv';
    text = text.replace(se[0], ' ');
  }
  const season = text.match(/\bseason\s*(\d{1,2})\b/i);
  if (season) {
    out.season = +season[1];
    out.kind = 'tv';
    text = text.replace(season[0], ' ');
  }
  const ep = text.match(/\bep(?:isode)?\s*(\d{1,3})\b/i);
  if (ep) {
    out.episode = +ep[1];
    out.kind = 'tv';
    text = text.replace(ep[0], ' ');
  }
  const year = text.match(/[\s(]((?:19|20)\d{2})[\s)]/);
  // Only treat a year as a filter when there is other text ("1917" alone is a title).
  if (year && text.replace(year[0], ' ').trim()) {
    out.year = +year[1];
    text = text.replace(year[0], ' ');
  }
  out.text = text.replace(/\s+/g, ' ').trim();
  return out;
}

/** A shortened query that survives typos in later letters: "intersteller" -> "inters". */
export function typoTolerantVariant(q: string): string | null {
  const words = normalize(q).split(' ').filter(Boolean);
  if (!words.length) return null;
  const cut = words.map((w) => (w.length > 4 ? w.slice(0, Math.max(3, Math.ceil(w.length * 0.55))) : w));
  const v = cut.join(' ');
  return v !== words.join(' ') ? v : words.length > 1 ? words.slice(0, -1).join(' ') : null;
}
