package com.music.bitchord.data.settings

import kotlinx.coroutines.flow.MutableStateFlow

/** How sound reaches a DAC: through Android, by the app's own USB driver, by the phone's own DAC alone, or by Android 14's bit-perfect mixer. */
enum class BitPerfectMode { OFF, USB_DIRECT, DAP_EXCLUSIVE, USB_ANDROID }

/** The few settings the DAC drivers read. [com.halo.music.HaloApp] fills them from the listener's own. */
object AppSettings {
    val bitPerfectMode = MutableStateFlow(BitPerfectMode.OFF)
    val convertForLimitedDac = MutableStateFlow(true)
    val usbAllowFixedVolume = MutableStateFlow(false)
}
