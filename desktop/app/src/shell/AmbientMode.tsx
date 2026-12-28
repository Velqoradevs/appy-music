import { useEffect, useRef, useState } from 'react';
import { artworkAtPixels, highestArtwork, sizedArtwork } from '@/lib/artwork';
import { useReducedMotion } from '@/data/spotify/canvas';
import type { LyricLine } from '@/lyrics/model';
import { adjustedLyricsPositionMs, useLyricsSettings } from '@/lyrics/settings';
import { useLyrics } from '@/lyrics/useLyrics';
import { useLook } from '@/state/look';
import { getPlayhead, listenIn, usePlayer } from '@/state/player';
import { useUi } from '@/state/ui';
import { edgeSpot, quarterTints, type Rgb, SoundTrail, sungPieces, sungShare, tintAt } from './ambientRing';

/** Starts Ambient Mode by itself when the full-screen player has been left alone, and shows it when asked for. */
export function AmbientHost() {
  const open = useLook((s) => s.ambient);
  const after = useLook((s) => s.ambientAfter);
  const playing = usePlayer((s) => s.status === 'playing');
  const song = usePlayer((s) => s.nowPlaying !== null);
  const player = useUi((s) => s.fullScreenPhase !== 'closed');
  const waiting = after > 0 && playing && player && !open;
  useEffect(() => {
    if (!waiting) return;
    let timer = 0;
    const again = () => {
      clearTimeout(timer);
      timer = window.setTimeout(() => useLook.getState().setAmbient(true), after * 60_000);
    };
    again();
    const events = ['pointermove', 'pointerdown', 'keydown', 'wheel'] as const;
    events.forEach((name) => window.addEventListener(name, again, { passive: true }));
    return () => {
      clearTimeout(timer);
      events.forEach((name) => window.removeEventListener(name, again));
    };
  }, [waiting, after]);
  return open && song ? <AmbientScreen /> : null;
}

const time = () => new Date().toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' }).replace(/\s?[ap]\.?m\.?$/i, '');

const BARS = 96;
/** Seconds of sound between the top of the ring and its foot. */
const TRAIL_SEC = 1.5;
/** How far the ring reaches past the cover, in pixels. */
const REACH = 52;
/** Thirty drawings a second are plenty for something this dim. */
const FRAME_MS = 1000 / 30 - 4;

const PLAIN: Rgb[] = [0, 1, 2, 3].map(() => [235, 235, 240]);

/** The colours of a cover's quarters. Fails where the picture's host doesn't let its pixels be read. */
async function coverTints(url: string): Promise<Rgb[]> {
  const img = new Image();
  img.crossOrigin = 'anonymous';
  img.referrerPolicy = 'no-referrer';
  img.src = artworkAtPixels(url, 60);
  await img.decode();
  const canvas = document.createElement('canvas');
  canvas.width = canvas.height = 16;
  const ctx = canvas.getContext('2d', { willReadFrequently: true })!;
  ctx.drawImage(img, 0, 0, 16, 16);
  return quarterTints(ctx.getImageData(0, 0, 16, 16).data, 16);
}

/**
 * The cover with the sound around it: what is heard now stands at the top of the ring and runs down both sides,
 * and the bass moves the cover and the glow behind it.
 */
function LiveCover({ url, playing }: { url: string; playing: boolean }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const cover = useRef<HTMLImageElement>(null);
  // The cover's four quarters, each lighting the part of the ring beside it: what is shown, and what it glides towards.
  const shown = useRef<Rgb[]>(PLAIN);
  const wanted = useRef<Rgb[]>(PLAIN);

  useEffect(() => {
    let gone = false;
    void coverTints(url).then(
      (tints) => !gone && (wanted.current = tints),
      () => !gone && (wanted.current = PLAIN),
    );
    return () => {
      gone = true;
    };
  }, [url]);

  useEffect(() => {
    const ctx = canvas.current?.getContext('2d');
    if (!ctx || !playing) return;
    let gone = false;
    let frame = 0;
    let ear: Awaited<ReturnType<typeof listenIn>> = null;
    void listenIn().then((got) => (gone ? got?.release() : (ear = got))).catch(() => {});
    const trail = new SoundTrail(TRAIL_SEC + 0.2);
    let wave = new Float32Array(0);
    let bins = new Uint8Array(0);
    let last = 0;
    const draw = (ms: number) => {
      frame = requestAnimationFrame(draw);
      if (!ear || ms - last < FRAME_MS) return;
      const glide = 1 - Math.exp(-Math.min(200, ms - last) / 420);
      last = ms;
      const { node } = ear;
      shown.current = shown.current.map((from, i) => from.map((v, c) => v + (wanted.current[i]![c]! - v) * glide) as Rgb);
      if (!wave.length) {
        wave = new Float32Array(node.fftSize);
        bins = new Uint8Array(node.frequencyBinCount);
      }
      node.getFloatTimeDomainData(wave);
      node.getByteFrequencyData(bins);
      const lows = Math.max(2, Math.round((150 * node.fftSize) / node.context.sampleRate));
      let low = 0;
      for (let i = 1; i <= lows; i++) low += bins[i]! / 255;
      const now = ms / 1000;
      trail.push(now, wave, (low / lows) ** 2);

      const el = ctx.canvas;
      const side = el.clientWidth - 2 * REACH;
      const scale = Math.min(2, window.devicePixelRatio || 1);
      const px = Math.round(el.clientWidth * scale);
      if (el.width !== px) el.width = el.height = px;
      ctx.setTransform(scale, 0, 0, scale, REACH * scale, REACH * scale);
      ctx.clearRect(-REACH, -REACH, side + 2 * REACH, side + 2 * REACH);
      ctx.lineCap = 'round';
      const thick = Math.max(3, side / 95);
      for (let i = 0; i < BARS; i++) {
        const spot = edgeSpot((i + 0.5) / BARS, side, 18, 14);
        const down = 1 - Math.abs(((i + 0.5) / BARS) * 2 - 1);
        const level = trail.level(now - down * TRAIL_SEC);
        const long = (0.06 + level * level * (1 - 0.35 * down) * (0.82 + 0.18 * trail.pulse)) * (REACH - 22);
        ctx.strokeStyle = `rgb(${tintAt(shown.current, spot.x / side, spot.y / side).join()})`;
        ctx.beginPath();
        ctx.moveTo(spot.x, spot.y);
        ctx.lineTo(spot.x + spot.outX * long, spot.y + spot.outY * long);
        // A wide faint stroke under the bar glows for a tenth of what a canvas shadow costs.
        ctx.globalAlpha = (0.1 + 0.22 * trail.pulse) * (0.3 + level);
        ctx.lineWidth = thick * 3;
        ctx.stroke();
        ctx.globalAlpha = 0.35 + 0.6 * level;
        ctx.lineWidth = thick;
        ctx.stroke();
      }
      ctx.globalAlpha = 1;
      if (cover.current) cover.current.style.transform = `scale(${(1 + 0.035 * trail.pulse).toFixed(4)})`;
    };
    frame = requestAnimationFrame(draw);
    return () => {
      gone = true;
      cancelAnimationFrame(frame);
      ear?.release();
      ctx.setTransform(1, 0, 0, 1, 0, 0);
      ctx.clearRect(0, 0, ctx.canvas.width, ctx.canvas.height);
      if (cover.current) cover.current.style.transform = '';
    };
  }, [playing]);

  return (
    <span className="relative my-[7vh] block size-[min(34vh,60vw)]">
      <canvas ref={canvas} aria-hidden="true" className="absolute" style={{ inset: -REACH, width: `calc(100% + ${2 * REACH}px)`, height: `calc(100% + ${2 * REACH}px)` }} />
      <img ref={cover} src={highestArtwork(url)} alt="" referrerPolicy="no-referrer" className="relative size-full rounded-[18px] object-cover opacity-85" />
    </span>
  );
}

/** The line being sung, its words lighting up as they come where they are timed. */
function SungLine({ line, moving, playing }: { line: LyricLine; moving: boolean; playing: boolean }) {
  const pieces = moving ? sungPieces(line) : null;
  const root = useRef<HTMLSpanElement>(null);
  const timed = pieces !== null;
  useEffect(() => {
    const words = timed ? sungPieces(line) : null;
    if (!words) return;
    let frame = 0;
    let last = 0;
    const light = (ms: number) => {
      if (playing) frame = requestAnimationFrame(light);
      if (ms - last < FRAME_MS) return;
      last = ms;
      const at = adjustedLyricsPositionMs((getPlayhead()?.sec ?? 0) * 1000, useLyricsSettings.getState().offsetMs);
      root.current?.querySelectorAll<HTMLElement>('[data-word]').forEach((el, i) => {
        const share = sungShare(words[i]!, at);
        el.style.backgroundPositionX = `${(1 - share) * 100}%`;
        el.style.transform = `translateY(${(-2 * share).toFixed(2)}px)`;
      });
    };
    frame = requestAnimationFrame(light);
    return () => cancelAnimationFrame(frame);
  }, [line, timed, playing]);
  if (!pieces) return <span className={moving ? 'block animate-fade-in' : 'block'}>{line.text}</span>;
  return (
    <span ref={root} className="block animate-fade-in">
      {pieces.map((piece, i) => (
        <span key={i}>
          {piece.lead}
          <span
            data-word
            className="inline-block bg-clip-text text-transparent"
            style={{ backgroundImage: 'linear-gradient(90deg, #fff 45%, rgb(255 255 255 / 0.36) 55%)', backgroundSize: '222% 100%', backgroundPositionX: '100%' }}
          >
            {piece.text}
          </span>
        </span>
      ))}
    </span>
  );
}

/**
 * A quiet screen for a computer left playing: the time, the cover with the sound moving around it and the words
 * being sung, over the cover's own colours. It creeps a little each minute, so nothing burns in, and with Ambient
 * Motion off, or reduced motion asked for, it stands still. A click or a key leaves it.
 */
function AmbientScreen() {
  const nowPlaying = usePlayer((s) => s.nowPlaying)!;
  const { data: lyrics } = useLyrics();
  const playing = usePlayer((s) => s.status === 'playing');
  const [visible, setVisible] = useState(() => !document.hidden);
  useEffect(() => {
    const sync = () => setVisible(!document.hidden);
    document.addEventListener('visibilitychange', sync);
    sync();
    return () => document.removeEventListener('visibilitychange', sync);
  }, []);
  const [now, setNow] = useState(time);
  const [at, setAt] = useState(-1);
  const reduced = useReducedMotion();
  const moving = useLook((state) => state.ambientMotion) && !reduced;
  const offsetMs = useLyricsSettings((state) => state.offsetMs);
  const lines = lyrics?.synced ? lyrics.lines : null;
  const root = useRef<HTMLButtonElement>(null);
  const minute = new Date().getMinutes();

  useEffect(() => {
    if (!visible) return;
    let timer: number;
    const updateClock = () => {
      setNow(time());
      timer = window.setTimeout(updateClock, 60_000 - Date.now() % 60_000);
    };
    updateClock();
    return () => clearTimeout(timer);
  }, [visible]);

  useEffect(() => {
    if (!visible) return;
    if (!lines?.length) {
      setAt(-1);
      return;
    }
    const look = () => {
      const ms = adjustedLyricsPositionMs((getPlayhead()?.sec ?? 0) * 1000, offsetMs);
      let found = -1;
      for (const [i, l] of lines.entries()) {
        if (l.timeMs > ms + 120) break;
        found = i;
      }
      setAt(found);
    };
    look();
    if (!playing) return;
    const timer = setInterval(look, 150);
    return () => clearInterval(timer);
  }, [lines, offsetMs, visible, playing]);

  useEffect(() => {
    root.current?.focus();
    const leave = (event: KeyboardEvent) => {
      event.preventDefault();
      event.stopImmediatePropagation();
      useLook.getState().setAmbient(false);
    };
    window.addEventListener('keydown', leave, true);
    return () => window.removeEventListener('keydown', leave, true);
  }, []);

  useEffect(() => {
    if (!visible || !playing) return;
    // The screen is what this is for: it stays on while Ambient Mode does.
    let lock: WakeLockSentinel | null = null;
    let gone = false;
    navigator.wakeLock?.request('screen').then(
      (got) => (gone ? void got.release() : (lock = got)),
      () => {},
    );
    return () => {
      gone = true;
      void lock?.release();
    };
  }, [visible, playing]);

  const line = lines?.[at];
  const next = lines?.slice(at + 1).find((l) => l.text.trim());
  return (
    <button
      ref={root}
      type="button"
      data-ambient
      aria-label="Leave Ambient Mode"
      onClick={() => useLook.getState().setAmbient(false)}
      className="fixed inset-0 z-[calc(var(--z-contextual-menus)+1)] grid animate-fade-in cursor-none place-items-center overflow-hidden bg-black text-white outline-none"
    >
      {nowPlaying.artworkUrl && (
        <img src={sizedArtwork(nowPlaying.artworkUrl, 60)} alt="" referrerPolicy="no-referrer" className="absolute inset-0 size-full scale-125 object-cover opacity-30 blur-[70px]" />
      )}
      <span
        className="relative flex flex-col items-center transition-transform duration-[4000ms] ease-in-out"
        style={{ transform: `translate(${((minute * 7) % 23) - 11}px, ${((minute * 5) % 19) - 9}px)` }}
      >
        <span className="text-[clamp(64px,13vh,150px)] leading-none font-semibold tabular-nums opacity-90">{now}</span>
        {nowPlaying.artworkUrl &&
          (moving ? (
            <LiveCover url={nowPlaying.artworkUrl} playing={visible && playing} />
          ) : (
            <img src={highestArtwork(nowPlaying.artworkUrl)} alt="" referrerPolicy="no-referrer" className="my-[3vh] size-[min(38vh,70vw)] rounded-[18px] object-cover opacity-80" />
          ))}
        <span className="max-w-[80vw] truncate text-[22px] leading-7 font-semibold opacity-85">{nowPlaying.title}</span>
        <span className="max-w-[80vw] truncate text-[17px] leading-6 opacity-55">{nowPlaying.artist}</span>
        <span className="mt-[2.5vh] flex min-h-[72px] max-w-[80vw] flex-col items-center gap-1.5 text-center">
          <span className="text-[26px] leading-9 font-semibold opacity-90">
            {line?.text.trim() ? <SungLine key={at} line={line} moving={moving} playing={visible && playing} /> : null}
          </span>
          {next && <span className="text-[18px] leading-7 font-medium opacity-35">{next.text}</span>}
        </span>
      </span>
    </button>
  );
}
