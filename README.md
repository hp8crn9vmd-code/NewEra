<p align="center">
  <img src="docs/icon.png" alt="NewEra icon" width="128">
</p>

<h1 align="center">NewEra</h1>

<p align="center">
  <strong>Your Android phone's apps on your car's Baidu CarLife or ICCOA CarLink head unit.</strong>
</p>

<p align="center">
  <a href="https://github.com/hp8crn9vmd-code/NewEra/actions/workflows/ci.yml"><img src="https://github.com/hp8crn9vmd-code/NewEra/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI"></a>
  <img src="https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&logoColor=white" alt="Android 13+">
  <img src="https://img.shields.io/badge/CarLife-USB%20%7C%20Wi--Fi-2563EB" alt="CarLife over USB or Wi-Fi">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-blue" alt="License: GPL-3.0"></a>
</p>

<p align="center">
  <a href="https://github.com/hp8crn9vmd-code/NewEra/releases/latest"><strong>Download the latest version</strong></a> ·
  <a href="INSTALL.md">Install</a> ·
  <a href="CHANGELOG.md">What changed</a> ·
  <a href="docs/README.md">Documents</a> ·
  <a href="https://github.com/hp8crn9vmd-code/NewEra/issues/new/choose">Report a fault</a>
</p>

---

NewEra projects a full Android desktop from your phone onto a factory head unit that supports **Baidu CarLife** or **ICCOA CarLink**, and recognises by itself which one it is. The head unit gets its own desktop. Touches on the car screen go back to the phone. The phone keeps its own home screen. It works over USB and, with compatible head units, over Wi-Fi.

NewEra is built on HeadSwap Desktop 0.6.13. Its CarLife protocol layer (messages, framing, protobuf, handshake and head-unit authentication) comes from **[CarLifeProtocolSDK](https://github.com/hp8crn9vmd-code/CarLifeProtocolSDK)** `carlife-engine` v1.1.0.

## Highlights

- **A real desktop on the head unit.** Choose between Android Desktop, a calm desktop with a dock on the left and room for six of your apps, and NewEra Launcher, large cards for your apps and a bar with the open apps at the bottom.
- **Voice.** Tap any text field on the car screen and speak: NewEra listens in place of the keyboard. Or tap the microphone, and NewEra finds the search or the message box of the open app by itself. It also follows “open WhatsApp”, “play Fairuz on YouTube”, “call Ahmed”, “take me to the airport” and “next song”, in English and Arabic. Messages are sent only when you tap or say Send.
- **Calls and notifications.** They appear as one card above every app, also the calls of Messenger and WhatsApp, and no app has to be open for it. Answer with one tap or with your voice, or have a message read aloud. The bell in the bar leads back to them. The phone app of your phone opens in the car like every other app. The voice of a call goes over Bluetooth. NewEra pairs your car when the head unit says who it is, connects it by itself, and says whether it takes the calls. See [Calls](docs/PROJECTED_PHONE_UI_REVIEW.md#calls-since-0067).
- **One way to connect.** Plug in the cable and tap **Connect**: NewEra recognises CarLife and CarLink by itself. CarLink asks once for the PIN on the car screen. CarLink is also the way into a [BYD with DiLink](docs/CARLINK.md#byd-dilink). It has not been tested on a real head unit yet: see [docs/CARLINK.md](docs/CARLINK.md).
- **USB or wireless.** USB is used when the cable is connected. Otherwise NewEra connects to your wireless head unit, which it finds by itself after the first time.
- **Sound in the car.** Music, navigation prompts, videos and games play through the car's speakers, with an equalizer, automatic audio/video sync and an optional manual offset.
- **Keyboard on the head unit.** The system keyboard opens inside the app window on the car screen, even with the phone's panel off.
- **Instrument cluster and HUD.** Current track info, the next maneuver and the street name are sent to compatible clusters and HUDs. The maneuver comes from Google Maps, Waze, Yandex Navigator and other apps that show it in their notification. Google Maps and Waze have not been tested in a car yet.
- **Resume where you left off.** Playback pauses when USB disconnects and can resume once video and audio are back.
- **A size for everything, and for each app.** Change them on the phone and see the car follow at once. One app can be larger or smaller than the others.
- **Phone screen.** NewEra can turn the phone's panel off or cover every app with a black page while projecting. Double-tap to wake it.
- **Help that finds the fault.** A quick check lists what is missing and leads straight to the fix. It also tells what went wrong on the last drive, if the connections show it.
- **Signed release builds in CI.** The head-unit authentication key is injected at build time and never stored in the source.

## Screenshots

| Android Desktop | NewEra Launcher |
| --- | --- |
| [![Android Desktop with six apps](docs/ui/android-desktop.png)](docs/ui/android-desktop.png) | [![Home of NewEra Launcher](docs/ui/launcher-home.png)](docs/ui/launcher-home.png) |

The pages on the phone: [home and settings](docs/ui/phone.png), [more pages](docs/ui/phone-pages.png). Pictures from earlier versions: [docs/screenshots](docs/screenshots).

## Car screens

| Car screen | What appears on the head unit | What to install on the phone |
| --- | --- | --- |
| **Android Desktop** | A desktop with slowly drifting dots and up to six of your apps, all apps one tap away, and a dock with your apps, music, voice, Back and Close on the left | NewEra |
| **NewEra Launcher** | Nine places of one size for your apps, arranged by dragging. A bar at the bottom has Home, Back and Close, the microphone, the open apps, the bell and the clock, and stays below the open app | NewEra |
| **Desktop panel v1 profiles** | An independent car interface on NewEra's display, built with the panel SDK | NewEra and the compatible APK |
| **Samsung DeX** | The DeX desktop on a compatible Samsung phone | NewEra plus Shizuku or the built-in ADB |

Every car screen is included. More about the launcher: [NewEra Launcher](docs/NEWERA_LAUNCHER.md).

## Drive Reserve and ads

NewEra needs time in the **Drive Reserve** to start a connection. It begins with 6 hours, once, which run from the first trip on, whether or not you drive. A video on the phone adds 6 hours, up to 30. Without the internet or a video to watch you can take 2 hours in advance when less than 2 are left. The next video then adds 4 hours instead of 6. Before that video there are no more than 2 in 24 hours. A trip that has begun is never cut off, and after a stop of less than an hour it starts again, for 3 hours even with no time left. The count belongs to the phone: it goes on when NewEra is removed and installed again.

Ads appear only on the phone, never in the car, and only after you allowed them. They come from Unity LevelPlay, and a banner can also come from Adsterra. More, including what the ad service receives: [docs/ADS.md](docs/ADS.md).

New installs use **Android Desktop** at the size the car asks for, and the interface follows it (128 DPI at 1280 × 720). Updates keep your car screen and settings.

For Android Desktop, components and DeX via Shizuku, you choose the video quality (Balanced by default, up to 8 Mbps). The frame rate then adapts to the head unit and the link. The DeX fallback over built-in ADB uses the legacy video stream.

## Getting started

1. **Install.** Install the NewEra APK on an Android 13+ phone.
2. **Set up.** On first launch, a short setup walks you through **Car screen → Activation**.
3. **Activate.** Grant desktop access once over **Wi-Fi** (after one agreement NewEra goes through Android's pages and reads the pairing code itself), with **Shizuku**, or **from a computer** over ADB. Later activations reuse the saved pairing, and NewEra brings the access back by itself after a restart or an update. No drive needs Wi-Fi; on Android 17 allow **Drive without Wi-Fi** once.
4. **Connect.** Open CarLife or CarLink on the head unit, plug in the USB cable and tap **Connect**. Turn on **Settings → Connection → Connect automatically** to leave out the tap.

The home screen has two cards: the Drive Reserve with the hours that are left, and the connection with one button. How NewEra connects (USB, Wi-Fi or Automatic) is chosen under **Settings → Connection**, the car screen under **Settings → Car screen**. **Settings → Your car** is where you choose your car and see what NewEra does differently in it. NewEra names no car you did not choose. Why it looks the way it does: [UI and UX review](docs/UI_UX_REVIEW.md).

Full setup guide: [INSTALL.md](INSTALL.md)

## Building

```bash
cd android
./gradlew :app:assembleDebug          # debug APK
./gradlew :app:testDebugUnitTest      # unit tests
```

Requirements: JDK 21 and the Android SDK with `platforms;android-37.0` and `build-tools;36.0.0`.

### Build-time secrets

| Secret | Purpose |
| --- | --- |
| `MY` | Head-unit RSA key for CarLife authentication, passed to Gradle as `CARLIFE_HU_AUTH_KEY` |
| `KEYSTORE_BASE64` | Release keystore, base64-encoded |
| `KEYSTORE_PASSWORD` | Keystore password |
| `KEY_ALIAS` | Signing key alias |
| `KEY_PASSWORD` | Signing key password |

CI runs the unit tests and builds a debug APK on every push and pull request. When the signing secrets are set, it also builds a signed `app-release.apk`. They are uploaded as the **NewEra-test-apk** and **NewEra-release-apk** artifacts.

To sign a release locally, put `storeFile`, `storePassword`, `keyAlias` and `keyPassword` in `~/.android-keys/headswap-release.properties`. More in [BUILDING.md](BUILDING.md).

## Trying it without a car

[`emulator/`](emulator/README.md) is a separate Android app that acts as a head unit on a second phone or tablet: Baidu CarLife and ICCOA CarLink, as in cars with BYD DiLink, over USB or Wi-Fi. Get it from the [emulator releases](https://github.com/hp8crn9vmd-code/NewEra/releases?q=emulator&expanded=true).

## For component developers

Independent launchers appear in the list under **Settings → Car screen**. They run on the Android Desktop engine, while the parent display, system navigation, input and CarLife stay with NewEra. Authors build and sign their own APKs.

[How to connect your own app](docs/COMPONENTS.md) · [Developer guide](sdk/desktop-panel-v1/DEVELOPER-GUIDE.md) · [SDK reference](sdk/desktop-panel-v1/README.md) · [API boundaries](docs/DESKTOP-COMPONENT-API.md)

## Contributing

Reports from real cars help most. [CONTRIBUTING.md](CONTRIBUTING.md) says how to report a fault and what holds for changes, [How NewEra works](docs/ARCHITECTURE.md) is the map of the code, and [SECURITY.md](SECURITY.md) tells where a weakness belongs.

## Credits

NewEra stands on the work of these projects and authors:

- **[HeadSwap](https://github.com/YegorkaPomidorka/headswap)** by [YegorkaPomidorka](https://github.com/YegorkaPomidorka): the original USB transport and Baidu CarLife support, and the list of cars with their settings and the rules for certain head units that its drivers' logs made possible ([Head units](docs/HEAD-UNITS.md)).
- **[HeadSwap Desktop](https://github.com/SadykovIV/headswap_desk)** by [SadykovIV](https://github.com/SadykovIV): the Android desktop, the DriveDeck profile and CarLife output without Android Auto. NewEra is based on its 0.6.13 release.
- **[DriveDeck](https://github.com/RotkivKiv/DriveDeck-Updates)** by [RotkivKiv](https://github.com/RotkivKiv): the car launcher, patched to run on a separate display.
- **[CarLifeProtocolSDK](https://github.com/hp8crn9vmd-code/CarLifeProtocolSDK)**: the CarLife protocol engine.
- **[DriveBridge Launcher](https://github.com/hp8crn9vmd-code/DriveBridge-Launcher)** (GPL-3.0): the source of NewEra Launcher. It contains no code or resources of DriveDeck.
- **[CarLinkPro](https://github.com/hp8crn9vmd-code/carlinkpro)** and **[AionLink Open](https://github.com/codepdbh/aionlink-open)** (GPL-3.0-or-later): the start of NewEra's own [CarLink (ICCOA) module](android/carlink/README.md).
- **FT** by [OneAboveAll1964](https://github.com/OneAboveAll1964) (Apache-2.0): what it found out in real cars about CarLink over the car's own Wi-Fi network.

## License

NewEra is distributed under the [GNU General Public License v3.0](LICENSE). The DriveDeck changes are available as source patches. Rights to the original DriveDeck app and its resources belong to their respective owners. The ad packages of Unity LevelPlay and InMobi in the APK are proprietary and not covered by this license. See [BUILDING.md](BUILDING.md) for third-party components.
