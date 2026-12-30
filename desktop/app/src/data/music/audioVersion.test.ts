import { beforeEach, expect, it, vi } from 'vitest';

const upNext = vi.fn();
const songs = vi.fn();
vi.mock('@/playback/youtube/innertube', () => ({
  getInnertube: vi.fn(),
  getMusicClient: vi.fn(async () => ({ music: { getUpNext: upNext, search: songs } })),
  getSignedInnertube: vi.fn(),
}));

import { fetchAudioVersion } from './api';

const cut = (id: string, type: 'ATV' | 'OMV', title: string, artist: string, seconds: number) => ({
  type: 'PlaylistPanelVideo',
  video_id: id,
  title: { toString: () => title },
  artists: [{ name: artist, channel_id: 'UC1' }],
  album: type === 'ATV' ? { name: 'Album', id: 'MPREb_1' } : undefined,
  duration: { seconds },
  thumbnail: [],
  badges: [],
  endpoint: { payload: { watchEndpointMusicSupportedConfigs: { watchEndpointMusicConfig: { musicVideoType: `MUSIC_VIDEO_TYPE_${type}` } } } },
});
const found = (id: string, title: string, artist: string, seconds: number) => ({
  type: 'MusicResponsiveListItem', item_type: 'song', id, title, artists: [{ name: artist, channel_id: 'UC1' }], duration: { seconds }, thumbnail: { contents: [] }, badges: [],
});
const results = (...rows: unknown[]) => ({ songs: { contents: rows }, contents: [{ type: 'MusicShelf', contents: rows }] });

beforeEach(() => { upNext.mockReset(); songs.mockReset(); });

// The report: the song that was picked stayed on screen while another recording of the same name played.
it('never looks for a stand-in for something that already is the song', async () => {
  upNext.mockResolvedValue({ contents: [cut('picked', 'ATV', 'Tu Mil Jaaye', 'Pritam', 316)] });
  songs.mockResolvedValue(results(found('other', 'Tu Mil Jaaye', 'Pritam', 240)));
  expect(await fetchAudioVersion('picked')).toBeNull();
  expect(songs).not.toHaveBeenCalled();
});

it('takes the song YouTube Music itself pairs with a video', async () => {
  upNext.mockResolvedValue({ contents: [{ type: 'PlaylistPanelVideoWrapper', primary: cut('clip', 'OMV', 'Song', 'Pritam', 300), counterpart: [cut('song', 'ATV', 'Song', 'Pritam', 280)] }] });
  expect((await fetchAudioVersion('clip'))?.videoId).toBe('song');
});

it('plays the video itself rather than somebody else’s song or another cut of it', async () => {
  upNext.mockResolvedValue({ contents: [cut('clip', 'OMV', 'Tu Mil Jaaye', 'Arijit Singh', 223)] });
  songs.mockResolvedValue(results(found('cover', 'Tu Mil Jaaye', 'Echo Music', 223), found('longer', 'Tu Mil Jaaye Phir Se', 'Arijit Singh', 225)));
  expect(await fetchAudioVersion('clip')).toBeNull();
});

it('is not sure of anything when the video is not in the answer', async () => {
  upNext.mockResolvedValue({ contents: [cut('stranger', 'OMV', 'Song', 'Pritam', 300)] });
  songs.mockResolvedValue(results(found('other', 'Song', 'Pritam', 300)));
  expect(await fetchAudioVersion('clip')).toBeNull();
});
