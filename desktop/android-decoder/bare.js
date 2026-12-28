// What a browser has and JavaScriptCore on its own does not: only as much as decoder.js asks for.
globalThis.window ??= globalThis;
globalThis.self ??= globalThis;
const quiet = () => {};
globalThis.console ??= { log: quiet, info: quiet, warn: quiet, error: quiet, debug: quiet };
for (const name of ['Request', 'Headers', 'FormData', 'File', 'ReadableStream', 'CustomEvent', 'Event', 'EventTarget']) globalThis[name] ??= class {};
globalThis.Response ??= class {
  constructor(body) { this.body = body; this.ok = true; this.status = 200; }
  async text() { return this.body; }
};
const copy = (value, seen = new Map()) => {
  if (typeof value !== 'object' || value === null) return value;
  if (seen.has(value)) return seen.get(value);
  const made = Array.isArray(value) ? [] : value instanceof Map ? new Map() : value instanceof Set ? new Set() : value instanceof RegExp ? new RegExp(value) : {};
  seen.set(value, made);
  if (value instanceof Map) value.forEach((v, k) => made.set(copy(k, seen), copy(v, seen)));
  else if (value instanceof Set) value.forEach((v) => made.add(copy(v, seen)));
  else for (const key of Object.keys(value)) made[key] = copy(value[key], seen);
  return made;
};
globalThis.structuredClone ??= (value) => copy(value);
const plain = (text) => decodeURIComponent(text.replace(/\+/g, ' '));
globalThis.URLSearchParams ??= class {
  constructor(text = '') {
    this.list = String(text).replace(/^\?/, '').split('&').filter(Boolean).map((pair) => {
      const at = pair.indexOf('=');
      return at < 0 ? [plain(pair), ''] : [plain(pair.slice(0, at)), plain(pair.slice(at + 1))];
    });
  }
  get(name) { return this.list.find(([key]) => key === name)?.[1] ?? null; }
  has(name) { return this.list.some(([key]) => key === name); }
  delete(name) { this.list = this.list.filter(([key]) => key !== name); }
  set(name, value) {
    const old = this.list.find(([key]) => key === name);
    if (old) old[1] = String(value);
    else this.list.push([name, String(value)]);
  }
  toString() { return this.list.map((pair) => pair.map(encodeURIComponent).join('=')).join('&'); }
};
globalThis.URL ??= class {
  constructor(text, base = '') {
    const whole = /^[a-z]+:\/\//i.test(text) ? text : base.replace(/\/$/, '') + text;
    const [, before, query = ''] = /^([^?#]*)(?:\?([^#]*))?/.exec(whole);
    if (!/^[a-z]+:\/\/[^/]+/i.test(before)) throw new TypeError(`Not an address: ${text}`);
    this.before = before;
    this.searchParams = new URLSearchParams(query);
  }
  toString() { const query = this.searchParams.toString(); return query ? `${this.before}?${query}` : this.before; }
  get href() { return this.toString(); }
};

// The app calls `ask`, and once that has returned and every promise in it is settled, `answer`.
let told = null;
let text = '';
globalThis.Phone = { source: () => text, done: (_, value) => (told = ['ok', value]), failed: (_, why) => (told = ['no', why]) };
globalThis.ask = (what, words) => {
  told = null;
  if (what === 'load') text = words[1];
  globalThis[what](1, ...(what === 'address' ? ['', words[0]] : words.slice(0, 1)));
};
globalThis.answer = () => { text = ''; return told ?? ['no', 'No answer']; };
