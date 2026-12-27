import { describe, expect, it } from 'vitest';
import { parseLyricsfile } from './lyricsfile';

export const SAMPLE = `version: '1.0'
metadata:
  title: Example
  duration_ms: 20000
lines:
- text: Hello
  start_ms: 1000
  end_ms: 1900
  words:
  - text: Hello
    start_ms: 1050
- text: I've been here, waiting
  start_ms: 2000
  end_ms: 4000
  words:
  - text: 'I''ve '
    start_ms: 2010
  - text: 'been '
    start_ms: 2400
  - text: 'here, '
    start_ms: 2800
    end_ms: 3100
  - text: wait
    start_ms: 3200
  - text: ing
    start_ms: 3500
- text: >-
    A line so long that it was
    folded over two rows
  start_ms: 5000
- text: "Quoted: \\"yes\\" \\u0939"
  start_ms: 7000
plain: |
  nothing from here on
  - text: not a line
`;

describe('parseLyricsfile', () => {
  const lines = parseLyricsfile(SAMPLE);
  it('reads every line, and nothing after them', () => {
    expect(lines.map((l) => [l.timeMs, l.text])).toEqual([
      [1000, 'Hello'],
      [2000, "I've been here, waiting"],
      [5000, 'A line so long that it was folded over two rows'],
      [7000, 'Quoted: "yes" ह'],
    ]);
  });
  it('times words up to the next one, and joins the parts of one word', () => {
    expect(lines[0]!.words.map((w) => [w.text, w.startMs, w.endMs])).toEqual([['Hello', 1050, 1900]]);
    expect(lines[1]!.words.map((w) => [w.text, w.startMs, w.endMs])).toEqual([
      ["I've", 2010, 2400],
      ['been', 2400, 2800],
      ['here,', 2800, 3100],
      ['waiting', 3200, 4000],
    ]);
    expect(lines[2]!.words).toEqual([]);
  });
  it('makes nothing of anything else', () => {
    expect(parseLyricsfile('')).toEqual([]);
    expect(parseLyricsfile('[00:01.00] an lrc file')).toEqual([]);
  });
});
