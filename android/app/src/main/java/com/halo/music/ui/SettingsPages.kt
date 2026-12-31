package com.halo.music.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.halo.music.HaloApp
import com.halo.music.library.GlassLook
import com.halo.music.player.Dac
import com.music.bitchord.playback.audio.bitperfect.BitPerfectOutput
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The places Settings is divided into. Each is a page of its own, made only when it is opened. */
enum class Part(val title: String) { PLAYBACK("Playback"), DAC("DAC and Output"), LYRICS("Lyrics"), LOOK("Appearance"), PLAYER("Now Playing"), ICON("App Icon"), PERFORMANCE("Performance"), MUSIC("Music"), STORAGE("Data and Storage"), UPDATES("Updates and About") }

/** One card of a page, as its own row of the list, so a page is built as it is scrolled and not all at once. */
private fun LazyListScope.part(key: String, content: @Composable () -> Unit) = item(key) { Column(Modifier.padding(horizontal = 16.dp)) { content() } }

@Composable
private fun Place(icon: ImageVector, title: String, value: String = "", onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().press(onClick = onClick).padding(horizontal = 14.dp).height(50.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Box(Modifier.size(30.dp).clip(Round(9.dp)).background(palette.text.copy(alpha = 0.09f)), Alignment.Center) { Glyph(icon, 17.dp, palette.accent) }
        Label(title, modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) Label(value, Type.Callout, palette.dim)
        Glyph(Icons.Chevron, 14.dp, palette.dim)
    }
}

@Composable
fun SettingsPage(data: PageData) {
    val nav = data.nav
    val s = data.chosen
    InnerPage("Settings", data) {
        part("you") {
            Group("YOUR APP") {
                Place(Icons.Person, "Accounts") { nav.open(Route.AccountsPage) }
                Place(Icons.Library, "Music Sources") { nav.open(Route.SourcesPage) }
                Place(Icons.Star, "Replay") { nav.open(Route.ReplayPage) }
            }
        }
        part("sound") {
            Group("LISTENING") {
                Place(Icons.Automix, "Playback", if (s.automix) "Automix" else "") { nav.open(Route.SettingsPart(Part.PLAYBACK)) }
                Place(Icons.Genre, "Sound and Equaliser") { nav.open(Route.SoundPage) }
                Place(Icons.VolumeHigh, "DAC and Output", if (Dac.use(s, Dac.attached.collectAsState().value).way == 0) "Off" else "On") { nav.open(Route.SettingsPart(Part.DAC)) }
                Place(Icons.Lyrics, "Lyrics") { nav.open(Route.SettingsPart(Part.LYRICS)) }
                Place(Icons.Moon, "Sleep Timer") { nav.sheet = Sheet.SleepTimer }
            }
        }
        part("look") {
            Group("LOOK AND FEEL") {
                Place(Icons.New, "Appearance") { nav.open(Route.SettingsPart(Part.LOOK)) }
                Place(Icons.Play, "Now Playing") { nav.open(Route.SettingsPart(Part.PLAYER)) }
                // A television shows the app's banner, which there is one of.
                if (!LocalRemote.current) Place(Icons.Note, "App Icon") { nav.open(Route.SettingsPart(Part.ICON)) }
                Place(Icons.Forward, "Performance") { nav.open(Route.SettingsPart(Part.PERFORMANCE)) }
            }
        }
        part("data") {
            Group("MUSIC AND DATA") {
                Place(Icons.Album, "Music", if (s.localOnly) "Local only" else "") { nav.open(Route.SettingsPart(Part.MUSIC)) }
                Place(Icons.Playlist, "Data and Storage") { nav.open(Route.SettingsPart(Part.STORAGE)) }
                Place(Icons.Repeat, "Backup and Proxy") { nav.open(Route.ConnectionPage) }
                Place(Icons.Check, "Updates and About", com.halo.music.BuildConfig.VERSION_NAME) { nav.open(Route.SettingsPart(Part.UPDATES)) }
            }
        }
    }
}

@Composable
fun SettingsPartPage(part: Part, data: PageData) = when (part) {
    Part.PLAYBACK -> PlaybackPart(data)
    Part.DAC -> DacPart(data)
    Part.LYRICS -> LyricsPart(data)
    Part.LOOK -> LookPart(data)
    Part.PLAYER -> PlayerPart(data)
    Part.ICON -> IconPart(data)
    Part.PERFORMANCE -> PerformancePart(data)
    Part.MUSIC -> MusicPart(data)
    Part.STORAGE -> StoragePart(data)
    Part.UPDATES -> UpdatesPart(data)
}

@Composable
private fun PlaybackPart(data: PageData) {
    val s = data.chosen
    val store = HaloApp.get().store
    val analyzer = HaloApp.get().analyzer
    val version by analyzer.version.collectAsState()
    val busy by analyzer.busyWith.collectAsState()
    // Counting looks at a file for every song, so it is done away from the screen.
    val measured by produceState(0, version, data.catalog) { value = withContext(kotlinx.coroutines.Dispatchers.IO) { data.catalog.songs.count(analyzer::isMeasured) } }
    InnerPage("Playback", data) {
        part("automix") {
            Group("AUTOMIX") {
                Toggle("Automix", "Reads tempo, key and vocals on the phone, then mixes one song into the next like a DJ.", s.automix) { v -> store.settings { it.copy(automix = v) } }
                Choice("Mix Length", listOf(0 to "Auto", 8 to "8 bars", 16 to "16 bars"), s.phraseBars) { v -> store.settings { it.copy(phraseBars = v) } }
                Choice(if (s.automix) "Fallback Crossfade" else "Crossfade", listOf(0 to "Off", 3 to "3 s", 6 to "6 s", 9 to "9 s", 12 to "12 s"), s.crossfadeSeconds) { v -> store.settings { it.copy(crossfadeSeconds = v) } }
                Toggle("Music only", "Hide video results and stop Canvas videos.", s.musicOnly) { v -> store.settings { it.copy(musicOnly = v) } }
                Toggle("Autoplay", "Keep going with similar songs when the queue ends.", s.autoplay) { v -> store.settings { it.copy(autoplay = v) } }
            }
        }
        part("analysis") {
            Group("ANALYSIS") {
                Line("$measured of ${count(data.catalog.songs.size, "song")} measured", if (busy != null) "Listening to ${data.catalog.byId[busy?.toLongOrNull()]?.title ?: "a song"}…" else "Songs are measured as they come up in the queue. Measuring them all takes a while, so leave the phone charging.")
                if (measured < data.catalog.songs.size) Action("Measure Everything Now") { analyzer.measureAll(data.catalog.songs) }
                if (busy != null) Action("Stop Measuring") { analyzer.stopMeasuringAll() }
            }
        }
    }
}

@Composable
private fun DacPart(data: PageData) {
    val s = data.chosen
    val status by BitPerfectOutput.status.collectAsState()
    val ready by BitPerfectOutput.ready.collectAsState()
    val attached by Dac.attached.collectAsState()
    val level by Dac.level.collectAsState()
    var open by remember { mutableStateOf<String?>(null) }
    InnerPage("DAC and Output", data) {
        part("now") {
            Group("RIGHT NOW") {
                Line(if (status.active) "Bit-perfect" else "Standard output", Dac.said(status, ready, Dac.use(s, attached).way))
                level?.let { Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(9.dp)) { Label("DAC Volume"); GlassSlider(it, "DAC Volume", Modifier.fillMaxWidth(), onChange = Dac::setLevel) } }
            }
        }
        part("mine") {
            Group("MY DACS") {
                val new = attached?.takeIf { on -> s.dacs.none { it.key == on.key } }
                if (new != null) {
                    Line(new.name, "Connected. Add it, and Appy Music uses it by itself each time you plug it in. Turn the DAC or amplifier down before the first song.")
                    Action("Add This DAC") { Dac.add(new); open = new.key }
                } else if (s.dacs.isEmpty()) Line("Add a DAC", "Plug a USB DAC into the phone and it shows up here, ready to add with its own settings.")
                s.dacs.forEach { dac ->
                    Row(Modifier.fillMaxWidth().press { open = if (open == dac.key) null else dac.key }.padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                            Label(dac.name)
                            Label((if (attached?.key == dac.key) "Connected" else "Not connected") + "  ·  " + Dac.way(dac.way).title, Type.Caption, palette.dim, lines = 2)
                        }
                        Label(if (open == dac.key) "Done" else "Edit", Type.Caption, palette.accent)
                    }
                    if (open == dac.key) {
                        var name by remember(dac.key) { mutableStateOf(dac.name) }
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Input(name, "Name", keyboard = androidx.compose.ui.text.input.KeyboardType.Text) { typed -> name = typed; if (typed.isNotBlank()) Dac.update(dac.key) { it.copy(name = typed.trim()) } }
                        }
                        Choice("Driver", listOf(1 to "Direct", 3 to "Android 14", 0 to "Off").filter { Dac.way(it.first).offered }, dac.way) { v -> Dac.update(dac.key) { it.copy(way = v) } }
                        if (dac.way != 0) Toggle("Convert for a Limited DAC", "A song at a rate this DAC does not have is converted to its best one.", dac.convert) { v -> Dac.update(dac.key) { it.copy(convert = v) } }
                        if (dac.way == 1) Toggle("Allow Without a Volume Control", "If this DAC's volume cannot be set, it plays at full level. This can be dangerously loud with sensitive headphones.", dac.fixed) { v -> Dac.update(dac.key) { it.copy(fixed = v) } }
                        Action("Remove This DAC") { open = null; Dac.remove(dac.key) }
                    }
                }
            }
        }
        part("prefer") {
            Group("ANDROID'S OUTPUT") {
                Toggle("Prefer a USB DAC", "Standard sound also goes to a USB DAC when one is connected, with Automix and the equaliser still working.", s.preferUsb) { v -> edit { it.copy(preferUsb = v) } }
            }
        }
        part("way") {
            Group("ANY OTHER DAC") {
                Dac.WAYS.filter { it.offered }.forEach { way ->
                    Row(Modifier.fillMaxWidth().press { edit { it.copy(dac = way.value) } }.padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { Label(way.title); Label(way.about, Type.Caption, palette.dim, lines = 5) }
                        Box(Modifier.size(20.dp)) { if (s.dac == way.value) Glyph(Icons.Check, 20.dp, palette.accent) }
                    }
                }
            }
        }
        if (s.dac != 0) part("more") {
            Group("OPTIONS") {
                Toggle("Convert for a Limited DAC", "A song at a rate the DAC does not have is converted to its best one. Off, that song plays through Android.", s.dacConvert) { v -> edit { it.copy(dacConvert = v) } }
                if (s.dac == 1) Toggle("Allow DACs Without a Volume Control", "They play at full level, and only the DAC's own knob turns them down. This can be dangerously loud with sensitive headphones.", s.dacFixed) { v -> edit { it.copy(dacFixed = v) } }
            }
        }
        part("note") { Label("While a DAC plays a song untouched, Automix, crossfade, the equaliser, speed, pitch, karaoke and even loudness are left out, and songs follow each other as they are.", Type.Caption, palette.dim, Modifier.padding(16.dp), lines = 5) }
    }
}

@Composable
private fun LyricsPart(data: PageData) {
    val s = data.chosen
    val store = HaloApp.get().store
    InnerPage("Lyrics", data) {
        part("lyrics") {
            Group("LYRICS") {
                Knob("Size", s.lyricSize, 0.6f..1.5f) { v -> edit { it.copy(lyricSize = v) } }
                Toggle("Word by Word", "Waits a moment longer for a source that times every word.", s.wordLyrics) { v -> edit { it.copy(wordLyrics = v) } }
                Knob("Timing   %+.1f s".format(s.lyricsOffsetMs / 1000f), s.lyricsOffsetMs.toFloat(), -3000f..3000f) { v -> edit { it.copy(lyricsOffsetMs = Math.round(v / 100) * 100) } }
                com.music.bitchord.data.lyrics.LyricsSource.offered.filterNot { it.name.startsWith("YOUTUBE") }.forEach { source ->
                    Toggle(source.label, source.detail, source.name !in s.lyricsOff) { on -> edit { it.copy(lyricsOff = if (on) it.lyricsOff - source.name else it.lyricsOff + source.name) } }
                }
            }
        }
    }
}

@Composable
private fun LookPart(data: PageData) {
    val s = data.chosen
    val store = HaloApp.get().store
    InnerPage("Appearance", data) {
        part("glass") {
            Group("LIQUID GLASS") {
                Toggle("Use Liquid Glass", "Off, every bar, button and menu is solid, which is easier on slower phones.", s.glassMode != 2) { on ->
                    store.settings { it.withGlass(on) }
                }
                if (s.glassMode != 2) {
                    Toggle("Smooth Glass", "The same liquid glass, moving to a quicker version only when a phone cannot keep up. Off, it is always the original, whatever it costs.", !s.keepGlass) { on -> store.settings { it.copy(keepGlass = !on, glassMode = if (on) it.glassMode else 0) } }
                    if (!LocalRemote.current && (s.dock == 0 || s.dock == 4)) Toggle("Glass on Hold and Slide", "Hold the tab bar and slide along it, and its bubble becomes liquid glass under your finger. A tap only moves it across.", s.tabLens) { on -> store.settings { it.copy(tabLens = on) } }
                }
                Toggle("Auto Optimise", "Lightens other effects by itself while frames are being dropped, so scrolling stays smooth. The glass stays.", s.autoOptimise) { on -> store.settings { it.copy(autoOptimise = on) } }
                Row(Modifier.fillMaxWidth().clickable(null, null) { data.nav.open(Route.GlassPage) }.padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                        Label("Glass Look")
                        Label("Eight looks, and a slider for everything in them.", Type.Caption, palette.dim)
                    }
                    Label(GlassLook.PRESETS.firstOrNull { it.second == s.glass }?.first ?: "Custom", Type.Callout, palette.dim)
                    Glyph(Icons.Chevron, 14.dp, palette.dim)
                }
            }
        }
        part("colour") {
            Group("COLOUR") {
                Choice("Theme", listOf(0 to "System", 1 to "Light", 2 to "Dark"), s.theme) { v -> edit { it.copy(theme = v) } }
                Toggle("Accent From Cover", "Buttons and highlights take the colour of the song that is playing.", s.coverAccent) { v -> edit { it.copy(coverAccent = v) } }
                ColorEditor(data)
            }
        }
        part("layout") {
            Group("LAYOUT") {
                val remote = LocalRemote.current
                if (!remote) Choice("Tab Bar", listOf(0 to "Glass", 4 to "Original", 1 to "Normal", 3 to "Pill", 2 to "Frosted"), s.dock) { v -> edit { it.copy(dock = v) } }
                Choice("Open On", Tab.entries.map { it.ordinal to it.name.lowercase().replaceFirstChar(Char::uppercase) }, s.startTab) { v -> edit { it.copy(startTab = v) } }
                Choice("Album Grid", if (remote) listOf(2 to "4 across", 3 to "5 across") else listOf(2 to "2 across", 3 to "3 across"), s.gridColumns) { v -> edit { it.copy(gridColumns = v) } }
                if (!remote) Toggle("Tab Names", "Shows names under the tab bar icons.", s.tabLabels) { v -> edit { it.copy(tabLabels = v) } }
            }
        }
    }
}

@Composable
private fun PlayerPart(data: PageData) {
    val s = data.chosen
    val store = HaloApp.get().store
    InnerPage("Now Playing", data) {
        part("player") {
            Group("NOW PLAYING") {
                Choice("Background", listOf(0 to "Fluid", 4 to "Mesh", 1 to "Blur", 2 to "Colour", 3 to "Black"), s.backdrop) { v -> edit { it.copy(backdrop = v) } }
                Choice("Cover", listOf(2 to "Full", 0 to "Square", 1 to "Record"), if (s.coverShape == 0 && s.fullCover) 2 else s.coverShape) { v -> edit { it.copy(coverShape = if (v == 1) 1 else 0, fullCover = v == 2) } }
                Knob("Cover Corners", s.coverCorner, 0f..60f) { v -> edit { it.copy(coverCorner = v) } }
                Choice("Cover Change in a Mix", listOf(0 to "Oil Lens", 1 to "Dissolve", 2 to "Slide", 3 to "Flip"), s.mixCover) { v -> edit { it.copy(mixCover = v) } }
                Knob("Canvas Blur", s.canvasBlur, 0f..1.5f) { v -> edit { it.copy(canvasBlur = v) } }
                if (!LocalRemote.current) Toggle("Hide Volume Bar", "Leaves more room for the cover.", s.hideVolume) { v -> edit { it.copy(hideVolume = v) } }
                Toggle("Keep Screen On", "While the player is open.", s.keepAwake) { v -> edit { it.copy(keepAwake = v) } }
                Choice("Ambient Mode", listOf(0 to "Menu", 1 to "1 min", 2 to "2 min", 5 to "5 min", 10 to "10 min"), s.ambientAfter) { v -> edit { it.copy(ambientAfter = v) } }
                Label("A dim clock with the cover, the sound moving around it and the lyrics, for a phone on its stand or a TV. Ambient Motion, under Heavy Effects, keeps it still. It comes up from the song's menu, or by itself once the open player has been left alone.", Type.Caption, palette.dim, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), lines = 5)
            }
        }
    }
}

@Composable
private fun IconPart(data: PageData) {
    val s = data.chosen
    val store = HaloApp.get().store
    val context = LocalContext.current
    var icon by remember { mutableStateOf(AppIcon.current(context)) }
    InnerPage("App Icon", data) {
        part("icon") {
            Group("APP ICON") {
                Column(Modifier.padding(14.dp), Arrangement.spacedBy(14.dp)) {
                    AppIcon.entries.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            row.forEach { choice ->
                                Column(Modifier.press { AppIcon.use(context, choice); icon = choice }, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                                    Box(Modifier.size(64.dp).clip(Round(17.dp)).background(if (icon == choice) palette.accent else palette.line).padding(if (icon == choice) 3.dp else 1.dp)) {
                                        IconArt(choice, Modifier.fillMaxSize().clip(Round(if (icon == choice) 14.dp else 16.dp)))
                                    }
                                    Label(choice.title, Type.Caption, if (icon == choice) palette.text else palette.dim)
                                }
                            }
                            repeat(4 - row.size) { Spacer(Modifier.size(64.dp)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PerformancePart(data: PageData) {
    val s = data.chosen
    val store = HaloApp.get().store
    val context = LocalContext.current
    InnerPage("Performance", data) {
        part("auto") {
            Group("AUTO OPTIMISE") {
                val level by HaloApp.get().performance.level.collectAsState()
                Toggle("Auto Optimise", "Watches for dropped frames and lightens other effects until scrolling is smooth. The liquid glass stays; only the slowest phones move it to a quicker version. Your choices below are kept.", s.autoOptimise) { v -> edit { it.copy(autoOptimise = v) } }
                if (s.autoOptimise) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Label("Right Now")
                    Label(com.halo.music.Performance.NAMES[level], Type.Callout, palette.dim)
                }
            }
        }
        part("screen") {
            Group("PERFORMANCE") {
                Choice("Automix Power", listOf(0 to "Efficient", 1 to "Balanced", 2 to "Fast"), s.automixPower) { v -> edit { it.copy(automixPower = v) } }
                Toggle("Stay Cool", "Keeps the phone from heating up. Measuring songs for Automix takes rests, and if the phone gets warm, moving effects stop and the measuring waits.", s.stayCool) { v -> edit { it.copy(stayCool = v) } }
                val rates = remember { (context as? android.app.Activity)?.let { com.halo.music.screenModes(it) }.orEmpty().map { Math.round(it.refreshRate) }.distinct().sorted() }
                val top = rates.lastOrNull() ?: 60
                Choice("Frame Rate", listOf(0 to "Locked at 60", 1 to "Faster"), if (s.lock60) 0 else 1) { v -> edit { it.copy(lock60 = v == 0) } }
                if (!s.lock60) Toggle("High Refresh Rate", if (top > 60) "Up to $top Hz on this screen. Android may lower it when the phone is hot or low on battery." else "This phone's screen runs at $top Hz, so there is nothing faster to ask for.", s.highRefresh) { v -> edit { it.copy(highRefresh = v) } }
                if (!s.lock60 && s.highRefresh && rates.size > 1) Choice("Refresh Rate", rates.takeLast(4).map { it to "$it Hz" }, if (s.refreshRate in rates) s.refreshRate else top) { v -> edit { it.copy(refreshRate = v) } }
                Row(Modifier.fillMaxWidth().press {
                    runCatching { context.browse(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))) }
                }.padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                        Label("Battery Settings")
                        Label("If music stops in the background, open Battery there and choose Unrestricted.", Type.Caption, palette.dim, lines = 3)
                    }
                    Glyph(Icons.Chevron, 14.dp, palette.dim)
                }
            }
        }
        part("heavy") {
            Group("HEAVY EFFECTS") {
                Toggle("All Effects", "Everything below at once. Off is the lightest the app gets, for slower phones.", s.allEffects) { v -> edit { it.withEffects(v) } }
                Toggle("Liquid Glass", "Off, bars, buttons and menus are solid.", s.glassMode != 2) { v -> edit { it.withGlass(v) } }
                if (s.glassMode != 2) Choice("Glass Detail", listOf(0 to "Full", 3 to "Optimised", 1 to "Light"), s.glassMode) { v -> edit { it.copy(glassMode = v) } }
                Toggle("Soft Edges", "Pages blur as they slide under the title, the tab bar and menus.", s.blurEdges) { v -> edit { it.copy(blurEdges = v) } }
                Toggle("Scroll Motion", "Titles, covers and rows shrink, fade and go soft as you scroll past them.", s.scrollMotion) { v -> edit { it.copy(scrollMotion = v) } }
                Toggle("Animations", "Pages slide and cards rise into place.", !s.reduceMotion) { v -> edit { it.copy(reduceMotion = !v) } }
                Toggle("Moving Background", "The colours behind the player drift.", s.movingBackdrop) { v -> edit { it.copy(movingBackdrop = v) } }
                Toggle("Beat Pulse", "The cover moves with the beat Automix found.", s.beatPulse) { v -> edit { it.copy(beatPulse = v) } }
                Toggle("Ambient Motion", "In Ambient Mode the sound runs around the cover, the cover moves with the beat and the words light up as they are sung.", s.ambientMotion) { v -> edit { it.copy(ambientMotion = v) } }
                Toggle("Mix Colours", "The next song's colours spread through the page during a mix.", s.mixAmbient) { v -> edit { it.copy(mixAmbient = v) } }
                Toggle("Lyrics Word Fill", "Each word lights up as it is sung.", s.lyricMotion) { v -> edit { it.copy(lyricMotion = v) } }
                Toggle("Lyrics Soft Focus", "Blurs the lines around the one being sung.", s.lyricBlur) { v -> edit { it.copy(lyricBlur = v) } }
                Toggle("Scrolling Titles", "Long titles glide past instead of being cut short.", s.marquee) { v -> edit { it.copy(marquee = v) } }
                Toggle("Canvas Videos", "Looping videos behind the player, for the songs that have one.", s.onlineCanvas) { v -> edit { it.copy(onlineCanvas = v) } }
                Toggle("Full-Size Covers", "Off, artwork is about half the size and uses less memory.", !s.smallCovers) { v -> edit { it.copy(smallCovers = !v) } }
            }
        }
    }
}

@Composable
private fun MusicPart(data: PageData) {
    val s = data.chosen
    val store = HaloApp.get().store
    InnerPage("Music", data) {
        part("music") {
            Group("MUSIC") {
                Toggle("Local Music Only", "Plays just the songs on this phone, and the app contacts nothing. Off, YouTube Music fills Home, New, Radio and Search, and lyrics sources are sent the title, artist and length.", s.localOnly) { v -> store.settings { it.copy(online = !v) } }
                Toggle("Automatic Canvas", "Looping videos from a community list, for the songs it covers.", s.onlineCanvas) { v -> store.settings { it.copy(onlineCanvas = v) } }
                Toggle("Hide Call Recordings", "Keeps calls and voice notes that recorder apps saved out of your library.", s.hideRecordings) { v -> edit { it.copy(hideRecordings = v) } }
            }
        }
    }
}

@Composable
private fun StoragePart(data: PageData) {
    val s = data.chosen
    val store = HaloApp.get().store
    InnerPage("Data and Storage", data) {
        part("storage") {
            Group("DATA AND STORAGE") {
                Toggle("Download on Wi-Fi Only", "Saves mobile data. Playing a song still uses whichever connection you have.", s.downloadOnWifiOnly) { v -> store.settings { it.copy(downloadOnWifiOnly = v) } }
                Toggle("Canvas on Mobile Data", "Looping videos use far more data than the song does.", s.canvasOnMobile) { v -> store.settings { it.copy(canvasOnMobile = v) } }
                Choice("Keep Streamed Songs Up To", listOf(200 to "200 MB", 500 to "500 MB", 800 to "800 MB", 2000 to "2 GB"), s.cacheMb) { v -> store.settings { it.copy(cacheMb = v) } }
                var kept by remember { mutableStateOf("") }
                androidx.compose.runtime.LaunchedEffect(Unit) { kept = "${withContext(kotlinx.coroutines.Dispatchers.IO) { HaloApp.get().youtube.cachedBytes() } shr 20} MB" }
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                Row(Modifier.fillMaxWidth().clickable(null, null) {
                    scope.launch {
                        val app = HaloApp.get()
                        val queue = app.player.now.value.queue.map { it.song }
                        withContext(kotlinx.coroutines.Dispatchers.IO) { app.youtube.clearCache(queue); app.artwork.clear() }
                        kept = "Cleared"
                    }
                }.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                        Label("Clear Streamed Songs and Covers")
                        Label("Your downloads and the queue stay.", Type.Caption, palette.dim)
                    }
                    Label(kept, Type.Callout, palette.dim)
                }
            }
        }
    }
}

@Composable
private fun UpdatesPart(data: PageData) {
    val s = data.chosen
    val store = HaloApp.get().store
    InnerPage("Updates and About", data) {
        part("updates") {
            Group("UPDATES") {
                val updates = HaloApp.get().updates
                val update by updates.state.collectAsState()
                Toggle("Tell Me About Updates", "Asks Appy Music's page on GitHub twice a day at most whether there is a newer version. Not while Local Music Only is on.", s.updateCheck) { v -> store.settings { it.copy(updateCheck = v) } }
                Action(when (update) { com.halo.music.online.Updates.State.Looking -> "Looking…"; com.halo.music.online.Updates.State.Latest -> "You Have the Newest Version"; else -> "Check for Updates Now" }) { updates.check() }
            }
        }
        part("card") {
            UpdateCard(Modifier.padding(top = 12.dp), asked = true)
        }
        part("about") {
            Group("ABOUT") {
                Line("Appy Music ${com.halo.music.BuildConfig.VERSION_NAME}", "Your files, playlists and history stay on this phone. YouTube Music access is unofficial and may stop working when YouTube changes something.")
            }
        }
    }
}
