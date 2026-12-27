import { useEffect, useState, type ReactNode } from 'react';
import { highestArtwork, sizedArtwork } from '@/lib/artwork';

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
    image.src = highestArtwork(url);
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
      {before && <img src={sizedArtwork(before, 600)} alt="" referrerPolicy="no-referrer" className={picture} />}
      {ready && <img key={ready} src={highestArtwork(ready)} alt="" referrerPolicy="no-referrer" className={`${picture} animate-fade-in`} />}
      {children}
    </div>
  );
}
