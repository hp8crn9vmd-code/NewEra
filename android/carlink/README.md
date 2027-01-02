# CarLink (ICCOA), phone side

The protocol NewEra speaks to head units with ICCOA CarLink: over a USB cable, over the car's Wi-Fi Direct group and over
the car's own Wi-Fi network. What it does for the driver is in [docs/CARLINK.md](../../docs/CARLINK.md).

| Package | What is in it |
|---|---|
| `carlinkpro.sdk` | What NewEra uses: `Routes`, `ProjectionSession`, `Listener`, `Output` |
| `carlinkpro` | One connection (`PhoneEngine`), the pairing (`TrustedDevices`, `AndroidTrust`), the cable (`UsbRoute`) |
| `carlinkpro.wireless` | The hand-over from Bluetooth to Wi-Fi |
| `org.aionlink.iccoa` | Messages, frames and the cryptography of the pairing |
| `org.aionlink.wifi` | The control, media and sensor channels |
| `org.aionlink.projection` | Picture, sound and touch: Wi-Fi Display source, MPEG-TS, touch input |

`./gradlew :carlink:testDebugUnitTest` runs the tests. `HeadUnitTest` connects this side to the head unit of
[NewEra Emulator](../../emulator/README.md) itself.

## Where it comes from

A copy of [CarLinkPro](https://github.com/hp8crn9vmd-code/carlinkpro) 0.1.1 at revision
`5d558851889636eee1cfd1bcc69668824b3169a3`, whose packages `org.aionlink.*` come from
[AionLink Open](https://github.com/codepdbh/aionlink-open) at `0c999df253dad40d13691f2708908e1d79269dc2`. Both are
GPL-3.0-or-later. The package names were kept, so that a file can still be compared with its origin. Until NewEra 0.0.70
the library was part of the app as a binary file.

The full notice, with the other sources, is `android/app/src/main/assets/licenses/CARLINK-NOTICE.txt`.
