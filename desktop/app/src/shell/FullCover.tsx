import { useEffect, useState, type ReactNode } from 'react';
import { sizedArtwork } from '@/lib/artwork';

/** Sharp on a tall window, and a fraction of the largest there is, so it comes quickly. */
const SHARP = 1200;

/**
 * The cover as large as the window is tall, melting into the player's own
 * background at its edges. It holds still, so it costs one picture; the blur it
 * melts into is the one already moving behind it. Beside the lyrics it slides to the left.
 */
export function FullCover({ url, shown, aside, children }: { url: string | null; shown: boolean; aside: boolean; children?: ReactNode }) {
  // The last cover stays underneath until the next one has arrived, so a new song never flashes.
  const [ready, setReady] = useState<string | null>(null);
  const [before, setBefore] = useState<string | null>(null);
  useEffect(() => {
    if (!url || url === ready) return;
    const image = new Image();
    image.referrerPolicy = 'no-referrer';
    let gone = false;
    const show = () => {
      if (gone) return;
      setBefore(ready);
      setReady(url);
    };
    image.onload = show;
    image.src = sizedArtwork(url, SHARP);
    return () => {
      gone = true;
    };
  }, [url, ready]);
  const picture = 'absolute inset-0 size-full object-cover';
  return (
    <div
      aria-hidden="true"
      data-shown={shown || undefined}
      className="full-cover"
      data-aside={aside || undefined}
    >
      {/* The small picture the bar already has, softened, until the sharp one is here: never an empty page. */}
      {url && url !== ready && <img src={sizedArtwork(url, 34)} alt="" referrerPolicy="no-referrer" className={`${picture} scale-110 blur-[14px]`} />}
      {before && url === ready && <img src={sizedArtwork(before, SHARP)} alt="" referrerPolicy="no-referrer" className={picture} />}
      {ready && url === ready && <img key={ready} src={sizedArtwork(ready, SHARP)} alt="" referrerPolicy="no-referrer" className={`${picture} animate-fade-in`} />}
      {children}
    </div>
  );
}
