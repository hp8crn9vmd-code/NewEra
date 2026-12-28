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
  <a href="#install-activate-and-connect">Installation guide</a> ·
  <a href="#compatibility">Compatibility</a> ·
  <a href="#build-from-source">Build from source</a>
</p>

<p align="center">
  <a href="https://github.com/hp8crn9vmd-code/NewEra/actions/workflows/ci.yml"><img src="https://github.com/hp8crn9vmd-code/NewEra/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI status"></a>
  <img src="https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&amp;logoColor=white" alt="Android 13+">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-blue" alt="License GPL-3.0"></a>
</p>

NewEra runs your phone’s apps on a separate display for a **Baidu CarLife** or **ICCOA CarLink** head unit. Use the car’s touchscreen to control apps while your phone keeps its own home screen.

| Android Desktop | NewEra Launcher |
| --- | --- |
| [![Android Desktop app grid and side dock](docs/screenshots/newera-desktop.png)](docs/screenshots/newera-desktop.png) | [![NewEra Launcher home cards and bottom dock](docs/screenshots/newera-launcher.png)](docs/screenshots/newera-launcher.png) |

<sub>Both screens were captured from the running NewEra app on an Android 15 emulator. [Screenshot sources](docs/screenshots/README.md#projected-car-screens).</sub>

## Install, activate, and connect

Before you start, have an **Android 13 or newer** phone, a compatible head unit, and a USB **data** cable if you plan to connect by USB. Set up NewEra while parked.

### 1. Install and choose your car screen

1. Download the signed NewEra `.apk` under **Assets** on the [latest release](https://github.com/hp8crn9vmd-code/NewEra/releases/latest), then open it on your phone. If Android asks, allow the browser or file manager you used to install the APK.
2. Open NewEra. Choose **Android Desktop** for the app grid and side dock, or **NewEra Launcher** for the large home cards and bottom bar.
3. Tap **Continue** to open **Activation**. You can return to it later from **Settings → Activation**.

| Choose your car screen | Activation checklist |
| --- | --- |
| <a href="docs/screenshots/newera-phone-setup.webp"><img src="docs/screenshots/newera-phone-setup.webp" width="240" alt="NewEra setup showing the Android Desktop and NewEra Launcher options"></a> | <a href="docs/screenshots/newera-phone-activation.webp"><img src="docs/screenshots/newera-phone-activation.webp" width="240" alt="NewEra Wi-Fi activation checklist before pairing"></a> |

<sub>NewEra 0.0.60 release candidate running on an Android 15 emulator. [Screenshot sources](docs/screenshots/README.md).</sub>

### 2. Activate desktop access

Choose one method under **Method**. NewEra uses activation to open and control apps on the car display. For **CarLink**, follow its [guide](docs/CARLINK.md#using-it) and use **Shizuku** or **From computer**.

#### Wi-Fi activation

1. Connect the phone to Wi-Fi, choose **Wi-Fi** in NewEra, and tap **Activate**. Allow notifications when prompted so NewEra can guide you through pairing.
2. If Developer options are hidden, follow NewEra to **About phone**, tap **Build number** seven times, and confirm your screen lock. Phone manufacturers place **Build number** in different menus.
3. In Developer options, switch on **Wireless debugging** and allow the current network if Android asks.
4. Tap **Wireless debugging → Pair device with pairing code**. Keep the Android pairing dialog open. Enter its six digits in the NewEra notification or in NewEra using split screen.
5. Return to NewEra when activation succeeds. Review the additional permissions and choose the ones you need.

#### Shizuku or a computer

| Method | Steps |
| --- | --- |
| **Shizuku** | Select **Shizuku** in NewEra. Open the Shizuku app and start its service. Return to NewEra, grant it access to Shizuku, and tap **Finish setup** once NewEra is active. Restart the Shizuku service after a phone reboot if needed. |
| **From computer** | Select **From computer** in NewEra. Install [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools), enable **USB debugging**, connect the unlocked phone to your computer, and approve the trust prompt. Run the commands shown in NewEra on your computer. When the terminal shows `HEADSWAP_READY`, return to NewEra and tap **Finish setup**. [Windows, macOS, and Linux commands](INSTALL.md#activating-from-a-computer-over-usb) |

**Verify access.** On the NewEra home screen, the main button changes from **Activate** to **Connect**. If it still shows **Activate**, open **Settings → Activation** to see what is needed. With a saved Wi-Fi pairing, **Stay activated** can restore access after an update or reboot when Wi-Fi is available. See the [Android 17 restoration details](INSTALL.md#wi-fi-no-computer-needed) and the in-app explanation before enabling network debugging for restoration.

### 3. Connect the phone to the car

1. Open **CarLife** or **CarLink** on the head unit. Unlock the phone, connect the USB data cable, and approve the USB accessory prompt if Android shows it.
2. Tap **Connect** in NewEra. If CarLink shows a PIN on the head unit, enter that PIN in NewEra. It is separate from the six-digit Android pairing code used during Wi-Fi activation.
3. When the desktop appears, open an app from the car touchscreen. For wireless projection on a compatible head unit, go to **Settings → Connection → Connect with → Wi-Fi**, then **Wireless head unit**. For automatic USB connection, use **Settings → Connection → Connect automatically**.

[English setup guide](https://hp8crn9vmd-code.github.io/NewEra/en.html#guide) · [Full installation and troubleshooting reference](INSTALL.md)

<details lang="ar" dir="rtl">
<summary>طريقة التثبيت والتفعيل والاتصال بالعربية</summary>

1. **التثبيت واختيار الواجهة.** نزّل ملف APK الموقّع من قسم **Assets** في [أحدث إصدار](https://github.com/hp8crn9vmd-code/NewEra/releases/latest). ثبّته على هاتف يعمل بأندرويد 13 فأحدث. افتح NewEra واختر **Android Desktop** أو **NewEra Launcher** ثم اضغط **Continue**.
2. **التفعيل عبر Wi-Fi.** صِل الهاتف بشبكة Wi-Fi، واختر **Wi-Fi** ثم **Activate**، واسمح بالإشعارات عند الطلب. إذا كانت خيارات المطوّر مخفية، اضغط **رقم الإصدار** سبع مرات في إعدادات الهاتف. فعّل **Wireless debugging**، ثم افتح **Pair device with pairing code**. اترك نافذة الرمز مفتوحة وأدخل الأرقام الستة في إشعار NewEra أو في التطبيق باستخدام تقسيم الشاشة.
3. **التفعيل عبر Shizuku أو الكمبيوتر.** اختر واحدة من هاتين الطريقتين عند استخدام **CarLink**. مع **Shizuku**، شغّل الخدمة وامنح NewEra الإذن. مع **From computer**، ثبّت **Android SDK Platform-Tools**، وفعّل **USB debugging** ووافق على طلب الثقة على الهاتف. شغّل الأوامر التي يعرضها NewEra حتى يظهر `HEADSWAP_READY`. اضغط **Finish setup**.
4. **التحقق والاتصال.** ظهور زر **Connect** بدل **Activate** يعني أن الوصول جاهز. افتح **CarLife** أو **CarLink** على شاشة السيارة، وصِل كابل USB يدعم نقل البيانات، ووافق على إذن ملحق USB إن ظهر، ثم اضغط **Connect**. إذا ظهر PIN على شاشة السيارة في CarLink، أدخله في NewEra.
5. **الاتصال اللاسلكي وإعادة التفعيل.** اضبط الشاشة اللاسلكية المتوافقة من **Settings → Connection → Wireless head unit**. إذا عاد زر **Activate** بعد تحديث التطبيق أو إعادة تشغيل الهاتف، افتح **Settings → Activation** للتحقق من الجاهزية. يعيد **Stay activated** التفعيل عند توفر Wi-Fi مع اقتران محفوظ.

[دليل التفعيل المفصّل بالصور](https://hp8crn9vmd-code.github.io/NewEra/#guide)

</details>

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
