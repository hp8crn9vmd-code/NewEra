# NewEra Emulator

An Android app that behaves like a car's head unit. Install it on a second phone, tablet or Android box to try NewEra, or another phone app, without a car. It emulates two systems:

| System | Connection | What works |
| --- | --- | --- |
| Baidu CarLife | USB or Wi-Fi | H.264 picture, sound, single and multi-touch, Home and Back, navigation and music information, microphone, text over USB. Protocol v1, Honda v2, and the authenticated profiles 2.1, 3.0, 3.1, 4.0 and 4.1 |
| ICCOA CarLink, also in cars with BYD's DiLink | USB or Wi-Fi | Pairing with a PIN, reconnecting without it, H.264 picture, AAC or uncompressed sound, up to four fingers, Home and Back, the microphone and the voice button |

**Status:** automated tests cover both systems. The CarLink part runs in tests against the code NewEra uses on the phone, over an imitation cable and over network connections. With two real devices, one user has seen NewEra's car desktop appear over CarLink and a USB cable. Sound, touch, CarLife and CarLink over Wi-Fi have not been confirmed on real devices yet.

## Requirements

- Android 8 or newer on arm64 or x86-64.
- For CarLink over Wi-Fi: Bluetooth that can announce itself (Bluetooth Low Energy), and the hotspot of the device switched off. Up to Android 12, **Location** has to be on as well, because Android asks for it before an app may open a network.
- For USB: a device that can act as the USB host, with an OTG adapter if needed, and a data cable. The emulator is the host; the phone being tested is the accessory.

## Installing

Get `NewEra-Emulator-<version>.apk` from the [emulator releases](https://github.com/hp8crn9vmd-code/NewEra/releases?q=emulator&expanded=true) and install it on the device that plays the car. It is signed with the NewEra key. Uninstall a development build first, because its key is different. The app does not update itself, and NewEra never offers it as an update.

## Connecting NewEra

### CarLink over USB

1. In the emulator, tap **USB → ICCOA CarLink**, choose the phone and allow access. Android may ask a second time after the phone changes its USB mode.
2. The emulator shows an eight-digit PIN.
3. NewEra recognises CarLink by itself. Enter the PIN on the phone the first time.

### CarLink over Wi-Fi

This is how a car connects without a cable, for example one with BYD's DiLink.

1. In the emulator, tap **Wi-Fi → ICCOA CarLink** and allow what Android asks for. The emulator opens a Wi-Fi network of its own and announces itself over Bluetooth.
2. It shows a six-digit PIN, another one each time it is opened.
3. In NewEra, start a CarLink connection without a cable and choose the emulator. It shows the Bluetooth name of its device, if that is short enough. Enter the PIN the first time, and let the phone join the network when Android asks.

Afterwards the same phone connects without a PIN. When it leaves, the emulator waits for the next one until you tap **Disconnect**.

The emulator remembers up to 16 phones. **Settings → Forget CarLink phones and change the PIN** turns it into a new car.

### CarLife

- **USB:** tap **USB → CarLife** and choose the phone.
- **Wi-Fi:** connect both devices to the same network, turn on CarLife waiting on the phone, then tap **Wi-Fi** and search or type the phone's IP address.

A phone keeps the connection type it was given until the cable is unplugged. Unplug it before switching between CarLife and CarLink.

## Settings

- **Video resolution:** the current display area, a preset, or a custom even size from 240 to 4096 pixels per side, up to 8,847,360 pixels in total. Over CarLink both sides agree on 1280×720 or 1920×1080, and the phone also learns the size you choose here. 1280×800 is a common BYD screen, 800×1280 the same one turned upright.
- **Frame rate**, **rotation** and **fit or fill**.
- **CarLink audio format:** AAC or PCM. A real car offers its own choice, so try both.
- **CarLife profile:** for the authenticated profiles, enter the channel and CUID issued for your receiver if the phone requires them. A registration file in JSON, up to 32 KiB, can be imported. None is included.

**Diagnostics** shows what happened in the connection and copies it as text. The PIN is not part of it.

## Not included

- CarLink over **Wi-Fi Direct**, which some cars use in place of a network of their own. Android hides the address it needs from ordinary apps.
- Calls over Bluetooth: the emulator is no hands-free kit.
- HiCar, CarbitLink and WeLink, which the earlier DriveBridge Emulator had.

## How it is built

| Part | Location |
| --- | --- |
| Screen, settings and sessions | `app/src/main/java/com/newera/emulator/MainActivity.java` |
| Decoding, sound and USB | `Playback.java`, `VideoPipeline.java`, `PcmQueue.java`, `UsbPort.java` in the same package |
| ICCOA CarLink head unit | `app/src/main/java/com/newera/emulator/iccoa/`, plain Java without Android classes |
| Its Wi-Fi network and its announcement over Bluetooth | `CarLinkRadio.java` |
| CarLife head unit | `app/src/main/python/`, run by Chaquopy |

`iccoa/HeadUnit.java` holds the order of a CarLink connection. `Cable` carries its channels over USB with the help of `Mux`, and `Network` has one connection for each of them. `Introduction` decides who learns the Wi-Fi password, `Pairing` checks the PIN and keeps the paired phones, `RtspSink` agrees on picture and sound, and `StreamReader` unpacks them. No vendor SDK is needed. The tests against the phone side are in `android/carlink/src/test`, because that is where its code is.

This is a separate Gradle project, so building NewEra does not build it. Use JDK 17 or 21, the Android 35 SDK and Python 3.11. The build downloads the Python packages from `chaquo.com`.

```sh
cd emulator
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
python3.11 -m pip install 'cryptography==42.0.8'
PYTHONPATH=app/src/main/python python3.11 -B -m unittest discover -s tests -v
```

The APK is `app/build/outputs/apk/debug/app-debug.apk`, signed with a development key. The workflow `.github/workflows/emulator.yml` runs the same checks, then starts the app on an Android 15 emulator and streams a CarLife picture to it.

To publish a version, raise `versionCode` and `versionName` in `app/build.gradle` and add `release-notes/<version>.md`. Once that is on main, the workflow publishes the signed APK it has just tested as `emulator-v<version>`.

## License

The app as a whole is under the [GPL-3.0](../LICENSE). The parts moved from [DriveBridge Emulator](https://github.com/hp8crn9vmd-code/DriveBridge-Emulator), which is based on [HSD HeadUnit Emulator](https://github.com/SadykovIV/HSD-HeadUnit-Emulator), stay under [Apache-2.0](LICENSE). See [NOTICE](NOTICE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
