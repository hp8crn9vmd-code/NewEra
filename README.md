# NewEra

NewEra puts a separate Android desktop on a car's **CarLife** head unit, while the phone keeps its own screen.
It is a clean-room rebuild of the HeadSwap Desktop idea on top of
[CarLifeProtocolSDK](https://github.com/hp8crn9vmd-code/CarLifeProtocolSDK) `v1.0.0` (see [NOTICE.md](NOTICE.md)).

**بالعربية:** NewEra يعرض سطح مكتب أندرويد مستقلًا على شاشة السيارة التي تدعم CarLife، مع بقاء شاشة الهاتف كما هي.
أُعيدت كتابته من الصفر (Clean-room) فوق مكتبة CarLifeProtocolSDK، دون نسخ أي كود من HeadSwap Desktop.

## Profiles

| Profile | On the head unit | Needs |
| --- | --- | --- |
| Android desktop (default) | A desktop with a sidebar of pinned apps, Back and Home, and the list of all apps. Apps open on the car display. | [Shizuku](https://shizuku.rikka.app/) running and access granted |
| Phone mirror | The phone screen. Touches from the car are replayed on the phone. | Screen-capture consent; optional accessibility service for touch, microphone permission for sound |

New installs start with the desktop profile, 128 DPI and an 8 Mbit/s top bitrate. The resolution and frame rate follow
what the head unit asks for (1280 × 720 on most units).

## Using it

1. Install and start Shizuku (wireless debugging or root), then open NewEra and tap **Grant Shizuku access**.
2. Pick the connection: Automatic, USB or Wi-Fi.
3. Tap **Connect**, then plug in the car (USB) or join the car's Wi-Fi. Plugging in over USB also starts the desktop by itself.
4. On the car: tap an app to open it, long-press an app to pin it to the sidebar, long-press a pinned app to remove it.
   The car's Home key, or Back pressed twice, brings the desktop back; Back and the rotary knob work as Android keys.
   The keyboard opens on the car display (Android 10+, best effort), and the car's Back key hides it.
5. Sound: with **Play phone sound on the car** on, NewEra asks for screen-capture consent at Connect and sends media
   and game sound to the car. Decline it and the desktop still starts, silent. If the link drops, the player is paused.

6. Instrument cluster: grant **Show song and turns on the instrument cluster** (notification access). NewEra then sends
   the playing song, cover and position, and the next maneuver from Google Maps, Yandex or Waze notifications, to head
   units that ask for them.

## How it works

- `ProjectionService` finds the head unit with the SDK's `AutoDiscovery`, opens the USB or Wi-Fi route and runs a
  `ProjectionSession` (desktop) or `ScreenCapture` (mirror). Lost links are retried; the desktop and its apps survive a reconnect.
- `ShellService` runs as the shell user through Shizuku. It creates a trusted virtual display, starts apps on it and
  injects touches and keys there.
- `SurfaceEncoder` encodes that display with the phone's AVC encoder, follows the SDK's adaptive bitrate and answers key-frame requests.
- `TouchTranslator` turns CarLife touches (raw and gesture modes, up to two fingers) into a well-formed Android pointer stream.

## Head-unit key

CarLife 2.0 head units need no key. Units that use the RSA challenge need your authorized key, installed at start with
`HuAuth.configure`. The build reads it from `CARLIFE_HU_AUTH_KEY`; CI fills that from the repository secret `MY`.
Never commit the key.

## Build

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug      # JDK 17+, Android SDK 35
```

## Not in this first version

The on-car notification shade, DriveDeck and other
third-party profiles, Samsung DeX and activation without Shizuku (built-in ADB pairing).
Turn arrows for the cluster are read from the notification's words, not its picture, so unusual maneuvers show as straight ahead.

## License

GPL-3.0, as required by CarLifeProtocolSDK. See [LICENSE](LICENSE).
