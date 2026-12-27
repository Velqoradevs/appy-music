/**
 * Liquid glass: a pane that bends what lies behind it at its rim, the way a
 * thick edge of glass does, and leaves the middle clear. The bend is a small
 * picture of the pane's own shape (red moves things sideways, green up and
 * down) that the browser applies on the graphics chip, so it costs a blur and
 * no more. It is drawn again only when the pane changes size.
 */
export interface Glass {
  /** How wide the bent rim is, in pixels. */
  rim?: number;
  /** How far the rim moves what is behind it, in pixels. */
  bend?: number;
  blur?: number;
}

const NS = 'http://www.w3.org/2000/svg';
const maps = new Map<string, string>();
let shelf: SVGSVGElement | null = null;
let count = 0;

/** How far a point is inside a rounded pane (negative outside), and which way is out. */
export function edge(x: number, y: number, width: number, height: number, radius: number): { inside: number; nx: number; ny: number } {
  const r = Math.min(radius, width / 2, height / 2);
  const px = x - width / 2;
  const py = y - height / 2;
  const qx = Math.abs(px) - (width / 2 - r);
  const qy = Math.abs(py) - (height / 2 - r);
  const sx = px < 0 ? -1 : 1;
  const sy = py < 0 ? -1 : 1;
  if (qx > 0 && qy > 0) {
    const d = Math.hypot(qx, qy) || 1;
    return { inside: r - d, nx: (sx * qx) / d, ny: (sy * qy) / d };
  }
  return qx > qy ? { inside: r - qx, nx: sx, ny: 0 } : { inside: r - qy, nx: 0, ny: sy };
}

function mapOf(width: number, height: number, radius: number, rim: number): string | null {
  const key = `${width}x${height}/${radius}/${rim}`;
  const known = maps.get(key);
  if (known) return known;
  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  const context = canvas.getContext?.('2d');
  if (!context) return null;
  const image = context.createImageData(width, height);
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const { inside, nx, ny } = edge(x + 0.5, y + 0.5, width, height, radius);
      // The slope of a round edge: steep at the very rim, flat where the pane begins.
      const t = Math.min(1, Math.max(0, 1 - inside / rim));
      const push = 0.35 * t * t + 0.65 * (1 - Math.sqrt(1 - t * t));
      const at = (y * width + x) * 4;
      image.data[at] = 128 - nx * push * 127;
      image.data[at + 1] = 128 - ny * push * 127;
      image.data[at + 2] = 128;
      image.data[at + 3] = 255;
    }
  }
  context.putImageData(image, 0, 0);
  const url = canvas.toDataURL();
  if (maps.size > 40) maps.delete(maps.keys().next().value!);
  maps.set(key, url);
  return url;
}

function make(name: string, attributes: Record<string, string | number>): SVGElement {
  const element = document.createElementNS(NS, name);
  for (const [key, value] of Object.entries(attributes)) element.setAttribute(key, String(value));
  return element;
}

/** Turns [element] into liquid glass until the returned function is called. */
export function attachLiquid(element: HTMLElement, { rim = 24, bend = 120, blur = 1.5 }: Glass = {}): () => void {
  if (typeof ResizeObserver === 'undefined') return () => {};
  if (!shelf) {
    shelf = make('svg', { width: 0, height: 0, 'aria-hidden': 'true' }) as SVGSVGElement;
    shelf.style.position = 'absolute';
  }
  if (!shelf.isConnected) document.body.append(shelf);
  const id = `liquid-${++count}`;
  const filter = make('filter', { id, filterUnits: 'userSpaceOnUse', primitiveUnits: 'userSpaceOnUse', x: 0, y: 0, 'color-interpolation-filters': 'sRGB' });
  const picture = make('feImage', { x: 0, y: 0, preserveAspectRatio: 'none', result: 'shape' });
  filter.append(picture, make('feDisplacementMap', { in: 'SourceGraphic', in2: 'shape', scale: bend, xChannelSelector: 'R', yChannelSelector: 'G' }));
  shelf.append(filter);

  let drawn = '';
  const draw = () => {
    const width = Math.round(element.offsetWidth);
    const height = Math.round(element.offsetHeight);
    if (width < 8 || height < 8 || width * height > 900_000) return;
    const radius = Math.min(parseFloat(getComputedStyle(element).borderTopLeftRadius) || 0, height / 2, width / 2);
    const size = `${width}x${height}/${radius}`;
    if (size === drawn) return;
    const url = mapOf(width, height, radius, Math.min(rim, width / 2, height / 2));
    if (!url) return;
    drawn = size;
    for (const one of [filter, picture]) {
      one.setAttribute('width', String(width));
      one.setAttribute('height', String(height));
    }
    picture.setAttribute('href', url);
    element.style.backdropFilter = `blur(${blur}px) url(#${id}) saturate(1.7)`;
    element.dataset.liquid = '';
  };
  draw();
  const observer = new ResizeObserver(draw);
  observer.observe(element);
  return () => {
    observer.disconnect();
    filter.remove();
    element.style.backdropFilter = '';
    delete element.dataset.liquid;
  };
}

/** `ref={liquid}`: a bar or a pane. */
export const liquid = (element: HTMLElement | null) => (element ? attachLiquid(element) : undefined);
/** `ref={liquidButton}`: something small and round, bent less. */
export const liquidButton = (element: HTMLElement | null) => (element ? attachLiquid(element, { rim: 13, bend: 44, blur: 1 }) : undefined);
