# Appy Music

<p align="center"><img src="docs/banner.png" alt="Appy Music" width="100%"></p>

<p align="center">
  <b>A free, open source music player with Automix, which mixes your songs like a DJ.</b><br>
  Your own files, YouTube Music and your own FLAC, for Android, iPhone, Windows, macOS and Linux.
</p>

<p align="center">
  <a href="https://github.com/Velqoradevs/appy-music/releases/latest"><b>Download Appy Music 1.2.2</b></a> · <a href="https://velqoradevs.github.io/appy-music/"><b>Website</b></a>
</p>

## Screenshots

### Android

<table align="center">
<tr><td align="center"><img src="docs/android-player.png" alt="The player" width="250"><br>The player</td><td align="center"><img src="docs/android-home.png" alt="Home" width="250"><br>Home</td><td align="center"><img src="docs/android-lyrics.gif" alt="Lyrics, word by word" width="250"><br>Lyrics, word by word</td></tr>
<tr><td align="center"><img src="docs/android-ambient.gif" alt="Ambient Mode, moving with the song" width="250"><br>Ambient Mode, moving with the song</td><td align="center"><img src="docs/android-search.png" alt="One search for everything" width="250"><br>One search for everything</td><td align="center"><img src="docs/android-settings.png" alt="Settings" width="250"><br>Settings</td></tr>
</table>

### Android TV

<table align="center">
<tr><td align="center"><img src="docs/tv-home.png" alt="Home, with a remote" width="420"><br>Home, with a remote</td><td align="center"><img src="docs/tv-player.png" alt="The player and lyrics" width="420"><br>The player and lyrics</td></tr>
<tr><td align="center" colspan="2"><img src="docs/tv-ambient.gif" alt="Ambient Mode on a TV" width="560"><br>Ambient Mode</td></tr>
</table>

### iPhone

<table align="center">
<tr><td align="center"><img src="docs/iphone-player.png" alt="The player" width="250"><br>The player</td><td align="center"><img src="docs/iphone-home.png" alt="Home" width="250"><br>Home</td></tr>
<tr><td align="center"><img src="docs/iphone-lyrics.png" alt="Lyrics, word by word" width="250"><br>Lyrics, word by word</td><td align="center"><img src="docs/iphone-library.png" alt="Library, with Downloads" width="250"><br>Library, with Downloads</td></tr>
<tr><td align="center" colspan="2"><img src="docs/iphone-ambient.png" alt="Ambient Mode" width="250"><br>Ambient Mode</td></tr>
</table>

### Windows

<table align="center">
<tr><td align="center"><img src="docs/windows-player.png" alt="A full cover that melts into its colours" width="420"><br>A full cover that melts into its colours</td><td align="center"><img src="docs/windows-home.png" alt="Home, under liquid glass" width="420"><br>Home, under liquid glass</td></tr>
<tr><td align="center"><img src="docs/windows-ambient.gif" alt="Ambient Mode, in the colours of the cover" width="420"><br>Ambient Mode, in the colours of the cover</td><td align="center"><img src="docs/windows-menu.png" alt="Everything about a song in one menu" width="420"><br>Everything about a song in one menu</td></tr>
<tr><td align="center" colspan="2"><img src="docs/windows-search.png" alt="One search for everything" width="560"><br>One search for everything</td></tr>
</table>

### macOS

<table align="center">
<tr><td align="center"><img src="docs/mac-player.png" alt="The player, on a real Mac" width="420"><br>The player, on a real Mac</td><td align="center"><img src="docs/mac-ambient.png" alt="Ambient Mode, the same on every computer" width="420"><br>Ambient Mode, the same on every computer</td></tr>
</table>

### Linux

<table align="center">
<tr><td align="center"><img src="docs/linux-home.png" alt="Home, on a KDE Plasma desktop" width="560"><br>Home, on a KDE Plasma desktop</td></tr>
</table>

## Download

Everything is on the [releases page](https://github.com/Velqoradevs/appy-music/releases/latest).

| Your device | File | To install |
|---|---|---|
| **Android** 10 or newer | `AppyMusic-1.2.2-Android.apk` | Open the file and allow installing from it. Works on every phone, 32-bit ones too. |
| **Android TV** 10 or newer | `AppyMusic-1.2.2-AndroidTV.apk` | On the TV, open `velqoradevs.github.io/appy-music/tv` in a web browser or in the Downloader app. |
| **Android**, smaller download | `AppyMusic-1.2.2-Android-arm64.apk` | For most phones from the last few years. |
| **iPhone**, iOS 18 or newer | `AppyMusic-1.2.2-iPhone.ipa` | See [On an iPhone](#on-an-iphone) below: Apple does not let an app be installed straight from a website. |
| **Windows** 10 or 11 | `AppyMusic-1.2.2-Windows.exe` | Run it. Windows may warn about an unknown publisher: choose *More info*, then *Run anyway*. |
| **macOS**, Apple silicon | `AppyMusic-1.2.2-macOS-AppleSilicon.zip` | Unzip it and follow `READ ME FIRST.txt`. |
| **macOS**, Intel | `AppyMusic-1.2.2-macOS-Intel.zip` | The same. |
| **Linux**, KDE neon, Ubuntu 24.04 and Debian | `AppyMusic-1.2.2-Linux.deb` | `sudo apt install ./AppyMusic-1.2.2-Linux.deb` |
| **Linux**, any system | `AppyMusic-1.2.2-Linux.AppImage` | Allow it to run (Properties, Permissions, or `chmod +x`), then open it. |
| **Linux**, without packages | `AppyMusic-1.2.2-Linux.tar.gz` | Unpack it and run `appy-music`. |

The Android app has been run on real phones, and its TV side on an emulator, not yet on a real TV. DAC output has not been tried with a real DAC. The Windows, macOS and Linux apps are installed and started automatically before they are published: on Windows, on Apple silicon and Intel Macs, on Ubuntu 24.04 and on KDE neon. Sound and sign-in have not been tried on a real Mac. The iPhone app is tested in Apple's simulator, not yet on a real iPhone, and playing YouTube Music songs there has not been tested. If something does not work, please [open an issue](https://github.com/Velqoradevs/appy-music/issues).

### On an iPhone

The file is not signed, so it has to be signed with your own Apple ID as it is installed. Pick the way that fits you:

| You have | Use |
|---|---|
| Only an iPhone, on **iOS 27 or newer** | [SideStore, without a computer](#sidestore-without-a-computer-ios-27-or-newer) |
| An iPhone on **iOS 18 to 26** | [SideStore, with a computer once](#sidestore-with-a-computer-once-ios-18-to-26), and never again after that |
| A computer you always have nearby | [Sideloadly or AltStore](#sideloadly-or-altstore-with-a-computer) |

#### SideStore, without a computer (iOS 27 or newer)

[SideStore](https://sidestore.io) installs and renews apps on the iPhone itself. Its own guide still asks for a computer the first time. [SideInstaller](https://github.com/FrizzleM/SideInstaller), a separate project, does that first step on the iPhone.

1. Join a Wi-Fi network. From the App Store, get [WireGuard](https://apps.apple.com/app/id1441195209) and [a-Shell mini](https://apps.apple.com/app/id1543537943), both free.
2. Follow the steps on **[sideinstaller.net/install.html](https://sideinstaller.net/install.html)**. They add a connection named Loopback to WireGuard, pair the iPhone with itself, and install SideInstaller.
3. When iOS asks, trust your Apple ID under *Settings, General, VPN & Device Management*, and switch on *Developer Mode* under *Settings, Privacy & Security*.
4. With Loopback on, open SideInstaller, sign in and tap **Install SideStore**.
5. [Install Appy Music in SideStore](#install-appy-music-in-sidestore).

> **Before you start:** these tools are made by other people, not by Appy Music, and they ask for your Apple ID and password. Use only the addresses above. SideInstaller's maker warns that `sideinstaller.com` is a fake. If you would rather not use your main Apple ID, a second one works too.
>
> Since about 20 December 2026 Apple has been refusing many of these sign-ins with *error -29004*. It does not mean your password is wrong. Use the newest SideInstaller, which tries again by itself.

#### SideStore, with a computer once (iOS 18 to 26)

1. On a Windows, Mac or Linux computer, follow [SideStore's own guide](https://docs.sidestore.io/docs/installation/prerequisites). It uses a USB cable and a free program called iloader.
2. Finish the steps on the iPhone, up to the first refresh of SideStore. The computer is not needed after that.
3. [Install Appy Music in SideStore](#install-appy-music-in-sidestore).

#### Install Appy Music in SideStore

1. On the iPhone, open the [download page](https://github.com/Velqoradevs/appy-music/releases/latest) in Safari and download the iPhone file, which ends in `.ipa`. It lands in the Files app, under Downloads.
2. Join Wi-Fi and switch on the WireGuard connection you made for SideStore.
3. In SideStore, open **My Apps**, tap **+** and choose the file.
4. Open Appy Music from the Home Screen.

**Keep it working:** with a free Apple ID an app runs for 7 days at a time. Open SideStore before that, with Wi-Fi and WireGuard on, and tap the days counter next to Appy Music. SideStore also tries to do this in the background. A free Apple ID allows three such apps at once, SideStore included.

**To update:** install the newer `.ipa` the same way, over the old one. Do not delete the app first, or its songs and playlists go with it.

#### Sideloadly or AltStore, with a computer

1. Install [Sideloadly](https://sideloadly.io) or [AltStore](https://altstore.io) on your computer, and connect the iPhone.
2. Open the `.ipa` file in it and sign in with your Apple ID.
3. On the iPhone, trust yourself under *Settings, General, VPN & Device Management*, and switch on *Developer Mode* under *Privacy & Security* if it asks.

With a free Apple ID the app has to be renewed every 7 days, which these tools can do for you. With a paid developer account it lasts a year.

These steps come from each project's own guide in December 2026. Appy Music has not been installed this way on a real iPhone yet, so please [tell us](https://github.com/Velqoradevs/appy-music/issues) how it goes.

## What it does

**On every device**
- **Automix**: finds the tempo, beat, key and vocals of each song on your own device, then blends one into the next.
- **YouTube Music**: search and play, with Google sign-in for your playlists and home feed. Make, fill and delete your account's playlists. On some networks YouTube only plays songs for people who are signed in.
- **Search that knows whom you mean**: the artist first, with their picture, Shuffle, Mix and best songs, and a page of their own. Small spelling mistakes are forgiven.
- **Put songs in your own order** by dragging them, in the queue and in playlists.
- **Lossless**: your own FLAC files play as they are. Add your own music server to stream more.
- **Lyrics** that follow the song word by word, from LRCLIB and several other providers, looked up ahead of time and kept.
- **Ambient Mode**: the time, the cover and the words being sung, on a quiet screen. The sound runs around the cover in its own colours, and the cover moves with the beat.
- **Mix Into the Next Song Now**, from any point in a song.
- **Canvas**: looping videos behind the player (not on iPhone).
- **Liquid glass** design, with light and dark themes, and a player whose cover fills the screen and melts into its own colours.
- **Import From a Link**: paste a public playlist or album from Spotify, Apple Music, Amazon Music, YouTube, JioSaavn or Deezer, and it is saved in the app. No account with them is needed.
- **Local Music Only**, a switch that shows only the music on your device, and word of new versions.
- Downloads that play with no internet, crossfade, playback speed and a sleep timer.

**On iPhone**
- A native app with Apple's own Liquid Glass on iOS 26, and the same Automix engine as Android.
- Your own files, through the Files app, Navidrome or Subsonic servers, WebDAV folders and add-ons.
- Downloads for whole lists, a page for what you play most, and backup and restore.
- Lock screen, Control Centre and AirPlay.
- Equaliser, karaoke, pitch and balance, twelve app icons, and a switch for every heavy effect.
- Last.fm, and songs sorted the way you like.
- Not there yet: Canvas and widgets.

**On Android**
- Plays the music already on your phone, and runs on Android TV with a remote, with the same features. Hold OK on a song for its menu.
- Sends sound straight to a USB DAC, with a list of your own DACs.
- An on/off switch for every heavy effect, which also ease off by themselves on slower phones, a steady 60 frames a second, and more on faster screens if you want it.
- Songs and charts from JioSaavn's catalogue, played from YouTube Music or a lossless source.
- Four tab bars: glass, normal, pill and frosted.
- Separate sound quality for Wi-Fi, mobile data and downloads.
- Navidrome, Subsonic and WebDAV sources.
- Equaliser, karaoke, pitch and balance.
- Last.fm and ListenBrainz, a home screen widget, backup and restore, and HTTP or SOCKS5 proxy.
- Twelve app icons, custom colours and a stats page for what you play.

**On desktop**
- Bit-perfect output to a DAC on Windows.
- Discord status, tray player, media keys and keyboard shortcuts.
- Listen Together, with a party server of your own.

## Good to know

- YouTube Music is reached unofficially. It can stop working when YouTube changes something, and Google could limit an account that signs in here. A spare account is safer.
- 160 kbps is the most YouTube Music gives without Premium. Lossless needs your own files or your own music server.
- Automix measures a song before it can mix it. On a slow phone that can take most of the song; a plain crossfade is used until it is ready.
- Appy Music is not connected to Apple, Google, YouTube or Spotify.

## Build it yourself

**Android** needs JDK 17, the Android SDK and NDK, and Gradle 9.5:

```
cd android
gradle :app:assembleRelease
```

**iPhone** needs a Mac with Xcode 26, JDK 17, Gradle and [XcodeGen](https://github.com/yonaskolb/XcodeGen). GitHub does the same in `.github/workflows/ios.yml`:

```
cd ios
./fetch.sh
xcodegen generate
open AppyMusic.xcodeproj
```

**Desktop** needs Node 22 or newer:

```
cd desktop
corepack pnpm install
corepack pnpm --dir desktop build:app
corepack pnpm --dir desktop exec electron-builder --publish never
```

On Linux, use `corepack pnpm --dir desktop dist:linux` in place of the last two lines. `desktop/packaging` holds the script that makes the macOS app on any system, and the Linux test.

## Licence

[GNU GPL v3](LICENSE). The open source parts it uses, and who made them, are listed in [NOTICE.md](NOTICE.md).
