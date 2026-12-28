import { expect, it } from 'vitest';
import type { Shelf } from '@/data/music/types';
import type { Candidate } from './builder';
import { stationOrder } from './stationOrder';

it('keeps the first two songs and promotes a related chart song without adding strangers', () => {
  const rows: Candidate[] = ['v','a','b','c','d'].map(id => ({isVideo:id === 'v',track:{videoId:id,title:id,artists:[], album:null, durationSec:180, explicit:false, thumbnail:null, index:null, plays:null}}));
  const charts: Shelf[] = [{title:'Trending',layout:'tracks',strapline:null,seeAll:null,items:['x','d'].map(id=>({id,title:id,artists:[], kind:'song' as const,subtitle:'',album:null,thumbnail:null,wide:false,durationSec:180,explicit:false}))}];
  expect(stationOrder(rows,charts).map(row=>row.track.videoId)).toEqual(['a','b','d','c']);
  expect(stationOrder(rows,[],false)).toEqual(rows);
});
