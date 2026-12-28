import type { LyricLine } from '@/lyrics/model';

/** What Ambient Mode draws around the cover, kept apart from the page so it can be tested. */

export interface EdgeSpot {
  x: number;
  y: number;
  outX: number;
  outY: number;
}

/** The point [part] of the way around a rounded square, clockwise from the middle of its top edge, [gap] outside it, and the way out from there. */
export function edgeSpot(part: number, side: number, corner: number, gap: number): EdgeSpot {
  const r = corner + gap;
  const flat = side - 2 * corner;
  const arc = (Math.PI / 2) * r;
  const quarter = flat + arc;
  // Counted from the start of the top edge, so each side is one straight and the corner after it.
  const s = (part * 4 * quarter + flat / 2) % (4 * quarter);
  const turn = Math.floor(s / quarter);
  const along = s - turn * quarter;
  let x: number;
  let y: number;
  let outX = 0;
  let outY = -1;
  if (along <= flat) {
    x = corner + along;
    y = -gap;
  } else {
    const a = (along - flat) / r;
    outX = Math.sin(a);
    outY = -Math.cos(a);
    x = side - corner + outX * r;
    y = corner + outY * r;
  }
  for (let i = 0; i < turn; i++) {
    [x, y] = [side - y, x];
    [outX, outY] = [-outY, outX];
  }
  return { x, y, outX, outY };
}

/** Remembers the last moments of the sound: how loud it was, and how far the bass stood out. */
export class SoundTrail {
  private at: number[] = [];
  private levels: number[] = [];
  private top = 0.02;
  private lowTop = 0.05;
  private lowMean = 0;
  private last = 0;
  /** 0 to 1, up on a kick and falling after it. */
  pulse = 0;

  constructor(private readonly keepSec: number) {}

  /** [wave] is samples of -1 to 1, [low] the bass in them from 0 to 1, [now] in seconds. */
  push(now: number, wave: Float32Array, low: number): void {
    const step = Math.min(0.1, Math.max(0, now - this.last));
    this.last = now;
    let sum = 0;
    for (const v of wave) sum += v * v;
    const rms = Math.sqrt(sum / wave.length);
    // Against the loudest of late, so a quiet song or a low volume moves as much as a loud one.
    this.top = Math.max(rms, this.top * Math.exp(-step / 12), 0.0005);
    this.lowTop = Math.max(low, this.lowTop * Math.exp(-step / 8), 0.02);
    const share = low / this.lowTop;
    const hit = Math.min(1, Math.max(0, (share - this.lowMean) * 2.4));
    this.lowMean += (share - this.lowMean) * (1 - Math.exp(-step / 0.28));
    this.pulse += (hit - this.pulse) * (1 - Math.exp(-step * (hit > this.pulse ? 28 : 7)));
    this.at.push(now);
    this.levels.push(rms < 0.0005 ? 0 : rms / this.top);
    while (this.at.length > 2 && this.at[0]! < now - this.keepSec) {
      this.at.shift();
      this.levels.shift();
    }
  }

  /** How loud it was at [when], 0 to 1. */
  level(when: number): number {
    const { at, levels } = this;
    if (!at.length || when < at[0]!) return 0;
    let hi = at.length - 1;
    if (when >= at[hi]!) return levels[hi]!;
    let lo = 0;
    while (hi - lo > 1) {
      const mid = (lo + hi) >> 1;
      if (at[mid]! <= when) lo = mid;
      else hi = mid;
    }
    return levels[lo]! + ((levels[hi]! - levels[lo]!) * (when - at[lo]!)) / (at[hi]! - at[lo]! || 1);
  }
}

export interface SungPiece {
  /** What stands between the word before and this one. */
  lead: string;
  text: string;
  startMs: number;
  endMs: number;
}

/** A line's timed words with the spacing its own text has. Null when it isn't timed by the word. */
export function sungPieces(line: LyricLine): SungPiece[] | null {
  if (!line.words.length) return null;
  let from = 0;
  return line.words.map((word, i) => {
    const found = line.text.indexOf(word.text, from);
    const lead = found < 0 ? (i ? ' ' : '') : line.text.slice(from, found);
    if (found >= 0) from = found + word.text.length;
    return { lead, text: word.text, startMs: word.startMs, endMs: word.endMs };
  });
}

/** How much of a word has been sung at [ms], 0 to 1. */
export const sungShare = (piece: SungPiece, ms: number): number =>
  Math.min(1, Math.max(0, (ms - piece.startMs) / Math.max(80, piece.endMs - piece.startMs)));
