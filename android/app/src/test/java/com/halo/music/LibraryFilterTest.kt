package com.halo.music

import com.halo.music.library.Library
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LibraryFilterTest {
    @Test fun callsAndVoiceNotesStayOut() = listOf(
        "/storage/emulated/0/Recordings/Call/Mum_261226_101500.m4a", "/storage/emulated/0/Call/Mum_261226.m4a",
        "/storage/emulated/0/MIUI/sound_recorder/call_rec/Mum(0123)_20261226.mp3", "/storage/emulated/0/Music/Recordings/CallRecordings/Mum-2612261015.mp3",
        "/storage/emulated/0/Music/Call Recordings/Mum.mp3", "/storage/emulated/0/Download/Call recording Mum.m4a",
        "/storage/emulated/0/Download/+911234567890 (outgoing).m4a", "/storage/emulated/0/WhatsApp/Media/WhatsApp Voice Notes/202652/PTT-20261226-WA0001.opus",
    ).forEach { assertTrue(Library.isRecording(it), it) }

    @Test fun songsStayIn() = listOf(
        "/storage/emulated/0/Music/Blondie/Call Me.mp3", "/storage/emulated/0/Music/Carly Rae Jepsen - Call Me Maybe.mp3", "/storage/emulated/0/Music/Call to Arms.mp3",
        "/storage/emulated/0/Music/The Clash/London Calling.flac", "/storage/emulated/0/Music/Incoming - Song.mp3", "/storage/emulated/0/Download/1999.mp3",
        "/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio/AUD-20261226-WA0001.mp3",
    ).forEach { assertFalse(Library.isRecording(it), it) }
}
