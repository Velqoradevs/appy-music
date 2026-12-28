import { useEffect, useRef, useState } from 'react';
import { highestArtwork, sizedArtwork } from '@/lib/artwork';
import { useLyrics } from '@/lyrics/useLyrics';
import { useLook } from '@/state/look';
import { getPlayhead, usePlayer } from '@/state/player';
import { useUi } from '@/state/ui';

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

/**
 * A quiet screen for a computer left playing: the time, the cover and the line
 * being sung, over the cover's own colours. It looks twice a second and creeps a
 * little each minute, so nothing burns in and next to nothing is drawn. A click or a key leaves it.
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
  const [line, setLine] = useState('');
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
    if (!lyrics?.synced || !lyrics.lines.length) {
      setLine('');
      return;
    }
    const lines = lyrics.lines;
    const look = () => {
      const at = (getPlayhead()?.sec ?? 0) * 1000;
      let text = '';
      for (const l of lines) {
        if (l.timeMs > at) break;
        text = l.text;
      }
      setLine(text);
    };
    look();
    if (!playing) return;
    const timer = setInterval(look, 500);
    return () => clearInterval(timer);
  }, [lyrics, visible, playing]);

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
        {nowPlaying.artworkUrl && (
          <img src={highestArtwork(nowPlaying.artworkUrl)} alt="" referrerPolicy="no-referrer" className="mt-[4vh] size-[min(38vh,70vw)] rounded-[18px] object-cover opacity-80" />
        )}
        <span className="mt-[3vh] max-w-[80vw] truncate text-[22px] leading-7 font-semibold opacity-85">{nowPlaying.title}</span>
        <span className="max-w-[80vw] truncate text-[17px] leading-6 opacity-55">{nowPlaying.artist}</span>
        <span className="mt-[3vh] min-h-8 max-w-[80vw] text-center text-[22px] leading-8 font-medium opacity-70">{line}</span>
      </span>
    </button>
  );
}
