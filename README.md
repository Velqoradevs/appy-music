# Appy Music

<p align="center"><img src="docs/banner.png" alt="Appy Music" width="100%"></p>

<p align="center">
  <b>A free, open source music player with Automix, which mixes your songs like a DJ.</b><br>
  Your own files, YouTube Music and free lossless FLAC, for Android, iPhone, Windows, macOS and Linux.
</p>

<p align="center">
  <a href="https://github.com/Velqoradevs/appy-music/releases/latest"><b>Download Appy Music 1.1.0</b></a> · <a href="https://velqoradevs.github.io/appy-music/"><b>Website</b></a>
</p>

## Screenshots

### Android

<table align="center">
<tr><td align="center"><img src="docs/android-player.png" alt="Now playing, in FLAC" width="250"><br>Now playing, in FLAC</td><td align="center"><img src="docs/android-lossless.png" alt="Free lossless, built in" width="250"><br>Free lossless, built in</td><td align="center"><img src="docs/android-icons.png" alt="Twelve icons" width="250"><br>Twelve icons</td></tr>
<tr><td align="center"><img src="docs/android-effects.png" alt="Switch off what is heavy" width="250"><br>Switch off what is heavy</td><td align="center"><img src="docs/android-quality.png" alt="Sound quality" width="250"><br>Sound quality</td><td align="center"><img src="docs/android-colours.png" alt="Your own colours" width="250"><br>Your own colours</td></tr>
</table>

### iPhone

<table align="center">
<tr><td align="center"><img src="docs/iphone-player.png" alt="Now playing, in FLAC" width="250"><br>Now playing, in FLAC</td><td align="center"><img src="docs/iphone-lyrics.png" alt="Lyrics, word by word" width="250"><br>Lyrics, word by word</td><td align="center"><img src="docs/iphone-icons.png" alt="Twelve icons" width="250"><br>Twelve icons</td></tr>
</table>

### Windows

<p align="center"><img src="docs/windows-home.png" alt="Appy Music on Windows" width="90%"></p>

### Linux, on KDE neon

<p align="center"><img src="docs/linux-home.png" alt="Appy Music running on KDE neon" width="90%"></p>

## Download

Everything is on the [releases page](https://github.com/Velqoradevs/appy-music/releases/latest).

| Your device | File | To install |
|---|---|---|
| **Android** 10 or newer | `AppyMusic-1.1.0-Android.apk` | Open the file and allow installing from it. Works on every phone, 32-bit ones too. |
| **Android**, smaller download | `AppyMusic-1.1.0-Android-arm64.apk` | For most phones from the last few years. |
| **iPhone**, iOS 18 or newer | `AppyMusic-1.1.0-iPhone.ipa` | See [On an iPhone](#on-an-iphone) below: Apple does not let an app be installed straight from a website. |
| **Windows** 10 or 11 | `AppyMusic-1.1.0-Windows.exe` | Run it. Windows may warn about an unknown publisher: choose *More info*, then *Run anyway*. |
| **macOS**, Apple silicon | `AppyMusic-1.1.0-macOS-AppleSilicon.zip` | Unzip it and follow `READ ME FIRST.txt`. |
| **macOS**, Intel | `AppyMusic-1.1.0-macOS-Intel.zip` | The same. |
| **Linux**, KDE neon, Ubuntu 24.04 and Debian | `AppyMusic-1.1.0-Linux.deb` | `sudo apt install ./AppyMusic-1.1.0-Linux.deb` |
| **Linux**, any system | `AppyMusic-1.1.0-Linux.AppImage` | Allow it to run (Properties, Permissions, or `chmod +x`), then open it. |
| **Linux**, without packages | `AppyMusic-1.1.0-Linux.tar.gz` | Unpack it and run `appy-music`. |

The Android app has been run on real phones. The Windows, macOS and Linux apps are installed and started automatically before they are published: on Windows, on Apple silicon and Intel Macs, on Ubuntu 24.04 and on KDE neon. Sound and sign-in have not been tried on a real Mac. The iPhone app is tested in Apple's simulator, not yet on a real iPhone, and playing YouTube Music songs there has not been tested. If something does not work, please [open an issue](https://github.com/Velqoradevs/appy-music/issues).

### On an iPhone

The file is not signed, so a sideloading tool has to sign it with your own Apple ID:

1. Install [Sideloadly](https://sideloadly.io) or [AltStore](https://altstore.io) on your computer, and connect the iPhone.
2. Open `AppyMusic-1.1.0-iPhone.ipa` in it and sign in with your Apple ID.
3. On the iPhone, trust yourself under *Settings, General, VPN & Device Management*, and switch on *Developer Mode* under *Privacy & Security* if it asks.

With a free Apple ID the app has to be renewed every 7 days, which these tools can do for you. With a paid developer account it lasts a year.

## What it does

**On every device**
- **Automix**: finds the tempo, beat, key and vocals of each song on your own device, then blends one into the next.
- **YouTube Music**: search and play, with Google sign-in for your playlists and home feed.
- **Lossless**: free FLAC from the Internet Archive is built in, with nothing to set up. Add your own sources for more.
- **Lyrics** that follow the song word by word, from several providers.
- **Canvas**: looping videos behind the player (not on iPhone).
- **Liquid glass** design, with light and dark themes.
- **Import From a Link**: paste a public playlist or album from Spotify, Apple Music, Amazon Music, YouTube, JioSaavn or Deezer, and it is saved in the app. No account with them is needed.
- **Local Music Only**, a switch that shows only the music on your device, and word of new versions.
- Downloads, crossfade, playback speed and a sleep timer.

**On iPhone**
- A native app with Apple's own Liquid Glass on iOS 26, and the same Automix engine as Android.
- Your own files, through the Files app, and Navidrome or Subsonic servers.
- Lock screen, Control Centre and AirPlay.
- Equaliser, karaoke, pitch and balance, twelve app icons, and a switch for every heavy effect.
- Not there yet: Canvas, Last.fm, WebDAV, add-ons and widgets.

**On Android**
- Plays the music already on your phone.
- An on/off switch for every heavy effect, which also ease off by themselves on slower phones, and up to 120 Hz on screens that have it.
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
- 160 kbps is the most YouTube Music gives without Premium. The built-in lossless source has concerts and free releases, **not chart albums**.
- Automix measures a song before it can mix it. On a slow phone that can take most of the song; a plain crossfade is used until it is ready.
- Appy Music is not connected to Apple, Google, YouTube, Spotify or the Internet Archive.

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
