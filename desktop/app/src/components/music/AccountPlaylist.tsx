import { useState } from 'react';
import { useNavigate } from 'react-router';
import { useQueryClient } from '@tanstack/react-query';
import { createPlaylist, changeAccountPlaylist } from '@/data/music/api';
import { usePlayer } from '@/state/player';

export function AccountPlaylist({ id, title }: { id?: string; title?: string }) {
  const [name, setName] = useState('');
  const [busy, setBusy] = useState(false);
  const [status, setStatus] = useState('');
  const [confirm, setConfirm] = useState(false);
  const navigate = useNavigate();
  const cache = useQueryClient();
  const current = usePlayer(s => s.nowPlaying?.videoId);
  const usable = current && /^[a-zA-Z0-9_-]{11}$/.test(current);
  const button = 'rounded-lg bg-quaternary px-4 py-2 hover:brightness-110 disabled:opacity-50';
  async function run(op: 'new' | 'delete' | 'add' | 'refresh') {
    if (busy) return;
    setBusy(true);
    setStatus('');
    try {
      if (op === 'new') {
        if (!name.trim()) return;
        const created = await createPlaylist(name.trim(), []);
        setName('');
        navigate('/playlist/' + encodeURIComponent(created));
      } else if (op === 'delete' && id && confirm) {
        await changeAccountPlaylist(id);
        navigate('/library/playlists');
      } else if (op === 'add' && id && current && usable) {
        await changeAccountPlaylist(id, current);
        setStatus('Added to your YouTube Music playlist.');
      }
      await cache.invalidateQueries({ queryKey: ['music','library'] });
      if (id) await cache.invalidateQueries({queryKey:['music','playlist',id]});
    } catch {
      setStatus('Could not update YouTube Music. Check your connection, sign-in and playlist ownership.');
    } finally { setBusy(false); setConfirm(false); }
  }
  return <section className="mx-(--body-gutter) my-4 space-y-2" aria-label="YouTube Music playlists">
    {!id ? <form className="flex flex-wrap gap-2" onSubmit={e => {e.preventDefault(); void run('new');}}>
      <input aria-label="Playlist name" className="rounded-lg bg-quaternary px-3" maxLength={100} value={name}
        onChange={e=>setName(e.target.value)} placeholder="Playlist name" />
      <button className={button} disabled={busy || !name.trim()}>Create private playlist</button>
      <button className={button} type="button" disabled={busy} onClick={()=>void run('refresh')}>Refresh</button>
    </form> : <div className="flex flex-wrap items-center gap-2">
      {confirm ? <>
        <span>Delete “{title}” from YouTube Music on all devices?</span>
        <button className={button} disabled={busy} onClick={()=>setConfirm(false)}>Cancel</button>
        <button className={button+' text-red-500'} disabled={busy} onClick={()=>void run('delete')}>Delete everywhere</button>
      </> : <>
        <button className={button} disabled={!usable || busy} onClick={()=>void run('add')}>Add current song</button>
        <button className={button} disabled={busy} onClick={()=>setConfirm(true)}>Delete playlist</button>
      </>}
    </div>}
    <p className="text-secondary text-sm" role="status">{busy ? 'Updating…' : status || 'Open YouTube Music playlists on your other devices using the same account. Local files stay on this device.'}</p>
  </section>;
}
