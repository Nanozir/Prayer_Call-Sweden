import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { correctTable, detectMonthYear, validateSchedule, dayBands } from '../src/ocr/correct.js';
import { fmt } from '../src/time.js';

const fx = JSON.parse(readFileSync(new URL('./fixtures/karlstad-oktober-2026.json', import.meta.url)));

test('repairs real OCR output of the Karlstad October 2026 table', () => {
  const raw = fx.ocrSample.map((l) => l.split(' '));
  const { days, flags } = correctTable(raw, fx.year, fx.month);
  assert.deepEqual(days.map((r) => r.map(fmt)), fx.truth);
  // The four broken cells are reported as corrected, nothing else is touched.
  const changed = flags.flat().filter((f) => f !== 'ok').length;
  assert.equal(changed, 4);
  assert.deepEqual(validateSchedule({ year: 2026, month: 10, days }), []);
});

test('unreadable cell gets an estimate and is marked uncertain', () => {
  const raw = fx.ocrSample.map((l) => l.split(' '));
  raw[10][2] = '';
  const { days, flags } = correctTable(raw, fx.year, fx.month);
  assert.equal(flags[10][2], 'uncertain');
  assert.ok(Math.abs(days[10][2] - (12 * 60 + 53)) <= 1);
});

test('detects month and year from noisy header', () => {
  assert.deepEqual(detectMonthYear('KARLSTAD MOSKE BONETIDER FOR\noktober 2026'), { year: 2026, month: 10 });
  assert.deepEqual(detectMonthYear('B0NETIDER FÖR novmber 2025'), { year: 2025, month: 11 });
  assert.deepEqual(detectMonthYear('nothing here'), { year: null, month: null });
});

test('flags a 2-minute misread that a loose check would accept', () => {
  const raw = fx.ocrSample.map((l) => l.split(' '));
  raw[16][0] = '0531'; // true 05:33 – plausible-looking but wrong
  raw[3][2] = '1259'; // true 12:55
  const { days, flags } = correctTable(raw, fx.year, fx.month);
  assert.notEqual(flags[16][0], 'ok');
  assert.notEqual(flags[3][2], 'ok');
  assert.equal(fmt(days[3][2]), '12:55');
});

test('uses an alternative reading when the primary one does not fit', () => {
  const raw = fx.ocrSample.map((l) => l.split(' '));
  raw[10][3] = ['1586', '15:26']; // primary misread, second clean-up read it right
  const { days, flags } = correctTable(raw, fx.year, fx.month);
  assert.equal(fmt(days[10][3]), '15:26');
  assert.equal(flags[10][3], 'corrected');
});

test('dayBands keeps unreadable days so later days keep their date', () => {
  const bands = (n, unreadable) => Array.from({ length: n }, (_, i) => !unreadable.includes(i));
  assert.deepEqual(dayBands(bands(32, [0]), 31), [1, 32]);
  assert.deepEqual(dayBands(bands(32, [0, 3, 4]), 31), [1, 32]);
  assert.deepEqual(dayBands(bands(32, [0, 1, 31]), 31), [1, 32]); // first and last day
  assert.deepEqual(dayBands(bands(31, [0]), 31), [0, 31]); // no heading band
  assert.deepEqual(dayBands(bands(34, [0, 1, 9, 33]), 31), [2, 33]); // extra heading and footer
  assert.deepEqual(dayBands([false, false], 31), [0, 0]);
});
