import { AccountPlaylist } from '@/components/music/AccountPlaylist';
import { useCallback, useEffect, useMemo, useState } from 'react';
import type { InfiniteData } from '@tanstack/react-query';
import { useParams } from 'react-router';
import { AlbumActions, playlistShareUrl, useTrackListControls } from '@/components/music/AlbumActions';
import { DetailHeader } from '@/components/music/DetailHeader';
import { playList, shuffleList } from '@/components/music/play';
import { LoadError, LoadMoreError, NeedsExtension } from '@/components/music/States';
import { TrackList } from '@/components/music/TrackList';
import { drainPlaylist, playlistQuery, reorderChunks, usePlaylist, useYouTubeReady, type PlaylistChunk } from '@/data/music/queries';
import { moveInPlaylist } from '@/data/music/api';
import type { Track } from '@/data/music/types';
import { queryClient } from '@/lib/queryClient';
import { toast } from '@/state/toast';
import { useArtworkColor } from '@/lib/artworkColor';
import { usePageTint } from '@/lib/usePageTint';
import { PlaylistSkeleton } from '@/skeletons/PageSkeletons';
import { detailFooter } from './pageStyles';

/** A playlist (report §14): header, then the artwork track list, loading on as you scroll. */
export default function PlaylistPage() {
  const id = decodeURIComponent(useParams().id ?? '');
  const { missing } = useYouTubeReady();
  const playlist = usePlaylist(id);
  const header = playlist.data?.pages[0]?.header ?? null;
  usePageTint(useArtworkColor(header?.thumbnail));

  const tracks = useMemo(() => playlist.data?.pages.flatMap((page) => page.tracks) ?? [], [playlist.data?.pages]);
  const controls = useTrackListControls(tracks);

  const { hasNextPage, isFetchingNextPage, isFetchNextPageError, fetchNextPage } = playlist;
  const onNearEnd = useCallback(() => {
    if (hasNextPage && !isFetchingNextPage && !isFetchNextPageError) void fetchNextPage();
  }, [hasNextPage, isFetchingNextPage, isFetchNextPageError, fetchNextPage]);

  useEffect(() => {
    if (!id || !playlist.data?.pages.length || !hasNextPage || isFetchNextPageError) return;
    let active = true;
    void drainPlaylist(id, { shouldContinue: () => active });
    return () => {
      active = false;
    };
  }, [id, playlist.data?.pages.length, hasNextPage, isFetchNextPageError]);

  // The order a drag has just made, shown at once while YouTube Music takes it in.
  const [moved, setMoved] = useState<Track[] | null>(null);
  useEffect(() => setMoved(null), [tracks]);
  const sortable = !controls.normalizedQuery && controls.sortOrder === 'default' && !hasNextPage && tracks.length > 1 && tracks.every((t) => t.removal);
  const onMove = async (from: number, to: number) => {
    const next = [...(moved ?? tracks)];
    const [song] = next.splice(from, 1);
    next.splice(to, 0, song!);
    setMoved(next);
    try {
      await moveInPlaylist(id, song!.removal!.setVideoId, next[to + 1]?.removal?.setVideoId ?? null);
      queryClient.setQueryData<InfiniteData<PlaylistChunk, never>>(playlistQuery(id).queryKey as unknown as string[], (old) => reorderChunks(old, next));
    } catch {
      setMoved(null);
      toast('YouTube Music did not save the new order. Only the playlist’s owner can change it.');
    }
  };

  if (missing) return <NeedsExtension />;
  if (playlist.isError && !playlist.data) return <LoadError error={playlist.error} onRetry={() => void playlist.refetch()} />;
  if (!playlist.data || !header) return <PlaylistSkeleton />;

  const context = { source: { title: header.title, type: 'playlist' as const, id } };
  return (
    <>
      {/^(VL)?PL/.test(id) && (tracks.length === 0 || tracks.some(t=>t.removal)) && <AccountPlaylist key={id} id={id} title={header.title} />}
      <DetailHeader
        info={header}
        source={context.source}
        canPlay={controls.sortedTracks.length > 0}
        onPlay={() => playList(controls.sortedTracks, 0, context)}
        onShuffle={() => shuffleList(controls.sortedTracks, context)}
        rightActions={
          <AlbumActions
            albumId={id}
            albumTitle={header.title}
            tracks={controls.sortedTracks}
            context={context}
            sort={controls.sortOrder}
            onChangeSort={controls.setSortOrder}
            searchOpen={controls.searchOpen}
            searchQuery={controls.searchQuery}
            matchCount={controls.visibleTracks.length}
            totalCount={controls.sortedTracks.length}
            onOpenSearch={controls.openSearch}
            onSearchChange={controls.setSearchQuery}
            onCloseSearch={controls.closeSearch}
            kind="playlist"
            shareUrl={playlistShareUrl(id)}
          />
        }
      />
      {controls.visibleTracks.length > 0 || !controls.normalizedQuery ? (
        <TrackList
          tracks={sortable && moved ? moved : controls.visibleTracks}
          onMove={sortable ? (from, to) => void onMove(from, to) : undefined}
          variant="playlist"
          onNearEnd={onNearEnd}
          source={context.source}
          onPlayTrack={
            controls.normalizedQuery
              ? (track) => {
                  const index = controls.playableTracks.findIndex((candidate) => candidate.videoId === track.videoId);
                  playList(controls.playableTracks, Math.max(0, index), context);
                }
              : undefined
          }
        />
      ) : (
        <div className="mx-(--body-gutter) py-10 text-center type-body text-secondary">
          No songs matching “{controls.searchQuery.trim()}”
        </div>
      )}
      {isFetchingNextPage && <div className="flex justify-center py-5 type-callout text-secondary">Loading more songs…</div>}
      {playlist.isFetchNextPageError && <LoadMoreError onRetry={() => void fetchNextPage()} />}
      <footer className={detailFooter}>
        <p>{header.meta}</p>
      </footer>
    </>
  );
}
