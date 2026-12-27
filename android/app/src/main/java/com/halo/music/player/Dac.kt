package com.halo.music.player

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.halo.music.HaloApp
import com.halo.music.library.SavedDac
import com.halo.music.library.Settings
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.BitPerfectMode
import com.music.bitchord.playback.audio.bitperfect.BitPerfectOutput
import com.music.bitchord.playback.audio.bitperfect.DacVolume
import com.music.bitchord.playback.audio.bitperfect.usb.UsbDirectDevices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The listener's DAC settings, handed to the drivers, and what the drivers say back in words. */
object Dac {
    class Way(val value: Int, val mode: BitPerfectMode, val title: String, val about: String, val offered: Boolean = true)

    val WAYS = listOf(
        Way(0, BitPerfectMode.OFF, "Off", "Sound goes through Android's mixer, with Automix, the equaliser and everything else."),
        Way(1, BitPerfectMode.USB_DIRECT, "USB DAC, Direct Driver", "Appy Music drives the DAC itself, on any Android version, and sets the volume on the DAC. Asks for USB permission. Can be much louder than usual."),
        Way(3, BitPerfectMode.USB_ANDROID, "USB DAC, Android 14", "Android opens the DAC at each song's own rate and depth, without mixing or resampling.", Build.VERSION.SDK_INT >= 34),
        Way(2, BitPerfectMode.DAP_EXCLUSIVE, "Phone's Own DAC", "For music players and phones with a good headphone socket. Opens it for this app alone, at each song's own rate. Not every device allows it.", Build.VERSION.SDK_INT >= 27),
    )
    fun way(value: Int) = WAYS.firstOrNull { it.value == value } ?: WAYS[0]

    /** A USB DAC that is plugged in now. The key names the model, so it needs no permission to read. */
    data class Attached(val key: String, val name: String)

    private val _attached = MutableStateFlow<Attached?>(null)
    val attached: StateFlow<Attached?> = _attached

    /** The DAC's own volume, 0 to 1, while the app drives it; null when the phone's volume counts. */
    val level: StateFlow<Float?> get() = DacVolume.level
    const val STEPS = DacVolume.STEPS
    fun setLevel(to: Float) = DacVolume.set(to)
    fun step(by: Int) = DacVolume.step(by)

    /** What holds for the DAC that is connected: its own choices when it was added, the general ones otherwise. */
    internal data class Use(val way: Int, val convert: Boolean, val fixed: Boolean)
    internal fun use(settings: Settings, attached: Attached?): Use =
        settings.dacs.firstOrNull { it.key == attached?.key }?.let { Use(it.way, it.convert, it.fixed) }
            ?: Use(settings.dac, settings.dacConvert, settings.dacFixed)

    fun add(dac: Attached) = change { list -> if (list.any { it.key == dac.key }) list else list + SavedDac(dac.key, dac.name) }
    fun remove(key: String) = change { list -> list.filterNot { it.key == key } }
    fun update(key: String, how: (SavedDac) -> SavedDac) = change { list -> list.map { if (it.key == key) how(it) else it } }
    private fun change(how: (List<SavedDac>) -> List<SavedDac>) = HaloApp.get().store.settings { it.copy(dacs = how(it.dacs)) }

    private var reopening: Job? = null

    fun start(app: HaloApp, scope: CoroutineScope) {
        fun current() = use(app.store.data.value.settings, _attached.value)
        fun apply(use: Use) {
            AppSettings.bitPerfectMode.value = way(use.way).mode
            AppSettings.convertForLimitedDac.value = use.convert
            AppSettings.usbAllowFixedVolume.value = use.fixed
        }
        // Plugging in moves several things at once; the song is opened again once, after they settle.
        fun reopen() { reopening?.cancel(); reopening = scope.launch { delay(200); app.player.reopen() } }
        fun look() { _attached.value = find(app) }

        look()
        apply(current())
        UsbDirectDevices.init(app)
        // Also told when the listener allows the DAC, which no other signal covers.
        UsbDirectDevices.onChanged = {
            val before = _attached.value
            look()
            // Pulled out: stop, rather than go on through the speaker.
            if (before != null && _attached.value == null && use(app.store.data.value.settings, before).way in USB_WAYS) app.player.pause()
            apply(current())
            BitPerfectOutput.refreshReady(app)
            if (BitPerfectOutput.ready.value && !BitPerfectOutput.status.value.active) { ask(app); reopen() }
        }
        BitPerfectOutput.watch(app)
        scope.launch {
            combine(app.store.data, _attached) { data, dac -> use(data.settings, dac) }.distinctUntilChanged().drop(1).collect { use ->
                apply(use)
                BitPerfectOutput.refreshReady(app)
                ask(app)
                reopen()
            }
        }
        // A DAC plugged in or pulled out while a song is on: take it up, or go back to the phone.
        scope.launch { BitPerfectOutput.ready.drop(1).collect { ready -> if (ready) ask(app); if (ready != BitPerfectOutput.status.value.active) reopen() } }
        scope.launch { level.drop(1).collect { app.player.volumeMoved() } }

        // Android's own output, sent to the DAC even when the phone would rather use something else.
        val audio = app.getSystemService(AudioManager::class.java)
        fun route() = app.player.route(
            if (app.store.data.value.settings.preferUsb) audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type in USB_OUTPUTS } else null,
        )
        audio.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = route()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = route()
        }, Handler(Looper.getMainLooper()))
        scope.launch { app.store.data.map { it.settings.preferUsb }.distinctUntilChanged().collect { route() } }
    }

    private val USB_WAYS = setOf(1, 3)
    private val USB_OUTPUTS = setOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY)

    private fun find(context: Context): Attached? =
        UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice)?.let {
            Attached("%04x:%04x".format(it.vendorId, it.productId), it.productName?.trim()?.ifEmpty { null } ?: "USB DAC")
        }

    private fun ask(context: Context) { if (AppSettings.bitPerfectMode.value == BitPerfectMode.USB_DIRECT) UsbDirectDevices.requestPermission(context) }

    /** One line on what is happening, for the settings page. */
    internal fun said(status: BitPerfectOutput.Status, ready: Boolean, mode: Int): String = when {
        mode == 0 -> "Through Android's mixer"
        status.active -> listOfNotNull(status.deviceName, "${status.sampleRateHz / 1000f} kHz", "${status.outputBits}-bit", if (status.exact) "untouched" else "converted").joinToString("  ·  ")
        status.fallbackReason != null -> "Playing the usual way: " + when (status.fallbackReason) {
            "permission_denied" -> "USB permission was not given"
            "no_usb" -> "no USB DAC is connected"
            "android_version" -> "this Android version cannot do it"
            else -> "the DAC did not take this song's format"
        }
        ready -> "Ready. It starts with the next song."
        else -> "Waiting for a DAC to be connected"
    }
}
