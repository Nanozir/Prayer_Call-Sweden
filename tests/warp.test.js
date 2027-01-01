import { test } from 'node:test';
import assert from 'node:assert/strict';
import { detectGrid } from '../src/ocr/grid.js';
import { detectWarpedGrid, flatten } from '../src/ocr/warp.js';

// A 33-line, 8-column-line table drawn on paper that is tilted and curled.
const W = 700, H = 900, ROWS = 33, COLS = 8;
const at = (r, c) => {
  const x = 80 + c * 75, y = 110 + r * 21;
  return [x - y * 0.06, y + 12 * Math.sin(x / 180) - x * 0.05];
};

function drawTable(skipRow = -1) {
  const gray = new Uint8Array(W * H);
  for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) gray[y * W + x] = 220 - x * 0.12; // uneven light
  const dot = ([x, y]) => {
    for (const dy of [0, 1]) for (const dx of [0, 1]) gray[(Math.round(y) + dy) * W + Math.round(x) + dx] = 40;
  };
  for (let r = 0; r < ROWS; r++) if (r !== skipRow) for (let c = 0; c <= COLS - 1; c += 0.01) dot(at(r, c));
  for (let c = 0; c < COLS; c++) for (let r = 0; r <= ROWS - 1; r += 0.03) dot(at(r, c));
  return gray;
}

function assertCorners(grid) {
  assert.ok(grid, 'table found');
  assert.deepEqual([grid.rows, grid.cols], [ROWS, COLS]);
  for (const r of [0, 10, 16, 32]) {
    for (const c of [0, 3, 7]) {
      const [x, y] = at(r, c), [gx, gy] = grid.points[r][c];
      assert.ok(Math.hypot(gx - x, gy - y) < 3, `corner ${r},${c}: ${gx},${gy} vs ${x},${y}`);
    }
  }
}

test('finds a tilted, curled table that the straight-line search misses', () => {
  const gray = drawTable();
  assert.equal(detectGrid(gray, W, H), null);
  assertCorners(detectWarpedGrid(gray, W, H));
});

test('fills in a single missed line', () => {
  assertCorners(detectWarpedGrid(drawTable(16), W, H));
});

test('flattening makes the lines straight', () => {
  const gray = drawTable();
  const flat = flatten(gray, W, H, detectWarpedGrid(gray, W, H).points);
  const grid = detectGrid(flat.gray, flat.width, flat.height);
  assert.equal(grid.rows.length, ROWS);
  assert.ok(grid.rows.every((y, i) => Math.abs(y - flat.rows[i]) <= 3));
});

test('returns null when there is no table', () => {
  assert.equal(detectWarpedGrid(new Uint8Array(W * H).fill(200), W, H), null);
});
