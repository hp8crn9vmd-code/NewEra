# CarLink (ICCOA), experimental

NewEra can show its desktop on head units that speak ICCOA CarLink, next to Baidu CarLife. The protocol comes from
[CarLinkPro](https://github.com/hp8crn9vmd-code/carlinkpro) 0.1.1.

**Status:** the code builds and its logic has unit tests. Nobody has connected it to a real head unit or car yet.

## Using it

1. Finish desktop access on the NewEra home screen (computer activation or Shizuku). The older ADB desktop is not supported.
2. Open CarLink on the head unit.
3. In NewEra: **Connection options → CarLink (experimental)**.
4. Plug in the cable and tap **Connect over USB**, or tap **Search over Wi-Fi** and choose the head unit.
5. Enter the PIN shown on the head unit. Over USB it is needed once; over Wi-Fi it is needed for every connection.

NewEra never connects to CarLink without a tap, and it doesn't reconnect by itself after a loss.

## How it fits in

| Part | File |
|---|---|
| What the service needs from any head-unit connection | `link/HeadUnitSession.kt` |
| One CarLink connection: picture, sound, touch, quality | `link/carlink/CarLinkSession.kt` |
| Frames and sound waiting for the single writer thread | `link/carlink/CarLinkSendQueue.kt` |
| H.264 headers and AAC sound | `link/carlink/CarLinkMedia.kt` |
| Touch and keys | `link/carlink/CarLinkInput.kt` |
| Keys, stored identity and PIN | `link/carlink/CarLinkPairing.kt` |
| Gates and start | `link/carlink/CarLinkLauncher.kt` |
| Screen | `link/carlink/CarLinkSetupActivity.kt` |

- `CarLinkSession` is a `CarlifeLink` for `AaBridgeCore`, so the desktop, its encoder, audio capture and recovery are the
  same code as for CarLife. The CarLife protocol path is not involved.
- CarLinkPro writes block while the head unit is busy. The desktop hands frames over under its own lock, so only the writer
  thread touches the connection. A full queue refuses video until the next key frame.
- The desktop takes the picture size the head unit agreed to. A size the desktop doesn't support ends the connection.
- CarLink has its own USB filter (`xml/carlink_accessory_filter.xml`), so a CarLife cable never opens this screen.
- Android doesn't tell ordinary apps the phone's own Wi-Fi Direct address. Over Wi-Fi the head unit gets Android's
  placeholder, `02:00:00:00:00:00`, and the phone joins the network the head unit names.

## Not supported

Phone calls and the head unit's microphone, a separate channel for navigation prompts (they are mixed with music),
cluster navigation and track information, and automatic reconnection. Over Wi-Fi, NewEra connects only to head units that
use Wi-Fi Direct, not to those that open an ordinary access point.

## Privacy

The PIN stays in memory and is never logged. The phone's keys are created in Android Keystore. One USB head unit's
identity is stored encrypted in the app's no-backup storage; **Forget USB head unit** removes it. The Bluetooth search
runs only after a tap on **Search over Wi-Fi**.

## Testing without a car

The [emulator](../emulator/README.md) in this repository acts as an ICCOA CarLink head unit over USB on a second Android
device. Its unit tests connect it to the same CarLinkPro file, so run them after updating the library.

## Updating the library

The library is `android/app/libs/carlinkpro-<version>.aar`, the self-contained file of a CarLinkPro release, unchanged.
Replace it, then update `carLinkProFile` and the SHA-256 in `android/app/build.gradle.kts` from the release's checksum
file. The build stops when the file and the digest don't match. Update the file name in `emulator/app/build.gradle` too.
