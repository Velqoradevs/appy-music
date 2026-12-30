import { expect, it } from 'vitest';
import { landingRow, stepAside } from './rowDrag';

it('lands on the row it is mostly over, and never outside the list', () => {
  expect(landingRow(3, 20, 55, 1, 8)).toBe(3);
  expect(landingRow(3, 30, 55, 1, 8)).toBe(4);
  expect(landingRow(3, -400, 55, 1, 8)).toBe(1);
  expect(landingRow(3, 4000, 55, 1, 8)).toBe(8);
});

it('only moves the rows between the two places', () => {
  expect([1, 2, 3, 4, 5].map((at) => stepAside(at, 2, 4, 55))).toEqual([0, 0, -55, -55, 0].map((n) => n));
  expect([1, 2, 3, 4, 5].map((at) => stepAside(at, 4, 2, 55))).toEqual([0, 55, 55, 0, 0]);
});
