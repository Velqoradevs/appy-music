import { foldLatin, normalize } from '@/data/match/trackMatcher';
import type { MusicItem, SearchResults } from './types';

const plain = (text: string) =>
  foldLatin(normalize(text.replace(/\$(?=\p{L})|(?<=\p{L})\$/gu, 's'))).replace(/[^\p{L}\p{M}\p{N}]+/gu, '');

/** Whether [a] becomes [b] by no more than [most] letters changed, added, dropped or swapped with the next. */
export function near(a: string, b: string, most: number): boolean {
  if (Math.abs(a.length - b.length) > most) return false;
  const rows = [Array.from({ length: b.length + 1 }, (_, j) => j)];
  for (let i = 1; i <= a.length; i++) {
    const row = [i];
    for (let j = 1; j <= b.length; j++) {
      row[j] = Math.min(rows[i - 1]![j]! + 1, row[j - 1]! + 1, rows[i - 1]![j - 1]! + (a[i - 1] === b[j - 1] ? 0 : 1));
      if (i > 1 && j > 1 && a[i - 1] === b[j - 2] && a[i - 2] === b[j - 1]) row[j] = Math.min(row[j]!, rows[i - 2]![j - 2]! + 1);
    }
    rows.push(row);
  }
  return rows[a.length]![b.length]! <= most;
}

/** Whether [typed] is [name] give or take a slip: "krshna" for KR$NA. */
export function alike(typed: string, name: string): boolean {
  const a = plain(typed);
  const b = plain(name);
  const short = Math.min(a.length, b.length);
  return short >= 3 && near(a, b, short >= 7 ? 2 : short >= 5 ? 1 : 0);
}

/** The artist a search is about: one called what was typed, of those YouTube finds or suggests, or else its own first answer. */
export function bestArtist(typed: string, results: SearchResults | undefined, suggested: MusicItem[] = []): MusicItem | null {
  const first = results?.top[0];
  const called = [...(first ? [first] : []), ...suggested, ...(results?.artists ?? [])].find((item) => item.kind === 'artist' && alike(typed, item.title));
  return called ?? (first?.kind === 'artist' ? first : null);
}
