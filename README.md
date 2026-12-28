<p align="center">
  <img src="docs/icon.png" alt="NewEra icon" width="96">
</p>

<h1 align="center">NewEra</h1>

<p align="center">
  <strong>A dedicated Android desktop on your car’s head unit.</strong>
</p>

<p align="center">
  <a href="https://hp8crn9vmd-code.github.io/NewEra/en.html"><strong>Website &amp; setup</strong></a> ·
  <a href="https://hp8crn9vmd-code.github.io/NewEra/" lang="ar" dir="rtl">الموقع ودليل التفعيل</a> ·
  <a href="https://github.com/hp8crn9vmd-code/NewEra/releases/latest">Download APK</a> ·
  <a href="INSTALL.md">Installation guide</a> ·
  <a href="#compatibility">Compatibility</a> ·
  <a href="#build-from-source">Build from source</a>
</p>

<p align="center">
  <a href="https://github.com/hp8crn9vmd-code/NewEra/actions/workflows/ci.yml"><img src="https://github.com/hp8crn9vmd-code/NewEra/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI status"></a>
  <img src="https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&amp;logoColor=white" alt="Android 13+">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-blue" alt="License GPL-3.0"></a>
</p>

NewEra runs your phone’s apps on a separate display for a **Baidu CarLife** or **ICCOA CarLink** head unit. Use the car’s touchscreen to control apps while your phone keeps its own home screen.

<p align="center">
  <a href="docs/screenshots/08-hu-sidebar.png"><img src="docs/screenshots/08-hu-sidebar.png" width="960" alt="Android Desktop projecting an app grid and a pinned app dock over CarLife"></a>
  <br>
  <sub>Android Desktop frame captured from a CarLife stream on a software head-unit receiver. Earlier build.</sub>
</p>

## Get started

1. **Download and install.** Open the [latest release](https://github.com/hp8crn9vmd-code/NewEra/releases/latest) and download the signed NewEra APK under **Assets**. The release also provides `SHA256SUMS.txt`.
2. **Choose a car screen.** In the first-run setup, select **Android Desktop** or **NewEra Launcher**.
3. **Activate desktop access.** Follow the setup for **Wi-Fi**, **Shizuku**, or **From computer**. Wi-Fi activation uses Android’s wireless debugging and is separate from the connection to the car. For the CarLink activation requirements, see the [CarLink guide](docs/CARLINK.md#using-it).
4. **Connect to the car.** Open CarLife or CarLink on the head unit, plug in a USB data cable, and approve USB access on the phone when prompted. Tap **Connect**. For CarLink, enter the PIN shown on the head unit when prompted.

Use **Settings → Connection** to configure wireless projection or enable **Connect automatically**. After a phone restart or an app update, reactivate desktop access or use **Stay activated** with a saved Wi-Fi pairing. For setup and troubleshooting, see the [installation guide](INSTALL.md).

| Choose a car screen | Activate desktop access |
| --- | --- |
| <a href="docs/screenshots/newera-phone-setup.webp"><img src="docs/screenshots/newera-phone-setup.webp" width="250" alt="NewEra setup screen with Android Desktop and NewEra Launcher choices"></a> | <a href="docs/screenshots/newera-phone-activation.webp"><img src="docs/screenshots/newera-phone-activation.webp" width="250" alt="NewEra activation screen showing Wi-Fi setup progress"></a> |

<sub>NewEra app captured during the Android 15 activation test. [Screenshot gallery and sources](docs/screenshots/README.md).</sub>

## Compatibility

| Requirement | Details |
| --- | --- |
| Phone | Android 13 or newer |
| Baidu CarLife | USB or Wi-Fi on compatible head units. See the [head-unit notes](docs/HEAD-UNITS.md) for model-specific behavior. |
| ICCOA CarLink | Experimental. Tested against an emulated head unit. Testing on a car’s head unit is still pending. Wi-Fi requires a compatible Wi-Fi Direct head unit and a PIN on each connection. See [CarLink requirements and limitations](docs/CARLINK.md). |
| Samsung DeX | Requires a compatible Samsung phone and Shizuku or NewEra’s built-in ADB. |

You can try projection without a car with the [NewEra head-unit emulator](emulator/README.md). Install it on a second Android device to emulate CarLife over USB or Wi-Fi, or CarLink over USB.

## Car screens

| Screen | What you get |
| --- | --- |
| **Android Desktop** | The default app grid with a side dock for pinned apps and navigation controls. |
| **NewEra Launcher** | Up to six home cards and a bottom bar for open apps and navigation. [Launcher guide](docs/NEWERA_LAUNCHER.md) |
| **Desktop Panel v1** | A separate car interface installed as a compatible APK. [Panel SDK](sdk/desktop-panel-v1/README.md) |
| **Samsung DeX** | The Samsung DeX desktop on the head unit. |

## Features

- **Audio and playback.** Send media and navigation prompts to the car speakers, tune the equalizer and sync audio with video. Playback can resume after a USB reconnection.
- **Keyboard and voice input.** Type on the head unit or dictate into the active app’s search field or message box. Tap Send yourself to send a message.
- **Display controls.** Adjust the size of individual apps on the car screen and choose what the phone’s own screen does during projection.
- **Instrument cluster and HUD.** Send track info and navigation prompts to compatible CarLife displays when the navigation app exposes the maneuver in its notification. Google Maps and Waze are still awaiting in-car validation. See the [instrument cluster guide](INSTALL.md#keyboard-and-instrument-cluster).
- **Connection diagnostics.** Check setup and review the last drive under **Settings → Help**. Use **Send log** there when reporting a problem.

## Drive Reserve and ads

A new phone starts with six hours of **Drive Reserve**, which count down from the first trip even while the car is disconnected. A rewarded video adds six hours up to a 30-hour balance. A two-hour advance may be available when the phone is offline or no video is available. An active trip continues when the balance runs out.

Ads appear on the phone with your permission while the car is disconnected. See the [Drive Reserve rules and ad privacy details](docs/ADS.md).

## Build from source

Install **JDK 17 or later** (CI uses JDK 21) and Android SDK packages `platforms;android-37.0` and `build-tools;36.0.0`. From the repository root on Linux or macOS:

```sh
cd android
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

On Windows, use `gradlew.bat`. The debug APK is written to `android/app/build/outputs/apk/debug/app-debug.apk`.

[GitHub Actions](https://github.com/hp8crn9vmd-code/NewEra/actions/workflows/ci.yml) runs the unit tests and provides the **NewEra-test-apk** artifact. With signing configured, it also provides **NewEra-release-apk**. See the [build guide](BUILDING.md) for release signing and CarLife build configuration.

## Developer documentation

| Guide | What it covers |
| --- | --- |
| [Architecture](docs/ARCHITECTURE.md) | Modules, projection, input, audio and transports |
| [Panel developer guide](sdk/desktop-panel-v1/DEVELOPER-GUIDE.md) | Building and signing an independent car interface |
| [Desktop component API](docs/DESKTOP-COMPONENT-API.md) | How NewEra hosts external panels and which APIs they can use |

## Credits

NewEra is based on **HeadSwap Desktop 0.6.13** and uses **CarLifeProtocolSDK** `carlife-engine` v1.1.0.

- [HeadSwap](https://github.com/YegorkaPomidorka/headswap) by YegorkaPomidorka contributed the original USB transport, Baidu CarLife support, and head-unit compatibility rules.
- [HeadSwap Desktop](https://github.com/SadykovIV/headswap_desk) by SadykovIV contributed the Android desktop and the original DriveDeck integration.
- [DriveDeck](https://github.com/RotkivKiv/DriveDeck-Updates) by RotkivKiv provided the car launcher used in earlier versions, with patches for a separate display.
- [CarLifeProtocolSDK](https://github.com/hp8crn9vmd-code/CarLifeProtocolSDK) provides the CarLife protocol engine.
- [DriveBridge Launcher](https://github.com/hp8crn9vmd-code/DriveBridge-Launcher) (GPL-3.0) is the source of NewEra Launcher.
- [CarLinkPro](https://github.com/hp8crn9vmd-code/carlinkpro) (GPL-3.0-or-later) provides the phone side of ICCOA CarLink.

## License

NewEra is distributed under the [GNU General Public License v3.0](LICENSE). The DriveDeck changes are provided as source patches. The original DriveDeck app and resources belong to their respective owners. Unity LevelPlay ad packages are proprietary and retain their own terms. See the [build guide](BUILDING.md#contents) for third-party components.
