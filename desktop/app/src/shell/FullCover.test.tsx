// @vitest-environment happy-dom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import { FullCover } from './FullCover';

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

it('shows the small cover until the sharp one has arrived, and never nothing', () => {
  const waiting: { onload: (() => void) | null; src: string }[] = [];
  vi.stubGlobal('Image', class { onload: (() => void) | null = null; src = ''; referrerPolicy = ''; constructor() { waiting.push(this); } });
  const place = document.createElement('div');
  const root = createRoot(place);
  const url = 'https://lh3.googleusercontent.com/one=w60-h60';
  act(() => root.render(<FullCover url={url} shown aside={false} />));
  expect(place.querySelectorAll('img').length).toBe(1);
  expect(place.querySelector('img')!.className).toContain('blur');
  act(() => waiting.at(-1)!.onload?.());
  expect(place.querySelectorAll('img').length).toBe(1);
  expect(place.querySelector('img')!.className).not.toContain('blur');
  act(() => root.render(<FullCover url="https://lh3.googleusercontent.com/two=w60-h60" shown aside={false} />));
  expect(place.querySelectorAll('img').length).toBe(1);
  expect(place.querySelector('img')!.src).toContain('two');
  act(() => root.unmount());
  vi.unstubAllGlobals();
});
