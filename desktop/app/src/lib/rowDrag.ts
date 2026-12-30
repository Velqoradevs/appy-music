import { useCallback, useEffect, useRef, useState, type CSSProperties, type PointerEvent as ReactPointerEvent } from 'react';

/** Where the row picked up at [from] would land, moved [dy] pixels, among rows [height] tall between [first] and [last]. */
export function landingRow(from: number, dy: number, height: number, first: number, last: number): number {
  return Math.min(last, Math.max(first, from + Math.round(dy / height)));
}

/** How far the row at [at] steps aside while the one from [from] is held over [to]. */
export function stepAside(at: number, from: number, to: number, height: number): number {
  if (at > from && at <= to) return -height;
  if (at < from && at >= to) return height;
  return 0;
}

interface Drag {
  from: number;
  to: number;
  dy: number;
  /** Let go of: on its way to the place it lands in. */
  landing: boolean;
}

/** A spring as the browser draws it: it passes its place once and settles. */
const SPRING = 'transform 0.42s linear(0, 0.23, 0.62 24%, 0.88 36%, 1.01 48%, 1.035 58%, 1.015 74%, 1)';
const START_PX = 5;
const LAND_MS = 200;

/**
 * Rows picked up and put down elsewhere with the pointer. The one in hand follows it, the others spring out of the
 * way, and the page runs along near its ends. [onMove] is told once, when the row has landed.
 */
export function useRowDrag({ height, first, last, onMove }: { height: number; first: number; last: number; onMove: (from: number, to: number) => void }) {
  const [drag, setDrag] = useState<Drag | null>(null);
  const live = useRef({ first, last, onMove });
  live.current = { first, last, onMove };
  const stop = useRef<(() => void) | null>(null);
  useEffect(() => () => stop.current?.(), []);

  const start = useCallback((at: number, event: ReactPointerEvent<HTMLElement>) => {
    if (event.button !== 0 || stop.current) return;
    // A button, a link or a menu in the row keeps its own click.
    if ((event.target as Element).closest('a,[aria-haspopup],[role="menu"],input')) return;
    const row = event.currentTarget;
    const page = row.closest<HTMLElement>('[data-row-scroller]') ?? document.getElementById('scrollable-page');
    const downY = event.clientY;
    const scrolledFrom = page?.scrollTop ?? 0;
    let y = downY;
    let held: Drag | null = null;
    let frame = 0;
    const place = () => {
      const dy = y - downY + (page?.scrollTop ?? 0) - scrolledFrom;
      held = { from: at, to: landingRow(at, dy, height, live.current.first, live.current.last), dy, landing: false };
      setDrag(held);
    };
    const run = () => {
      if (page && held) {
        const box = page.getBoundingClientRect();
        const near = 64;
        const push = y < box.top + near ? (y - box.top - near) / near : y > box.bottom - near ? (y - box.bottom + near) / near : 0;
        if (push) {
          page.scrollTop += Math.max(-1.5, Math.min(1.5, push)) * 12;
          place();
        }
      }
      frame = requestAnimationFrame(run);
    };
    const move = (e: PointerEvent) => {
      y = e.clientY;
      if (!held) {
        if (Math.abs(y - downY) < START_PX) return;
        frame = requestAnimationFrame(run);
        document.documentElement.classList.add('row-dragging');
      }
      e.preventDefault();
      place();
    };
    const end = (keep: boolean) => {
      cancelAnimationFrame(frame);
      window.removeEventListener('pointermove', move);
      window.removeEventListener('pointerup', up);
      window.removeEventListener('pointercancel', cancel);
      window.removeEventListener('keydown', key, true);
      stop.current = null;
      if (!held) return;
      // The click that ends a drag is not a click on the song.
      const swallow = (e: MouseEvent) => (e.preventDefault(), e.stopPropagation());
      window.addEventListener('click', swallow, { capture: true, once: true });
      setTimeout(() => window.removeEventListener('click', swallow, true), 0);
      const to = keep ? held.to : at;
      setDrag({ from: at, to, dy: (to - at) * height, landing: true });
      setTimeout(() => {
        document.documentElement.classList.remove('row-dragging');
        setDrag(null);
        if (to !== at) live.current.onMove(at, to);
      }, LAND_MS);
    };
    const up = () => end(true);
    const cancel = () => end(false);
    const key = (e: KeyboardEvent) => {
      if (e.key !== 'Escape' || !held) return;
      e.stopPropagation();
      end(false);
    };
    window.addEventListener('pointermove', move, { passive: false });
    window.addEventListener('pointerup', up);
    window.addEventListener('pointercancel', cancel);
    window.addEventListener('keydown', key, true);
    stop.current = cancel;
  }, [height]);

  /** What the row at [at] looks like right now. */
  const styleOf = (at: number): CSSProperties | undefined => {
    if (!drag) return undefined;
    if (at === drag.from) {
      return {
        transform: `translateY(${drag.dy}px) scale(${drag.landing ? 1 : 1.02})`,
        transition: drag.landing ? `transform ${LAND_MS}ms cubic-bezier(0.22, 1, 0.36, 1), box-shadow 0.2s` : 'box-shadow 0.2s',
        boxShadow: drag.landing ? 'none' : '0 12px 34px rgb(0 0 0 / 0.36)',
        background: 'var(--pageBG)',
        position: 'relative',
        zIndex: 3,
      };
    }
    return { transform: `translateY(${stepAside(at, drag.from, drag.to, height)}px)`, transition: SPRING };
  };
  return { start, styleOf, dragging: drag !== null };
}
