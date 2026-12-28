import type { Shelf } from '@/data/music/types';
import { normalisedTitle, type Candidate } from './builder';

// Only promote a chart hit already recommended by this song's station.
export function stationOrder(rows: Candidate[], shelves: Shelf[] = [], musicOnly = true): Candidate[] {
  const songs = rows.filter(row => !musicOnly || !row.isVideo);
  const hot = shelves.filter(s => /trending|top songs|charts/i.test(s.title)).flatMap(s => s.items);
  const at = songs.findIndex(({track}, index) => index > 2 && hot.some(item =>
    item.id === track.videoId || (normalisedTitle(item.title) === normalisedTitle(track.title) &&
    item.artists.some(a => track.artists.some(b => a.name.toLowerCase() === b.name.toLowerCase())))));
  if (at > 2) songs.splice(2, 0, ...songs.splice(at, 1));
  return songs;
}
