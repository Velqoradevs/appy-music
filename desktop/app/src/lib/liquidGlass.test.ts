// @vitest-environment happy-dom
import { describe, expect, it } from 'vitest';
import { attachLiquid, edge } from './liquidGlass';

describe('edge', () => {
  it('points out of the nearest side, and knows how deep a point is', () => {
    expect(edge(1, 50, 400, 100, 20)).toEqual({ inside: 1, nx: -1, ny: 0 });
    expect(edge(200, 97, 400, 100, 20)).toEqual({ inside: 3, nx: 0, ny: 1 });
    expect(edge(200, 50, 400, 100, 20).inside).toBe(50);
  });
  it('goes round a corner, and is outside beyond it', () => {
    const corner = edge(0, 0, 400, 100, 20);
    expect(corner.inside).toBeLessThan(0);
    expect(corner.nx).toBeCloseTo(-Math.SQRT1_2);
    expect(corner.ny).toBeCloseTo(-Math.SQRT1_2);
  });
  it('is the same from either side', () => {
    const left = edge(5, 30, 60, 60, 30);
    const right = edge(55, 30, 60, 60, 30);
    expect(left.inside).toBeCloseTo(right.inside);
    expect(left.nx).toBeCloseTo(-right.nx);
  });
});

it('leaves nothing behind when it is taken off', () => {
  const pane = document.createElement('div');
  document.body.append(pane);
  const off = attachLiquid(pane);
  off();
  expect(pane.style.backdropFilter).toBe('');
  expect(pane.dataset.liquid).toBeUndefined();
  expect(document.querySelectorAll('filter[id^="liquid-"]').length).toBe(0);
});
