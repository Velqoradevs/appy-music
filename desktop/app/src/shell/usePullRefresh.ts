import { useEffect, type RefObject } from 'react';
import { queryClient } from '@/lib/queryClient';
import { toast } from '@/state/toast';

const TRIP = 92;
const MOST = 170;
/** A trackpad sends many small steps; one notch of a wheel is a single large one and is not a pull. */
const NOTCH = 60;

/** A pull's next length, giving less the further it has gone. */
export function pulled(at: number, by: number): number {
  return Math.min(MOST, Math.max(0, at + by * (1 - Math.min(1, at / MOST)) * 0.6));
}

/** Pulling the page down past its top, on a trackpad or a touch screen, asks YouTube Music for it again. */
export function usePullRefresh(scroller: RefObject<HTMLElement | null>, content: RefObject<HTMLElement | null>, drop: RefObject<HTMLElement | null>) {
  useEffect(() => {
    const page = scroller.current;
    if (!page) return;
    let at = 0;
    let busy = false;
    let idle = 0;
    let touch: number | null = null;
    const show = (spring: boolean) => {
      const body = content.current;
      const mark = drop.current;
      if (!body || !mark) return;
      const ease = spring ? 'transform 0.5s cubic-bezier(0.22, 1.2, 0.36, 1), opacity 0.3s' : 'none';
      body.style.transition = ease;
      // No transform at rest: one would make this the frame that fixed and sticky things hang on.
      body.style.transform = at > 0 ? `translateY(${at}px)` : '';
      mark.style.transition = ease;
      mark.style.transform = `translate(-50%, ${at * 0.5 - 34}px) scale(${0.5 + 0.5 * Math.min(1, at / TRIP)})`;
      mark.style.opacity = String(Math.min(1, (at / TRIP) * 1.6));
      mark.style.setProperty('--pull', String(Math.min(1, at / TRIP)));
      mark.toggleAttribute('data-busy', busy);
    };
    const release = async () => {
      if (busy) return;
      if (at < TRIP) { at = 0; return show(true); }
      busy = true;
      at = TRIP * 0.8;
      show(true);
      const least = new Promise((done) => setTimeout(done, 650));
      try {
        await queryClient.refetchQueries({ queryKey: ['music'], type: 'active' }, { throwOnError: true });
      } catch {
        toast('Could not refresh. Check your connection.');
      }
      await least;
      busy = false;
      at = 0;
      show(true);
    };
    const wheel = (e: WheelEvent) => {
      if (busy || e.ctrlKey || Math.abs(e.deltaX) > Math.abs(e.deltaY)) return;
      if (at <= 0 && (page.scrollTop > 0 || e.deltaY >= 0 || Math.abs(e.deltaY) >= NOTCH)) return;
      at = pulled(at, -e.deltaY);
      show(false);
      clearTimeout(idle);
      idle = window.setTimeout(() => void release(), 130);
    };
    const down = (e: TouchEvent) => { touch = page.scrollTop <= 0 && e.touches.length === 1 ? e.touches[0]!.clientY : null; };
    const move = (e: TouchEvent) => {
      if (touch === null || busy) return;
      const y = e.touches[0]!.clientY;
      if (at <= 0 && (y <= touch || page.scrollTop > 0)) return void (touch = y);
      e.preventDefault();
      at = pulled(at, y - touch);
      touch = y;
      show(false);
    };
    const up = () => { touch = null; if (at > 0) void release(); };
    page.addEventListener('wheel', wheel, { passive: true });
    page.addEventListener('touchstart', down, { passive: true });
    page.addEventListener('touchmove', move, { passive: false });
    page.addEventListener('touchend', up);
    page.addEventListener('touchcancel', up);
    return () => {
      clearTimeout(idle);
      page.removeEventListener('wheel', wheel);
      page.removeEventListener('touchstart', down);
      page.removeEventListener('touchmove', move);
      page.removeEventListener('touchend', up);
      page.removeEventListener('touchcancel', up);
    };
  }, [scroller, content, drop]);
}
