import { expect, it } from 'vitest';
import { alike, bestArtist } from './bestArtist';
import type { MusicItem, SearchResults } from './types';

const item = (kind: MusicItem['kind'], title: string): MusicItem => ({ kind, id: title, title, subtitle: '', artists: [], album: null, thumbnail: null, wide: false, durationSec: null, explicit: false });
const results = (...top: MusicItem[]): SearchResults => ({ top, songs: [], artists: [], albums: [], playlists: [], videos: [] });

it('forgives a slip in a name, and nothing in a short one', () => {
  expect(alike('krshna', 'KR$NA')).toBe(true);
  expect(alike('ap dilon', 'AP Dhillon')).toBe(true);
  expect(alike('beyonce', 'Beyoncé')).toBe(true);
  expect(alike('red', 'ked')).toBe(false);
  expect(alike('krishna bhajan', 'KR$NA')).toBe(false);
});

it('puts the artist that was typed before a playlist of a similar name', () => {
  const rapper = item('artist', 'KR$NA');
  expect(bestArtist('krshna', results(item('playlist', 'Jai Shri Krishna')), [item('song', 'Boom Shaka'), rapper])).toBe(rapper);
  expect(bestArtist('krshna', results(item('artist', 'Krishna Das')), [rapper])).toBe(rapper);
  expect(bestArtist('honey sing', results(item('artist', 'Yo Yo Honey Singh')), [rapper])?.title).toBe('Yo Yo Honey Singh');
  expect(bestArtist('krishna bhajan', results(item('playlist', 'Jai Shri Krishna')), [rapper])).toBeNull();
  const king = item('artist', 'King');
  expect(bestArtist('king', results(king), [rapper])).toBe(king);
});
