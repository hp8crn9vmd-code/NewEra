# CarLink (ICCOA)

NewEra can show its desktop on head units that speak ICCOA CarLink, next to Baidu CarLife. It recognises by itself which
of the two the car speaks. The protocol comes from [CarLinkPro](https://github.com/hp8crn9vmd-code/carlinkpro) 0.1.1.

**Status:** its tests run whole connections against the emulated head unit of this repository. Nobody has connected it to a
real head unit or car yet.

## Using it

There is no separate CarLink screen. NewEra needs computer activation or Shizuku; the older ADB desktop is not supported.

**Over the cable:** open CarLink on the head unit, plug in the phone and tap **Connect**, as for CarLife. The first time,
NewEra asks for the PIN shown on the car screen. With **Settings → Connection → Connect automatically** on, later connections need no tap.

**Over Wi-Fi:** choose **Wi-Fi** under **Settings → Connection → Connect with** and tap **Connect** on the home page, or open **Wireless head unit**. While NewEra
waits for CarLife and no wireless head unit is set up yet, it also searches for CarLink, and asks for the PIN of the unit
it finds. CarLink needs the
PIN for every wireless connection, so this never happens by itself.

**Settings → Connection → Forget the paired head unit** appears once a PIN has been accepted over the cable.

### How the head unit is recognised

| What the phone sees | What NewEra does |
|---|---|
| USB accessory `Baidu` / `CarLife` (or the `Mac HU Lab` test unit) | Starts CarLife |
| USB accessory `ICCOA` / `CarLink` / `1.0.0` | Starts CarLink, after asking for the PIN if the car is new |
| `ICCOA` with another version, Android Auto, any other accessory | Says so and waits for the right one |
| Bluetooth Low Energy announcement of ICCOA | Offers CarLink over Wi-Fi, with a PIN |

### After a loss

| How the connection ended | What NewEra does |
|---|---|
| The cable was unplugged | Waits for the cable, as for CarLife |
| The connection was lost or timed out while the cable stays in | With **Connect automatically** on, tries again, up to three times. Thirty seconds with the desktop on the car screen, without a gap of three seconds, start a new count |
| Before it began, something of an earlier connection was still on the cable | Starts over by itself, up to three times, with the same PIN |
| The PIN or the pairing was not accepted | Asks for the PIN again |
| The head unit ended it, or anything else | Shows why, and waits for **Connect** or a new cable |
| Over Wi-Fi | Shows why. The next connection needs a new PIN |

## How it fits in

| Part | File |
|---|---|
| What the service needs from any head-unit connection | `link/HeadUnitSession.kt` |
| One CarLink connection: picture, sound, touch, quality | `link/carlink/CarLinkSession.kt` |
| Frames and sound waiting for the single writer thread | `link/carlink/CarLinkSendQueue.kt` |
| H.264 headers and AAC sound | `link/carlink/CarLinkMedia.kt` |
| Touch and keys | `link/carlink/CarLinkInput.kt` |
| Keys, stored identity and PIN | `link/carlink/CarLinkPairing.kt` |
| Which head unit is on the cable | `UsbAccessoryPolicy` in `ui/UsbScanGate.kt`, `res/xml/accessory_filter.xml` |
| Starting the right connection over the cable | `ui/Actions.kt` |
| Gates and start | `link/carlink/CarLinkLauncher.kt` |
| What to do after a loss | `CarLinkRetry` in `link/carlink/CarLinkState.kt` |
| The search for wireless units | `link/carlink/NearbyHeadUnits.kt` |
| The PIN question | `link/carlink/HeadUnitPin.kt` |

- `CarLinkSession` is a `CarlifeLink` for `AaBridgeCore`, so the desktop, its encoder, audio capture and recovery are the
  same code as for CarLife. The CarLife protocol path is not involved.
- CarLinkPro writes block while the head unit is busy. The desktop hands frames over under its own lock, so only the writer
  thread touches the connection. A full queue refuses video until the next key frame. Waiting and in-flight PCM share a
  96,000-byte budget. Waiting audio expires after 500 ms.
- The desktop takes the picture size the head unit agreed to. A size the desktop doesn't support ends the connection.
- Both cables open the same screen and pass the same gate (`UsbScanGate`): one Android permission, one start at a time.
- A CarLink cable never replaces a running wireless connection.
- Android doesn't tell ordinary apps the phone's own Wi-Fi Direct address. Over Wi-Fi the head unit gets Android's
  placeholder, `02:00:00:00:00:00`, and the phone joins the network the head unit names.

## Not supported

Phone calls and the head unit's microphone, a separate channel for navigation prompts (they are mixed with music),
cluster navigation and track information. Over Wi-Fi, NewEra connects only to head units that use Wi-Fi Direct, not to
those that open an ordinary access point.

## Privacy

The PIN stays in memory and is never logged, and its dialog can't be captured in a screenshot. The phone's keys are
created in Android Keystore. One USB head unit's identity is stored encrypted in the app's no-backup storage; **Forget the
paired head unit** removes it. The Bluetooth search runs only while Wi-Fi is in use and the home screen waits for a
connection, or while the **Wireless head unit** page is open. Addresses found by it are neither shown nor stored.

## Testing without a car

The [emulator](../emulator/README.md) in this repository acts as an ICCOA CarLink head unit over USB on a second Android
device. Its unit tests connect it to the same CarLinkPro file, so run them after updating the library.

`CarLinkHeadUnitTest` in the app connects NewEra's own `CarLinkSession` to that head unit over an imitation cable: pairing,
picture, sound, a wrong PIN, a lost cable, the rest of an earlier connection and a head unit that stops reading for a while.
The AAC encoder, touch on the desktop and Android's USB driver are not part of it.

## Updating the library

The library is `android/app/libs/carlinkpro-<version>.aar`, the self-contained file of a CarLinkPro release, unchanged.
Replace it, then update `carLinkProFile` and the SHA-256 in `android/app/build.gradle.kts` from the release's checksum
file. The build stops when the file and the digest don't match. Update the file name in `emulator/app/build.gradle` too.
