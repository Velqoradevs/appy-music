import { describe, expect, it } from 'vitest';
import { line } from '@/lyrics/model';
import { edgeSpot, quarterTints, SoundTrail, sungPieces, sungShare, tintAt } from './ambientRing';

describe('edgeSpot', () => {
  it('goes evenly round the cover, the same on both sides', () => {
    const spots = Array.from({ length: 96 }, (_, i) => edgeSpot((i + 0.5) / 96, 300, 18, 14));
    spots.forEach((a, i) => {
      expect(Math.hypot(a.outX, a.outY)).toBeCloseTo(1, 6);
      const b = spots[(i + 1) % 96]!;
      const gap = Math.hypot(a.x - b.x, a.y - b.y);
      expect(gap).toBeGreaterThan(11);
      expect(gap).toBeLessThan(13.5);
      const m = spots[95 - i]!;
      expect(a.x + m.x).toBeCloseTo(300, 4);
      expect(a.y).toBeCloseTo(m.y, 4);
    });
  });
});

describe('SoundTrail', () => {
  const wave = (v: number) => new Float32Array(64).fill(v);
  it('remembers what was loud when, and pulses on a kick', () => {
    const trail = new SoundTrail(2);
    let peak = 0;
    for (let i = 0; i <= 88; i++) {
      const now = 10 + i / 30;
      const kick = i % 15 < 3;
      trail.push(now, wave(kick ? 0.4 : 0.04), kick ? 0.8 : 0.1);
      if (kick) peak = Math.max(peak, trail.pulse);
    }
    expect(peak).toBeGreaterThan(0.5);
    expect(trail.pulse).toBeLessThan(0.2);
    expect(trail.level(12.51)).toBeGreaterThan(0.8);
    expect(trail.level(12.8)).toBeLessThan(0.2);
    expect(trail.level(1)).toBe(0);
  });
  it('stays still in silence', () => {
    const trail = new SoundTrail(2);
    for (let i = 0; i < 30; i++) trail.push(i / 30, wave(0), 0);
    expect(trail.pulse).toBe(0);
    expect(trail.level(0.9)).toBe(0);
  });
});

describe('sungPieces', () => {
  const word = (text: string, startMs: number) => ({ text, startMs, endMs: startMs + 200, syllables: [] });
  it('keeps the spacing of the line', () => {
    const pieces = sungPieces(line(0, 'Oh, my love', { words: [word('Oh,', 0), word('my', 300), word('love', 600)] }))!;
    expect(pieces.map((p) => p.lead + p.text).join('')).toBe('Oh, my love');
    expect(sungPieces(line(0, '君の名', { words: [word('君', 0), word('の', 300), word('名', 600)] }))!.map((p) => p.lead + p.text).join('')).toBe('君の名');
    expect(sungPieces(line(0, 'plain'))).toBeNull();
    expect([0, 700, 900].map((ms) => sungShare(pieces[2]!, ms))).toEqual([0, 0.5, 1]);
  });
});

describe('quarterTints', () => {
  const cover = (colour: (x: number, y: number) => number[]) =>
    new Uint8ClampedArray(Array.from({ length: 256 }, (_, i) => [...colour(i % 16, i >> 4), 255]).flat());
  it('takes each quarter of the cover for its own', () => {
    const [red, green, blue, grey] = quarterTints(
      cover((x, y) => (y < 8 ? (x < 8 ? [120, 20, 20] : [10, 90, 10]) : x < 8 ? [20, 30, 140] : [80, 80, 80])),
      16,
    );
    expect(red![0]).toBe(247);
    expect(red![1]).toBeLessThan(60);
    expect(green![1]).toBe(247);
    expect(blue![2]).toBe(247);
    expect(new Set(grey).size).toBe(1);
  });
  it('looks past a white border, and is plain for a black cover', () => {
    const tints = quarterTints(cover((x, y) => (x < 2 || y < 2 || x > 13 || y > 13 ? [255, 255, 255] : [200, 30, 90])), 16);
    for (const t of tints) expect(t[0] - t[1]).toBeGreaterThan(150);
    expect(quarterTints(cover(() => [0, 0, 0]), 16)[0]).toEqual([235, 235, 240]);
  });
  it('blends between them', () => {
    const four: [number, number, number][] = [[0, 0, 0], [200, 0, 0], [0, 200, 0], [200, 200, 0]];
    expect(tintAt(four, 0.5, 0.5)).toEqual([100, 100, 0]);
    expect(tintAt(four, 2, -1)).toEqual([200, 0, 0]);
  });
});
