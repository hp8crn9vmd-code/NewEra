# CarLink (ICCOA)

NewEra shows its desktop on head units that speak ICCOA CarLink, next to Baidu CarLife. It recognises by itself which of the two the car speaks. This is also the way into cars of BYD with the DiLink system: see [BYD](#byd-dilink).

**Status:** its tests run whole connections against the head unit of [NewEra Emulator](../emulator/README.md), over the cable and over Wi-Fi. NewEra itself has not been confirmed in a real car yet. What is known from real cars comes from FT, which used the same protocol: picture, sound and touch worked in a Toyota RAV4 for China.

## Using it

There is no separate CarLink screen. NewEra needs computer activation or Shizuku; the older ADB desktop is not supported.

**Over the cable:** open CarLink on the head unit, plug in the phone and tap **Connect**, as for CarLife. The first time, NewEra asks for the PIN shown on the car screen. With **Settings → Connection → Connect automatically** on, later connections need no tap.

**Over Wi-Fi:** choose **Wi-Fi** under **Settings → Connection → Connect with**, open CarLink on the head unit and tap **Connect**. While NewEra waits for CarLife it also looks for CarLink, and asks for the six digits that the head unit shows. That is needed once: from then on NewEra finds this head unit over Bluetooth and connects without a code.

**Settings → Connection → Forget paired head units** appears once a head unit is paired. Afterwards each one asks for its PIN again.

### How the head unit is recognised

| What the phone sees | What NewEra does |
|---|---|
| USB accessory `Baidu` / `CarLife` (or the `Mac HU Lab` test unit) | Starts CarLife |
| USB accessory `ICCOA` / `CarLink` / `1.0.0` | Starts CarLink, after asking for the PIN if the car is new |
| `ICCOA` with another version, Android Auto, any other accessory | Says so and waits for the right one |
| Bluetooth Low Energy announcement of ICCOA | Connects over Wi-Fi, after asking for the PIN if the head unit is new |

### After a loss

| How the connection ended | What NewEra does |
|---|---|
| The cable was unplugged | Waits for the cable, as for CarLife |
| The connection was lost or timed out | With **Connect automatically** on, tries again, up to three times. Thirty seconds with the desktop on the car screen, without a gap of three seconds, start a new count |
| Before it began, something of an earlier connection was still on the cable | Starts over by itself, up to three times, with the same PIN |
| The PIN or the pairing was not accepted | Asks for the PIN again |
| The head unit ended it, or anything else | Shows why, and waits for **Connect** or a new cable. A wireless head unit is left alone until it was silent for 45 seconds: then the car was away, or the driver has opened CarLink anew |

### The size of the picture

Phone and head unit agree on a television size such as 1920 × 1080. Most also name the size of their own screen. NewEra draws that one, so that no bars are left. If a head unit hangs up twice within fifteen seconds of the first picture, it gets the agreed size from then on. A size chosen under **Settings → Picture → Resolution** always counts, from the next connection on.

## BYD (DiLink)

DiLink is the name of BYD's head unit and its system, not a way to connect a phone. In China its phone connection [has offered CarLink since July 2025](https://autonews.gasgoo.com/articles/ev/70038162), next to HiCar and Honor. That is the way NewEra uses.

1. Update the car. Older software may have no CarLink at all.
2. In NewEra choose **Wi-Fi**, or plug in the cable if the car offers CarLink over USB.
3. Open the phone connection on the car and choose **CarLink**.
4. Tap **Connect** in NewEra and enter the code of the car once.

If the car has no CarLink, which is to be expected outside China, and allows apps to be installed, [NewEra Emulator](../emulator/README.md) on the car's own screen receives CarLife over Wi-Fi.

Nobody has tried NewEra in a BYD yet. It is not known whether a BYD takes phones of every brand, and keys or approvals of BYD are not part of NewEra. If the car refuses, **Send log** tells at which step. What is documented of single models is in [Head units](HEAD-UNITS.md).

Not used: HiCar and Android Auto, which need keys of Huawei and Google, and projects that open the car's debugging port to the network without a password.

## How it fits in

| Part | File |
|---|---|
| The protocol | the module [`android/carlink`](../android/carlink/README.md) |
| What the service needs from any head-unit connection | `link/HeadUnitSession.kt` |
| One CarLink connection: picture, sound, touch, quality | `link/carlink/CarLinkSession.kt` |
| Frames and sound waiting for the single writer thread | `link/carlink/CarLinkSendQueue.kt` |
| H.264 headers and AAC sound | `link/carlink/CarLinkMedia.kt` |
| Touch and keys | `link/carlink/CarLinkInput.kt` |
| Size of the picture | `link/carlink/CarLinkPictureSize.kt` |
| Keys, stored identity and PIN | `link/carlink/CarLinkPairing.kt` |
| Wireless head units that are remembered | `link/carlink/KnownHeadUnits.kt` |
| Which head unit is on the cable | `UsbAccessoryPolicy` in `ui/UsbScanGate.kt`, `res/xml/accessory_filter.xml` |
| Starting the right connection over the cable | `ui/Actions.kt` |
| Gates and start | `link/carlink/CarLinkLauncher.kt` |
| What to do after a loss | `CarLinkRetry` and `CarLinkAtHand` in `link/carlink/CarLinkState.kt` |
| The search for wireless units | `link/carlink/NearbyHeadUnits.kt` |
| The PIN question | `link/carlink/HeadUnitPin.kt` |
| The microphone of the car | `ProjectionSession.microphone`, used by the voice search |

- `CarLinkSession` is a `CarlifeLink` for `AaBridgeCore`, so the desktop, its encoder, audio capture and recovery are the same code as for CarLife. The CarLife protocol path is not involved.
- Writes of the library block while the head unit is busy. The desktop hands frames over under its own lock, so only the writer thread touches the connection. A full queue refuses video until the next key frame. Waiting and in-flight PCM share a 96,000-byte budget. Waiting audio expires after 500 ms.
- Both cables open the same screen and pass the same gate (`UsbScanGate`): one Android permission, one start at a time.
- A CarLink cable never replaces a running wireless connection.
- Over Wi-Fi a head unit either opens a Wi-Fi Direct group or names a network of its own. NewEra asks for the kind that worked last, and for the other one if that fails.
- Android doesn't tell ordinary apps the phone's own addresses. For Wi-Fi Direct the head unit gets Android's placeholder, `02:00:00:00:00:00`. For a network of its own it gets an address that NewEra has made up once and keeps.

## Not supported

Phone calls inside CarLink (the voice of a call goes over Bluetooth), a separate channel for navigation prompts (they are mixed with music), cluster navigation and track information.

## Privacy

The PIN stays in memory and is never logged, and its dialog can't be captured in a screenshot. The phone's keys are created in Android Keystore. What identifies a paired head unit is stored encrypted in the app's no-backup storage. Of up to eight wireless head units NewEra also keeps the name, the Bluetooth address and the token that they announce, to find them again. **Forget paired head units** removes all of it. None of it leaves the phone, and addresses and network names are neither shown nor logged.

The Bluetooth search runs while NewEra waits for a wireless head unit, or while the page **Wireless head unit** is open.

## Testing without a car

[NewEra Emulator](../emulator/README.md) acts as an ICCOA CarLink head unit on a second Android device, over USB and over Wi-Fi. Its code takes part in the tests of both modules, so both sides are always tried together:

- `HeadUnitTest` and `WirelessHeadUnitTest` in `android/carlink` connect it to the protocol, over an imitation cable and over network connections.
- `CarLinkHeadUnitTest` in the app connects NewEra's own `CarLinkSession` to it: pairing, picture, sound, a wrong PIN, a lost cable, the rest of an earlier connection and a head unit that stops reading for a while.

The AAC encoder, touch on the desktop, Bluetooth, the change of the Wi-Fi network and Android's USB driver are not part of these tests.
