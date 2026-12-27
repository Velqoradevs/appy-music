import { line, wordsFromRuns, type LyricLine } from './model';

interface Row {
  depth: number;
  item: boolean;
  key: string;
  value: string;
}

const ENTRY = /^( *)(- +)?([a-z_]+):(?: (.*))?$/;

function closed(value: string, quote: string): boolean {
  for (let i = 1; i < value.length; i++) {
    if (quote === '"' && value[i] === '\\') i++;
    else if (value[i] === quote) {
      if (quote === "'" && value[i + 1] === "'") i++;
      else return true;
    }
  }
  return false;
}

function unquote(value: string, quote: string): string {
  let out = '';
  for (let i = 1; i < value.length; i++) {
    const c = value[i]!;
    if (c === quote) {
      if (quote === "'" && value[i + 1] === "'") {
        out += "'";
        i++;
        continue;
      }
      break;
    }
    if (quote === '"' && c === '\\') {
      const e = value[++i];
      if (e === 'n' || e === 't') out += ' ';
      else if (e === 'x' || e === 'u') {
        const n = e === 'x' ? 2 : 4;
        out += String.fromCharCode(parseInt(value.slice(i + 1, i + 1 + n), 16) || 32);
        i += n;
      } else out += e ?? '';
      continue;
    }
    out += c;
  }
  return out;
}

function rowsOf(document: string): Row[] {
  const source = document.split(/\r?\n/);
  const rows: Row[] = [];
  let i = 0;
  while (i < source.length) {
    const m = ENTRY.exec(source[i++]!);
    if (!m) continue;
    const depth = m[1]!.length;
    const inner = depth + (m[2]?.length ?? 0);
    let value = (m[4] ?? '').trimStart();
    const deeper = () => {
      const next = source[i];
      return next !== undefined && (!next.trim() || next.length - next.trimStart().length > inner) ? next : null;
    };
    const quote = value[0] === "'" || value[0] === '"' ? value[0] : null;
    if (quote) {
      while (!closed(value, quote) && i < source.length) value = `${value.trimEnd()} ${source[i++]!.trim()}`;
      value = unquote(value, quote);
    } else if (/^[>|]/.test(value)) {
      const parts: string[] = [];
      for (let next = deeper(); next !== null; next = deeper()) {
        parts.push(next.trim());
        i++;
      }
      value = parts.join(' ').trim();
    } else {
      value = value.trimEnd();
      // A bare text may run on in the next row, set deeper than its key.
      for (let next = deeper(); value && next?.trim() && !ENTRY.test(next); next = deeper()) {
        value += ` ${next.trim()}`;
        i++;
      }
    }
    rows.push({ depth, item: Boolean(m[2]), key: m[3]!, value });
  }
  return rows;
}

/**
 * LRCLIB's own format, which carries the time of every word where someone has
 * set it. It is YAML, of which this reads the part LRCLIB writes: a list of
 * lines, each with its words, and texts bare, quoted or folded.
 */
export function parseLyricsfile(document: string): LyricLine[] {
  const rows = rowsOf(document);
  const from = rows.findIndex((r) => r.key === 'lines' && r.depth === 0 && !r.item);
  if (from < 0) return [];
  const lines: LyricLine[] = [];
  type Word = { raw: string; at: number; until: number };
  const blank = () => ({ text: '', start: -1, end: -1, words: [] as Word[], inWords: false });
  let now = blank();
  let depth = -1;
  const flush = () => {
    if (now.start >= 0 && now.text.trim()) {
      const timed = now.words.filter((w) => w.at >= 0);
      // A word lasts until the next one, unless it says otherwise; the last until its line ends.
      const runs = timed.map((w, i) => ({ startMs: w.at, endMs: w.until > w.at ? w.until : (timed[i + 1]?.at ?? Math.max(now.end, w.at + 200)), raw: w.raw }));
      lines.push(line(now.start, now.text.trim(), { words: runs.length ? wordsFromRuns(runs, true) : [], sungUntilMs: now.end > now.start ? now.end : null }));
    }
    now = blank();
  };
  for (const row of rows.slice(from + 1)) {
    if (row.depth === 0 && !row.item) break;
    if (row.item && (depth < 0 || row.depth === depth)) {
      flush();
      depth = row.depth;
    } else if (row.item && now.inWords) now.words.push({ raw: '', at: -1, until: -1 });
    const word = now.inWords && row.depth > depth && (row.item || row.depth > depth + 2) ? now.words.at(-1) : undefined;
    const number = Number.parseInt(row.value, 10);
    if (row.key === 'words') now.inWords = true;
    else if (row.key === 'text') {
      if (word) word.raw = row.value;
      else now.text = row.value;
    } else if (row.key === 'start_ms' && Number.isFinite(number)) {
      if (word) word.at = number;
      else now.start = number;
    } else if (row.key === 'end_ms' && Number.isFinite(number)) {
      if (word) word.until = number;
      else now.end = number;
    }
  }
  flush();
  return lines.sort((a, b) => a.timeMs - b.timeMs);
}
