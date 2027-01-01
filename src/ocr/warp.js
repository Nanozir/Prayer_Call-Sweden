// Finds the table in a hand-held photo, where the paper is tilted, seen at an angle
// or curled so the ruling lines are not straight, and describes how to flatten it.
// Works on plain arrays so it runs the same in the browser and in tests.

import { sauvola } from './binarize.js';

/**
 * Length of the longest dark path through every pixel, going left to right and
 * moving at most one pixel up or down per step. Curved and sloping table lines get
 * long paths; text does not. (With transpose: top to bottom instead.)
 */
function pathLengths(dark, w, h, transpose) {
  const n = transpose ? h : w, m = transpose ? w : h; // n steps along, m across
  const at = transpose ? (i, j) => i * w + j : (i, j) => j * w + i;
  const out = new Uint16Array(w * h);
  for (const dir of [1, -1]) {
    let prev = new Uint16Array(m + 2), cur = new Uint16Array(m + 2);
    for (let s = 0; s < n; s++) {
      const i = dir === 1 ? s : n - 1 - s;
      for (let j = 0; j < m; j++) {
        const p = at(i, j);
        const len = dark[p] ? 1 + Math.max(prev[j], prev[j + 1], prev[j + 2]) : 0;
        cur[j + 1] = len;
        if (len) out[p] += dir === 1 ? len : len - 1;
      }
      [prev, cur] = [cur, prev];
    }
  }
  return out;
}

/** Groups pixels on long paths into lines: {pos: Float32Array (NaN = unknown), from, to}. */
function traceLines(lengths, w, h, minLen, transpose) {
  const n = transpose ? h : w;
  const seen = new Uint8Array(w * h);
  const lines = [];
  const stack = [];
  for (let start = 0; start < lengths.length; start++) {
    if (seen[start] || lengths[start] < minLen) continue;
    const sum = new Float64Array(n), count = new Uint32Array(n);
    seen[start] = 1;
    stack.push(start);
    let from = n, to = -1, size = 0;
    while (stack.length) {
      const p = stack.pop();
      const x = p % w, y = (p - x) / w;
      const i = transpose ? y : x, j = transpose ? x : y;
      sum[i] += j; count[i]++; size++;
      if (i < from) from = i;
      if (i > to) to = i;
      for (let dy = -1; dy <= 1; dy++) {
        for (let dx = -1; dx <= 1; dx++) {
          const X = x + dx, Y = y + dy;
          if (X < 0 || Y < 0 || X >= w || Y >= h) continue;
          const q = Y * w + X;
          if (!seen[q] && lengths[q] >= minLen) { seen[q] = 1; stack.push(q); }
        }
      }
    }
    // Table lines are thin; dark blobs (carpet, shadows) are not.
    if (to - from + 1 < minLen || size / (to - from + 1) > Math.max(8, n * 0.008)) continue;
    const pos = new Float32Array(n).fill(NaN);
    for (let i = from; i <= to; i++) if (count[i]) pos[i] = sum[i] / count[i];
    lines.push({ pos, from, to });
  }
  return lines;
}

const median = (a) => [...a].sort((x, y) => x - y)[a.length >> 1];

/** Smooths a traced line and extends it straight past its ends. Returns f(i) → position. */
function lineFunction({ pos, from, to }) {
  const r = Math.max(3, Math.round((to - from) / 60));
  const at = (i) => {
    const near = [];
    for (let k = Math.max(from, i - r); k <= Math.min(to, i + r); k++) if (!Number.isNaN(pos[k])) near.push(pos[k]);
    return near.length ? median(near) : null;
  };
  const knots = [];
  const steps = 40;
  for (let s = 0; s <= steps; s++) {
    const i = Math.round(from + ((to - from) * s) / steps);
    const v = at(i);
    if (v != null) knots.push([i, v]);
  }
  return (i) => {
    let b = knots.findIndex((k) => k[0] >= i);
    let a;
    if (b === 0) { a = 0; b = Math.min(4, knots.length - 1); }
    else if (b < 0) { b = knots.length - 1; a = Math.max(0, b - 4); }
    else a = b - 1;
    const [ia, va] = knots[a], [ib, vb] = knots[b];
    return ib === ia ? va : va + ((vb - va) * (i - ia)) / (ib - ia);
  };
}

/** Longest stretch of evenly spaced lines; a single missed line is filled in. */
function evenRun(lines, mid) {
  const sorted = lines.map((f) => ({ f, p: f(mid) })).sort((a, b) => a.p - b.p);
  if (sorted.length < 10) return [];
  const gap = median(sorted.slice(1).map((l, i) => l.p - sorted[i].p));
  let best = [], run = [sorted[0].f];
  for (let i = 1; i < sorted.length; i++) {
    const k = (sorted[i].p - sorted[i - 1].p) / gap;
    const a = sorted[i - 1].f, b = sorted[i].f;
    if (k > 0.6 && k < 1.5) run.push(b);
    else if (k > 1.7 && k < 2.3) run.push((x) => (a(x) + b(x)) / 2, b);
    else { if (run.length > best.length) best = run; run = [b]; }
  }
  return run.length > best.length ? run : best;
}

/**
 * Returns {points, rows, cols} or null. points[r][c] = [x, y] is where ruling line r
 * crosses column line c in the photo.
 */
export function detectWarpedGrid(gray, w, h) {
  const bin = sauvola(gray, w, h, Math.max(15, Math.round(Math.max(w, h) / 50)) | 1, 0.2);
  // Thicken by one pixel so small breaks in a printed line do not cut the path.
  const dark = new Uint8Array(w * h);
  for (let y = 1; y < h - 1; y++) {
    for (let x = 1; x < w - 1; x++) {
      const p = y * w + x;
      if (!bin[p] || !bin[p - 1] || !bin[p + 1] || !bin[p - w] || !bin[p + w]) dark[p] = 1;
    }
  }

  const hTraced = traceLines(pathLengths(dark, w, h, false), w, h, Math.round(w * 0.35), false);
  if (hTraced.length < 10) return null;
  const mid = median(hTraced.map((l) => (l.from + l.to) / 2));
  const rows = evenRun(hTraced.map(lineFunction), mid);
  if (rows.length < 10) return null;
  const top = rows[0](mid), bottom = rows[rows.length - 1](mid);
  const left = median(hTraced.map((l) => l.from)), right = median(hTraced.map((l) => l.to));

  const midY = (top + bottom) / 2, slack = (right - left) * 0.04;
  const cols = traceLines(pathLengths(dark, w, h, true), w, h, Math.round((bottom - top) * 0.6), true)
    .filter((l) => l.from < midY && l.to > midY)
    .map(lineFunction)
    .filter((f) => f(midY) > left - slack && f(midY) < right + slack)
    .sort((a, b) => a(midY) - b(midY));
  if (cols.length < 7) return null;

  const points = rows.map((row) => cols.map((col) => {
    let y = row(mid), x = col(y);
    for (let k = 0; k < 4; k++) { y = row(x); x = col(y); }
    return [x, y];
  }));
  return { points, rows: rows.length, cols: cols.length };
}

/**
 * Draws the photo flattened: every table cell becomes an upright rectangle.
 * A strip above the table (the heading) is included, continuing the table's slope.
 * Returns {gray, width, height, rows, cols} with rows/cols as in detectGrid.
 */
export function flatten(gray, w, h, points, rowH = 64) {
  const R = points.length, C = points[0].length;
  const dist = (a, b) => Math.hypot(a[0] - b[0], a[1] - b[1]);
  const cellH = median(points.slice(1).map((row, r) => dist(row[C >> 1], points[r][C >> 1])));
  const zoom = rowH / cellH;
  const margin = Math.round(rowH / 2);
  const cols = [margin];
  for (let c = 1; c < C; c++) cols.push(cols[c - 1] + Math.round(median(points.map((row) => dist(row[c], row[c - 1]))) * zoom));

  // Height of the heading strip: up to the top of the photo, at most 8 rows.
  const first = points[0], low = points[Math.min(4, R - 1)], span = Math.min(4, R - 1);
  const headRows = Math.max(1, Math.min(8, Math.floor(Math.max(first[0][1], first[C - 1][1]) / cellH)));
  const head = first.map((p, c) => [0, 1].map((k) => p[k] - ((low[c][k] - p[k]) / span) * headRows));
  const mesh = [head, ...points];
  const ys = [0, ...points.map((_, r) => headRows * rowH + r * rowH)];

  const width = cols[C - 1] + margin, height = ys[R] + margin;
  const out = new Uint8Array(width * height).fill(255);
  for (let y = 0; y < height; y++) {
    let r = 0;
    while (r < R - 1 && y >= ys[r + 1]) r++;
    const v = (y - ys[r]) / (ys[r + 1] - ys[r]);
    for (let x = 0, c = 0; x < width; x++) {
      while (c < C - 2 && x >= cols[c + 1]) c++;
      const u = (x - cols[c]) / (cols[c + 1] - cols[c]);
      const a = mesh[r][c], b = mesh[r][c + 1], d = mesh[r + 1][c], e = mesh[r + 1][c + 1];
      const sx = (1 - v) * ((1 - u) * a[0] + u * b[0]) + v * ((1 - u) * d[0] + u * e[0]);
      const sy = (1 - v) * ((1 - u) * a[1] + u * b[1]) + v * ((1 - u) * d[1] + u * e[1]);
      if (sx < 0 || sy < 0 || sx >= w - 1 || sy >= h - 1) continue;
      const x0 = Math.floor(sx), y0 = Math.floor(sy), fx = sx - x0, fy = sy - y0, p = y0 * w + x0;
      out[y * width + x] = (1 - fy) * ((1 - fx) * gray[p] + fx * gray[p + 1]) + fy * ((1 - fx) * gray[p + w] + fx * gray[p + w + 1]);
    }
  }
  return { gray: out, width, height, rows: ys.slice(1), cols };
}
