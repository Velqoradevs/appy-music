import { useQuery } from '@tanstack/react-query';
import { desktop, type LinkedTrack } from '@/desktop';
import { matchCatalogue } from '@/data/links/savedLists';
import { useState, useEffect, useRef } from 'react';
import { useSearchParams } from 'react-router';
import { searchAddons } from '@/addons/resolve';
import { addonName, ensureAddonsLoaded, useAddons } from '@/addons/store';
import { TrackList } from '@/components/music/TrackList';
import { qualityTier } from '@/addons/format';
import type { Track } from '@/data/music/types';
import { PrefetchLink } from '@/components/PrefetchLink';
import { Artwork } from '@/components/music/Artwork';
import { CategoryTiles } from '@/components/music/CategoryTiles';
import { hrefFor } from '@/components/music/links';
import { playList, playTrack, shuffleList, toTrack } from '@/components/music/play';
import { detailButton } from '@/components/music/DetailHeader';
import { bestArtist } from '@/data/music/bestArtist';
import { Radio, Shuffle } from 'lucide-react';
import { SearchField } from '@/components/music/SearchField';
import { Shelves } from '@/components/music/ShelfView';
import { TrackMenu } from '@/components/music/TrackMenu';
import { EmptyState, LoadError, NeedsExtension } from '@/components/music/States';
import { useArtist, useCategories, useSearch, useSuggestions, useYouTubeReady } from '@/data/music/queries';
import type { MusicItem, SearchResults, Shelf } from '@/data/music/types';
import { isMusicItemCurrent, isTrackRowCurrent } from '@/components/music/nowPlayingMatch';
import { PlayingIndicator } from '@/components/music/PlayingIndicator';
import { SkeletonBlock, SkeletonLine } from '@/components/Skeleton';
import { ShelfSkeleton } from '@/skeletons/ShelfSkeleton';
import { usePlayer } from '@/state/player';

const KIND_LABEL: Record<MusicItem['kind'], string> = {
  song: 'Song',
  video: 'Video',
  album: 'Album',
  playlist: 'Playlist',
  'spotify-playlist': 'Spotify Playlist',
  artist: 'Artist',
  episode: 'Episode',
  podcast: 'Podcast',
  unknown: '',
};

/** Apple's result shelves, in its order, from results grouped by kind. */
function shelvesFor(results: SearchResults): Shelf[] {
  const shelf = (title: string, items: MusicItem[], layout: Shelf['layout']): Shelf | null =>
    items.length ? { title, strapline: null, layout, items, seeAll: null } : null;
  return [
    shelf('Artists', results.artists, 'circle'),
    shelf('Albums', results.albums, 'square'),
    shelf('Songs', results.songs, 'tracks'),
    shelf('Playlists', results.playlists, 'square'),
    shelf('Videos', results.videos, 'video'),
  ].filter((s): s is Shelf => !!s);
}

const sectionTitle = 'mx-(--body-gutter) mt-3 type-title-2-emphasized';
// Top Results: 3 columns, gap 20px; 118px cards with 90px artwork.
const topGrid =
  'mx-(--body-gutter) mt-3 mb-8 grid grid-cols-3 gap-5 max-lg:grid-cols-2 max-[607px]:grid-cols-[minmax(0,1fr)] max-[607px]:gap-1';
// The card is a relative box and the play/link layer fills it: a playable
// item's track menu is a sibling over the card's bottom-right corner, because a
// button can't be nested inside the card's own link or button.
const topCard = 'group/top relative rounded-[8px] bg-quinary hover:bg-quaternary';
const top =
  'grid min-h-[118px] w-full grid-cols-[90px_minmax(0,1fr)] items-center gap-x-3.5 px-3 py-3.5 text-left';
const topMenu =
  'absolute right-2 bottom-2 z-3 grid size-7 place-items-center rounded-full text-key opacity-0 transition-opacity duration-100 ease-in group-hover/top:opacity-100 focus-visible:opacity-100 hover:bg-quinary data-open:opacity-100';
const topText = 'flex min-w-0 flex-col gap-0.5';

function TopResult({ item }: { item: MusicItem }) {
  const href = hrefFor(item);
  const playable = item.kind === 'song' || item.kind === 'video';
  const current = usePlayer((s) => {
    const activeSource = s.nowPlaying ? (s.queue[s.index]?.source ?? null) : null;
    if (isMusicItemCurrent(s.nowPlaying?.videoId, activeSource, item, s.nowPlaying?.aliasVideoIds)) return true;
    return playable
      ? isTrackRowCurrent(s.nowPlaying, activeSource, {
          videoId: item.id,
          title: item.title,
          artists: item.artists,
          durationSec: item.durationSec,
        })
      : false;
  });
  const playing = usePlayer((s) => current && (s.status === 'playing' || s.status === 'buffering'));
  const body = (
    <>
      <div className="relative w-[90px]">
        <Artwork
          src={item.thumbnail}
          displayWidth={90}
          aspect={item.wide ? 16 / 9 : 1}
          radius={item.kind === 'artist' ? '50%' : 'var(--radius-artwork-small)'}
        />
        {current && (
          <PlayingIndicator
            playing={playing}
            className="pointer-events-none absolute top-1/2 left-1/2 -translate-x-1/2 -translate-y-1/2"
          />
        )}
      </div>
      <div className={playable ? `${topText} pr-9` : topText}>
        <span className="line-clamp-2 type-title-3">{item.title}</span>
        <span className="truncate type-callout text-secondary">
          {[KIND_LABEL[item.kind], item.kind === 'artist' ? null : item.artists.map((a) => a.name).join(', ')].filter(Boolean).join(' · ')}
        </span>
      </div>
    </>
  );
  return (
    <div className={topCard}>
      {href ? (
        <PrefetchLink to={href} className={top}>
          {body}
        </PrefetchLink>
      ) : (
        <button className={top} onClick={() => item.kind === "song" && usePlayer.getState().autoplay ? void usePlayer.getState().startRadio(toTrack(item)).catch(() => {}) : playTrack(item)}>
          {body}
        </button>
      )}
      {playable && <TrackMenu track={toTrack(item)} className={topMenu} />}
    </div>
  );
}

/** The artist a search is about, as YouTube Music itself opens with: who they are, their songs shuffled or mixed, and the best of them. */
function ArtistCard({ item }: { item: MusicItem }) {
  const artist = useArtist(item.id);
  const [mixing, setMixing] = useState(false);
  const songs = artist.data?.topSongs ?? [];
  const href = hrefFor(item);
  const context = { source: { title: item.title, type: 'artist' as const, id: item.id } };
  const audience = artist.data?.audience ?? (item.subtitle.replace(/^Artist\s*[•·]\s*/i, '') || 'Artist');
  async function mix() {
    if (mixing || !songs[0]) return;
    setMixing(true);
    try {
      await usePlayer.getState().startRadio(songs[Math.floor(Math.random() * Math.min(5, songs.length))]!);
    } catch {
      playList(songs, 0, context);
    } finally {
      setMixing(false);
    }
  }
  return (
    <section aria-label="Artist" className="mx-(--body-gutter) mt-2 mb-7 grid grid-cols-[minmax(260px,0.8fr)_minmax(0,1.2fr)] items-center gap-x-7 rounded-[22px] bg-quinary p-5 max-lg:grid-cols-1 max-lg:gap-y-4">
      <div className="flex min-w-0 flex-col gap-4">
        <PrefetchLink to={href!} className="group/name flex min-w-0 items-center gap-4">
          <span className="w-[92px] flex-none"><Artwork src={item.thumbnail} displayWidth={92} aspect={1} radius="50%" /></span>
          <span className="flex min-w-0 flex-col gap-0.5">
            <span className="line-clamp-2 type-title-1-emphasized group-hover/name:underline">{item.title}</span>
            <span className="truncate type-callout text-secondary">{audience}</span>
          </span>
        </PrefetchLink>
        <div className="flex gap-2.5">
          <button className={`${detailButton.pill} flex-1`} disabled={!songs.length} onClick={() => shuffleList(songs, context)}><Shuffle size={16} strokeWidth={2.4} /> Shuffle</button>
          <button className="inline-flex h-9 flex-1 items-center justify-center gap-1.5 rounded-pill bg-quaternary px-3 type-title-3-emphasized disabled:opacity-40 enabled:hover:brightness-110" disabled={!songs.length || mixing} onClick={() => void mix()}><Radio size={16} strokeWidth={2.2} /> {mixing ? 'Starting…' : 'Mix'}</button>
        </div>
      </div>
      <div className="[&>div]:mx-0">
        {songs.length ? <TrackList tracks={songs.slice(0, 3)} variant="album" source={context.source} onPlayTrack={(_, i) => playList(songs, i, context)} />
          : artist.isError ? null : <SkeletonBlock height={138} radius="12px" />}
      </div>
    </section>
  );
}

function ResultsSkeleton() {
  return (
    <div aria-busy="true">
      <div className={sectionTitle}>
        <SkeletonLine lineHeight={22} fontSize={17} width={130} />
      </div>
      <div className={topGrid} aria-hidden="true">
        {Array.from({ length: 6 }, (_, i) => (
          <div key={i} className={`${topCard} ${top}`}>
            <SkeletonBlock width={90} height={90} radius="var(--radius-artwork-small)" />
            <div className={topText}>
              <SkeletonLine lineHeight={20} fontSize={15} width="70%" />
              <SkeletonLine lineHeight={15} fontSize={12} width="40%" />
            </div>
          </div>
        ))}
      </div>
      <ShelfSkeleton kind="circle" />
      <ShelfSkeleton kind="square" />
    </div>
  );
}

function Results({ query }: { query: string }) {
  const search = useSearch(query);
  const suggested = useSuggestions(query);
  const extra = useQuery({queryKey:['saavn',query],queryFn:()=>desktop?.links?.search?.(query) ?? Promise.resolve([]),
    enabled: !!desktop?.links?.search && query.length > 1, staleTime: 300000});
  const addons = useAddons(s => s.sources);
  const enabled = addons.filter(source => source.enabled && source.baseUrl);
  const extraTracks = useQuery({
    queryKey: ['addons', 'search', query, enabled.map(source => source.id)],
    queryFn: () => searchAddons(query),
    enabled: enabled.length > 0,
    staleTime: 300000,
  });
  const only = usePlayer(s => s.preferMusicOnly);
  const [tab,setTab] = useState('All');
  const [notice,setNotice] = useState('');
  const request = useRef(0);
  useEffect(() => { setTab('All'); setNotice(''); return () => { request.current++; }; },[query,only]);
  async function play(row: LinkedTrack) {
    const id = ++request.current;
    setNotice('Finding '+row.title+'…');
    const track = await matchCatalogue(row).catch(()=>null);
    if (request.current !== id) return;
    setNotice(track ? '' : 'No matching recording available');
    if (track) {
      if (usePlayer.getState().autoplay) void usePlayer.getState().startRadio(track).catch(() => setNotice('Radio unavailable'));
      else playTrack(track);
    }
  }
  if (search.isError && !extra.data?.length && !extra.isFetching && !extraTracks.data?.length && !extraTracks.isFetching) return <LoadError error={search.error} onRetry={() => void search.refetch()} />;
  if (!search.data && !extra.data?.length && !extraTracks.data?.length && !search.isError) return <ResultsSkeleton />;
  const all = tab === 'All';
  const artist = all ? bestArtist(query, search.data, suggested.data?.items) : null;
  const seen = new Set<string>();
  const clean = (s:string) => s.toLowerCase().replace(/official (music )?(audio|video)|lyrics?| - topic/g,'').replace(/[^\p{L}\p{N}\p{M}]+/gu,' ').trim();
  const unique = (title:string,artist:string) => {
    const lead = clean(artist.split(/,| & | feat[.] /)[0] ?? '');
    const t = clean(title);
    const key = (lead && t.startsWith(lead+' ') ? t.slice(lead.length+1) : t)+'|'+lead;
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  };
  const keep = (item:MusicItem) => item.kind !== 'video' && (item.kind !== 'song' || unique(item.title,item.artists[0]?.name ?? ''));
  const source = search.data;
  const results = {top: all ? source?.top.filter((item) => item.id !== artist?.id).filter(keep) ?? [] : []};
  const shelves = source ? shelvesFor({...source, songs:source.songs.filter(keep)})
    .filter(s => s.title === 'Videos' ? !only && tab === 'Videos' : all || tab === s.title) : [];
  const rank = (row: { audioQuality: string; format: string; isHiRes: boolean; isDolbyAtmos: boolean }) =>
    row.isDolbyAtmos ? -1 : qualityTier(row.audioQuality + ' ' + row.format) === 'LOSSLESS' ? (row.isHiRes ? 2 : 1) : 0;
  const addonRows = all || tab === 'Songs' ? [...(extraTracks.data ?? [])]
    .sort((a,b) => rank(b.row) - rank(a.row))
    .filter(({row}) => !row.isDolbyAtmos && unique(row.title, row.artist)) : [];
  const catalogue = all || tab === 'Songs' ? extra.data?.filter(r => unique(r.title,r.artist)) ?? [] : [];
  return (
    <>
      <div className="mx-(--body-gutter) flex flex-wrap gap-2 py-3">
        {['All','Songs','Playlists','Albums','Artists',...(only ? [] : ['Videos'])].map(label =>
          <button key={label} aria-pressed={tab === label} className="rounded-full px-4 py-2 bg-quaternary aria-pressed:bg-key aria-pressed:text-white" onClick={()=>setTab(label)}>{label}</button>)}
        <label className="ml-auto flex items-center gap-2"><input type="checkbox" checked={only} onChange={e=>usePlayer.getState().setPreferMusicOnly(e.target.checked)}/>Music only</label>
      </div>
      {artist && <ArtistCard key={artist.id} item={artist} />}
      {!artist && !results.top.length && !shelves.length && !catalogue.length && !addonRows.length && !extraTracks.isFetching && !extra.isFetching && <EmptyState title="No Results" detail="Try another category or search."/>}
      {results.top.length > 0 && (
        <section aria-label="Top Results">
          <h2 className={sectionTitle}>Top Results</h2>
          <div className={topGrid}>
            {results.top.map((item) => (
              <TopResult key={item.id} item={item} />
            ))}
          </div>
        </section>
      )}
      <Shelves shelves={shelves} />
      {addonRows.length > 0 && <AddonResults rows={addonRows} query={query} />}
      <div className="mx-(--body-gutter)" role="status">{notice}</div>
      {catalogue.map(row => <button key={row.title+'|'+row.artist} className="block w-full px-(--body-gutter) py-3 text-left hover:bg-quaternary" onClick={()=>void play(row)}>
        {row.title} <span className="text-secondary">{row.artist}</span>
      </button>)}
    </>
  );
}

function Landing() {
  const categories = useCategories();
  if (categories.isError) return <LoadError error={categories.error} onRetry={() => void categories.refetch()} />;
  if (!categories.data) {
    return (
      <div className="mx-(--body-gutter) mt-[46px] mb-8 grid grid-cols-4 gap-5" aria-busy="true">
        {Array.from({ length: 12 }, (_, i) => (
          <SkeletonBlock key={i} aspectRatio="16 / 9" radius="var(--radius-artwork-large)" />
        ))}
      </div>
    );
  }
  return <CategoryTiles groups={categories.data.map((g) => ({ ...g, title: g.title || 'Browse Categories' }))} />;
}

function AddonResults({ rows, query }: { rows: Awaited<ReturnType<typeof searchAddons>>; query: string }) {
  const tracks: Track[] = rows.map(({ key, row, source }) => ({
    videoId: key,
    title: row.title,
    artists: row.artist ? [{ name: row.artist, id: null }] : [{ name: addonName(source), id: null }],
    album: row.album ? { name: row.album, id: null } : null,
    durationSec: row.durationSec,
    explicit: false,
    thumbnail: row.artwork,
    index: null,
    plays: [addonName(source), row.isHiRes ? 'Hi-Res' : row.audioQuality].filter(Boolean).join(' · ') || null,
  }));
  return (
    <section aria-label="More songs" className="mt-3">
      <TrackList tracks={tracks} variant="playlist" source={{ title: query, type: 'search' }} />
    </section>
  );
}

/** Search (report §6): a sticky bar with the field, then categories or grouped results. */
export default function SearchPage() {
  const { missing } = useYouTubeReady();
  const [params, setParams] = useSearchParams();
  const query = params.get('q') ?? '';
  const anyAddon = useAddons(s => s.sources.some(source => source.enabled));
  useEffect(() => void ensureAddonsLoaded(), []);
  const setSearch = (q: string) => setParams(q ? { q } : {});

  return (
    <>
      {/*
        The sticky scope bar holding the field (report §6: 62px, padding 12px 0). Its glass sits on
        a layer behind it, not on the bar: an element with a backdrop-filter is a backdrop root, so
        the suggestions inside it could only blur the bar itself and showed the page underneath unblurred.
      */}
      <div className="sticky top-0 z-[calc(var(--z-default)+5)] flex justify-center px-(--body-gutter) py-3 before:absolute before:inset-0 before:-z-1 before:bg-header-material before:[backdrop-filter:saturate(180%)_blur(20px)]">
        <SearchField initial={query} onSearch={(q) => setSearch(q)} />
      </div>
      {missing && !anyAddon ? (
        <NeedsExtension what="and search YouTube Music" />
      ) : query ? (
        <Results query={query} />
      ) : (
        <Landing />
      )}
    </>
  );
}
