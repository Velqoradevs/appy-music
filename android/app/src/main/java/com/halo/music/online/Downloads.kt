package com.halo.music.online

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.halo.music.HaloApp
import com.halo.music.MainActivity
import com.halo.music.R
import com.halo.music.library.Artwork
import com.halo.music.library.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What is on its way: the songs still [waiting], the one [now] arriving, how many are [done] of this run, and what went wrong last. */
data class Fetching(val waiting: List<Song> = emptyList(), val now: Song? = null, val done: Int = 0, val failed: Int = 0, val trouble: String? = null) {
    val busy get() = now != null || waiting.isNotEmpty()
    val total get() = done + failed + waiting.size + if (now != null) 1 else 0
}

/**
 * Keeps songs on the phone for when there is no internet: the sound, the cover, and the song's place in the
 * library. One after another, on beyond the page that asked for them, and picked up again after a restart.
 */
class Downloads(private val context: Context, private val youtube: YouTubeMusic) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val pending = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    private val store get() = HaloApp.get().store

    private val _kept = MutableStateFlow<Set<Long>>(emptySet())
    /** The online songs that are on the phone, by id. */
    val kept: StateFlow<Set<Long>> = _kept
    private val _state = MutableStateFlow(Fetching())
    val state: StateFlow<Fetching> = _state
    private var work: Job? = null

    /** Sees what is there already, and carries on with what was not finished. */
    fun start() = scope.launch {
        val online = store.data.value.online
        _kept.update { withContext(Dispatchers.IO) { online.filter(youtube::isKept).mapTo(HashSet()) { it.id } } + it }
        val left = pending.getStringSet("ids", null).orEmpty()
        if (left.isNotEmpty()) add(online.filter { it.id.toString() in left }, quiet = true)
    }

    /** Whether [song] plays with no internet. A song that was always on the phone does. */
    fun has(song: Song) = song.remoteId == null || song.id in _kept.value

    fun add(songs: List<Song>, quiet: Boolean = false) {
        val ahead = _state.value.let { it.waiting + listOfNotNull(it.now) }.mapTo(HashSet()) { it.id }
        val fresh = songs.distinctBy { it.id }.filter { !has(it) && it.id !in ahead }
        if (fresh.isEmpty()) return
        // In the library first: a song nobody has played yet must still be found under Downloads.
        store.remember(fresh)
        _state.update { (if (it.busy) it else Fetching()).copy(waiting = it.waiting + fresh, trouble = null) }
        save()
        if (work?.isActive != true) work = scope.launch { run() }
        // Android only lets an app that is open start this; a quiet pick-up goes on without the notice.
        if (!quiet) runCatching { context.startForegroundService(Intent(context, DownloadService::class.java)) }.onFailure { Log.w(TAG, "No notice: ${it.message}") }
    }

    private suspend fun run() {
        while (true) {
            val song = _state.value.waiting.firstOrNull() ?: break
            _state.update { it.copy(waiting = it.waiting.drop(1), now = song) }
            var tries = 0
            while (true) try {
                youtube.keep(song)
                withContext(Dispatchers.IO) { HaloApp.get().artwork.keep(song) }
                scope.launch { try { com.halo.music.ui.LyricsFinder.prepare(song, store.data.value.settings) } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w(TAG, "No lyrics kept for ${song.title}", e) } }
                _kept.update { it + song.id }
                _state.update { it.copy(now = null, done = it.done + 1) }
                break
            } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                // Whatever went wrong: what is waiting is picked up at the next start, so a crash here would come back every time.
                Log.w(TAG, "Could not keep ${song.title}", e)
                // No network, or not the right one, stops every song alike. They stay in line for next time.
                if (e is NeedsWifi || !youtube.connected()) {
                    _state.update { it.copy(now = null, waiting = listOf(song) + it.waiting, trouble = if (e is NeedsWifi) "Waiting for Wi-Fi" else "Waiting for the internet") }
                    delay(8_000)
                    _state.update { it.copy(waiting = it.waiting.drop(1), now = song) }
                } else if (++tries >= 2) {
                    _state.update { it.copy(now = null, failed = it.failed + 1, trouble = "${song.title} could not be downloaded") }
                    break
                }
            }
            save()
        }
    }

    /** Stops what is on its way. What has arrived stays. */
    fun stop() {
        work?.cancel()
        _state.value = Fetching()
        save()
    }

    fun remove(songs: List<Song>) {
        songs.filter { it.remoteId != null }.forEach { youtube.forget(it); HaloApp.get().artwork.forget(it) }
        val gone = songs.mapTo(HashSet()) { it.id }
        _state.update { it.copy(waiting = it.waiting.filter { s -> s.id !in gone }) }
        _kept.update { it - gone }
        save()
    }

    private fun save() = _state.value.let { s -> pending.edit().putStringSet("ids", (s.waiting + listOfNotNull(s.now)).mapTo(HashSet()) { it.id.toString() }).apply() }

    private companion object { const val TAG = "Downloads" }
}

/** Keeps the app alive while songs arrive, and says how far it is. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val downloads = HaloApp.get().downloads
        if (intent?.action == STOP) downloads.stop()
        val notes = getSystemService(NotificationManager::class.java)
        notes.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        val first = note(downloads.state.value)
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, first)
        if (watching?.isActive != true) watching = scope.launch {
            downloads.state.collect { if (it.busy) notes.notify(ID, note(it)) else { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() } }
        }
        return START_NOT_STICKY
    }

    private var watching: Job? = null

    private fun note(state: Fetching): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, DownloadService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_note)
            .setContentTitle("Downloading ${(state.done + state.failed + 1).coerceAtMost(state.total.coerceAtLeast(1))} of ${state.total.coerceAtLeast(1)}")
            .setContentText(state.now?.title ?: state.trouble).setProgress(state.total, state.done + state.failed, state.total <= 1)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Stop", stop).build()).build()
    }

    /** Android allows this kind of work for some hours a day. The rest goes on while the app is open. */
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private companion object { const val CHANNEL = "downloads"; const val ID = 41; const val STOP = "stop" }
}
