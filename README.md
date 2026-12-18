<p align="center">
  <img src="docs/icon.png" alt="NewEra icon" width="128">
</p>

<h1 align="center">NewEra</h1>

<p align="center">
  <strong>Your Android phone's apps on your car's Baidu CarLife head unit.</strong>
</p>

<p align="center">
  <a href="https://github.com/hp8crn9vmd-code/NewEra/actions/workflows/ci.yml"><img src="https://github.com/hp8crn9vmd-code/NewEra/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI"></a>
  <img src="https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&logoColor=white" alt="Android 13+">
  <img src="https://img.shields.io/badge/CarLife-USB%20%7C%20Wi--Fi-2563EB" alt="CarLife over USB or Wi-Fi">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-blue" alt="License: GPL-3.0"></a>
</p>

---

NewEra projects a full Android desktop from your phone onto a factory head unit that supports **Baidu CarLife**. The head unit gets its own desktop. Touches on the car screen go back to the phone. The phone keeps its own home screen. It works over USB and, with compatible head units, over Wi-Fi.

NewEra is built on HeadSwap Desktop 0.6.13. Its CarLife protocol layer (messages, framing, protobuf, handshake and head-unit authentication) comes from **[CarLifeProtocolSDK](https://github.com/hp8crn9vmd-code/CarLifeProtocolSDK)** `carlife-engine` v1.1.0.

## Highlights

- **A real desktop on the head unit.** Android Desktop gives you a pinnable app sidebar with Back and Home. DriveDeck gives you a car launcher with the map and music player side by side.
- **USB or wireless.** USB is used when the cable is connected. Otherwise NewEra connects to a configured wireless CarLife head unit.
- **Audio over CarLife.** Music and navigation prompts play through the car's speakers, with automatic audio/video sync and an optional manual offset.
- **Keyboard on the head unit.** The system keyboard opens inside the app window on the car screen, even with the phone's panel off.
- **Instrument cluster and HUD.** Current track info, the next maneuver and the street name are sent to compatible clusters and HUDs.
- **Resume where you left off.** Playback pauses when USB disconnects and can resume once video and audio are back.
- **Per-app DPI correction** keeps maps and navigation readable on the head unit without changing the phone's own scaling.
- **Phone screen control.** NewEra can dim the phone screen or turn its panel off while projecting. Double-tap to wake it.
- **Signed release builds in CI.** The head-unit authentication key is injected at build time and never stored in the source.

## Screenshots

| Android Desktop home screen | Two apps side by side in DriveDeck |
| --- | --- |
| [![App list on the head unit](docs/screenshots/08-hu-sidebar.png)](docs/screenshots/08-hu-sidebar.png) | [![Two apps side by side on the head unit](docs/screenshots/06-hu-drivedeck-two-apps.png)](docs/screenshots/06-hu-drivedeck-two-apps.png) |

| Full-screen map in DriveDeck | DriveDeck button settings |
| --- | --- |
| [![Round Back and Home buttons over the map](docs/screenshots/10-hu-drivedeck-fullscreen.png)](docs/screenshots/10-hu-drivedeck-fullscreen.png) | [![Separate toggles for Back and Home](docs/screenshots/11-hu-drivedeck-controls.png)](docs/screenshots/11-hu-drivedeck-controls.png) |

[Pinning an app to the sidebar](docs/screenshots/09-hu-pin.png) · [All phone and head unit screenshots](docs/screenshots)

## Desktop profiles

| Profile | What appears on the head unit | What to install on the phone |
| --- | --- | --- |
| **Android Desktop** | A desktop with a persistent app sidebar and navigation on the left | NewEra |
| **DriveDeck** | A car launcher with a map and music player. Compatible apps can sit side by side | NewEra and the adapted DriveDeck (0.6.9 code334) |
| **CarBridge and other v1 profiles** | An independent car interface on NewEra's display | NewEra and the author's compatible APK |
| **Samsung DeX** | The DeX desktop on a compatible Samsung phone | NewEra plus Shizuku or the built-in ADB |

New installs default to the **DriveDeck** profile at **1280 × 720** and **128 DPI**. Updates keep your profile and settings.

For Android Desktop, components and DeX via Shizuku, you choose the maximum bitrate (8 Mbps by default). The frame rate then adapts to the head unit and the link. The DeX fallback over built-in ADB uses the legacy video stream.

## Getting started

1. **Install.** Install the NewEra APK on an Android 13+ phone. For the DriveDeck profile, also install the adapted DriveDeck.
2. **Set up.** On first launch, a short wizard walks you through **Components → Permissions → Activation**.
3. **Activate.** Grant desktop access once over **Wi-Fi** (wireless debugging pairing code), with **Shizuku**, or **from a computer** over ADB. Later activations reuse the saved pairing.
4. **Connect.** Open CarLife on the head unit, then plug in the USB cable or use wireless CarLife. The desktop starts automatically.

The home screen shows the connection, the active profile and the connection type (USB, Wi-Fi or Automatic). The green button connects, and the red button disconnects or stops waiting.

Detailed setup guide (Russian): [INSTALL.md](INSTALL.md)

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

CI runs the unit tests and builds a debug APK on every push and pull request. When the signing secrets are set, it also builds a signed `app-release.apk`. Both APKs are uploaded as the **NewEra-apk** artifact.

To sign a release locally, put `storeFile`, `storePassword`, `keyAlias` and `keyPassword` in `~/.android-keys/headswap-release.properties`. More in [BUILDING.md](BUILDING.md).

## For component developers

Independent launchers appear in the **Profile** list on the home screen. They run on the Android Desktop engine, while the parent display, system navigation, input and CarLife stay with NewEra. Authors build and sign their own APKs.

[Developer guide](sdk/desktop-panel-v1/DEVELOPER-GUIDE.md) · [SDK reference](sdk/desktop-panel-v1/README.md) · [API boundaries](docs/DESKTOP-COMPONENT-API.md) · [CarBridge pilot](docs/CARBRIDGE-PILOT.md)

## Credits

NewEra stands on the work of these projects and authors:

- **[HeadSwap](https://github.com/YegorkaPomidorka/headswap)** by [YegorkaPomidorka](https://github.com/YegorkaPomidorka): the original USB transport and Baidu CarLife support.
- **[HeadSwap Desktop](https://github.com/SadykovIV/headswap_desk)** by [SadykovIV](https://github.com/SadykovIV): the Android desktop, the DriveDeck profile and CarLife output without Android Auto. NewEra is based on its 0.6.13 release.
- **[DriveDeck](https://github.com/RotkivKiv/DriveDeck-Updates)** by [RotkivKiv](https://github.com/RotkivKiv): the car launcher, patched to run on a separate display.
- **[CarLifeProtocolSDK](https://github.com/hp8crn9vmd-code/CarLifeProtocolSDK)**: the CarLife protocol engine.

## License

NewEra is distributed under the [GNU General Public License v3.0](LICENSE). The DriveDeck changes are available as source patches. Rights to the original DriveDeck app and its resources belong to their respective owners. See [BUILDING.md](BUILDING.md) for third-party components.
