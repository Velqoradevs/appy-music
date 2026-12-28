# Notices

Appy Music is free software under the GNU General Public License v3.0. See [LICENSE](LICENSE).

**desktop/** is a modified version of [BitChord for PC](https://github.com/TeamBitChord/BitChord-PC) (commit 36bc8d4), (c) Kushagra Singh and contributors, GPL-3.0. What was changed is listed in `desktop/NOTICE.md`. Its Automix is based on AutoMix by David Finnegan (AGPL-3.0); see `desktop/app/src/playback/automix/NOTICE.md`.

**android/** is its own app and contains:

| Part | From | Licence |
|---|---|---|
| Automix engine and lyrics providers | [BitChord](https://github.com/TeamBitChord/BitChord), Kushagra Singh | GPL-3.0 |
| Parts of the Automix engine | Orchard, SFG545 | AGPL-3.0 |
| Sending sound to a USB DAC unchanged | [BitChord](https://github.com/TeamBitChord/BitChord), GPL-3.0, with parts by Mornye, LGPL-3.0 | GPL-3.0, LGPL-3.0 |
| Low-latency audio | [Oboe](https://github.com/google/oboe), Google | Apache-2.0 |
| Talking to USB devices | [libusb](https://github.com/libusb/libusb) | LGPL-2.1 |
| Liquid glass | [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass), Kyant, and am-glass, dmitthedazed | Apache-2.0 |
| Glass measurements | Dimitry Kozlov | MIT |
| Oil lens effect | after Travis Fischer | MIT |
| YouTube Music access | [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) | GPL-3.0 |
| Reading YouTube's player | [YouTube.js](https://github.com/LuanRT/YouTube.js), LuanRT | MIT |
| Beat and vocal models | Beat This! and open-unmix | MIT |
| Typeface | Inter | OFL-1.1 |

**ios/** is its own app. Its Automix engine is the one in **android/**, kept in `ios/shared`, under the same licences, and it adds:

| Part | From | Licence |
|---|---|---|
| YouTube Music sound | [YouTubeKit](https://github.com/alexeichhorn/YouTubeKit), Alexander Eichhorn | MIT |
| Reading YouTube's player | [YouTube.js](https://github.com/LuanRT/YouTube.js), LuanRT | MIT |
| Running the beat and vocal models | [ONNX Runtime](https://github.com/microsoft/onnxruntime), Microsoft | MIT |

Parts under the AGPL-3.0 are combined with GPL-3.0 code as section 13 of both licences allows, and stay under the AGPL-3.0.
