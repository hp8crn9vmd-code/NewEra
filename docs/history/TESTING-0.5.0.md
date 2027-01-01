# HeadSwap Desktop 0.5.0 profile testing

Preview build for Android 13+, build 40. HeadSwap installs over 0.4.1 and keeps its settings. CarBridge needs a separate profile APK. The regular CarBridge Offline v0.43 runs as a standalone program and does not declare an SDK entry point. For local testing, a separate adapter for the v0.43 UI was developed. It has its own package and signature.

## On the phone

1. Install the main HeadSwap APK. The update stops the old process, so activate access again the usual way.
2. Install a compatible profile APK. Stop the connection to the head unit. On the **HeadSwap home screen**, open **Profile → CarBridge**. If several adapters are installed, choose the exact package and check the publisher certificate. For the local adapter based on v0.43, the package is `com.headswap.local.carbridge.profile`.
3. To test music, allow the profile card to show the current track and control playback. Without that access the panel still works with its other features. If there is no active player, the card does not pass off a test song as a real one.
4. Connect a CarLife head unit. In the profile catalog, pick a regular app or a navigator. Check Back, the home screen, opening and closing the music panel, and moving it to the other side. Changing the width must keep the current map task; the bottom bar buttons must respond independently of the map. When minimizing the map to show the profile menu, check the return to the running app.
5. Stop the session, choose the regular Android Desktop and reconnect. The previous catalog and sidebar should appear. The phone's main display density should stay at its original value.

## For developers

Install `HeadSwap-Profile-Example.apk` for an example of a regular external profile. A separate HeadSwap music panel example uses the identifier `headswap-music-example`. Both examples can be built from the SDK ZIP without the host sources. The author's APK independently chooses the look, signature, catalog, buttons and contents of the profile. [SDK](../../sdk/desktop-panel-v1/README.md) · [Example project](../../examples/android-desktop-panel/README.md).

For your own full-screen UI, declare the logical `DASHBOARD` and `PROFILE_CHROME` tags on the profile Activity. HeadSwap passes it a temporary session. The profile can show its menu over the map, exclude its dock from the map area, and request launching a chosen app. The microphone and voice channel are reserved separately in API v1.

## Building

JDK 17 and Android SDK 37 are required. From the repository root, run

```sh
./android/gradlew -p android :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest
./android/gradlew -p sdk/desktop-panel-v1 assembleRelease testDebugUnitTest
```

On Windows use `android\gradlew.bat`. The CarBridge sources and the author's key are not needed to build the host and SDK.

## USB reconnect testing

The checks below need a dedicated Android emulator with the APKs from the `:app:assembleDebug` and `:app:assembleDebugAndroidTest` tasks installed. Put its serial number in place of `<avd>`.

```sh
adb -s <avd> shell am instrument --no-hidden-api-checks -w -e probe offline-ime com.headswap.desk.test/com.headswap.desk.qa.CompatibilityProbe
adb -s <avd> shell am instrument -w -e probe usb-music-loss com.headswap.desk.test/com.headswap.desk.qa.CompatibilityProbe
```

The first test creates a parent display and two child displays in turn, without the ADB keyboard service. For each one it first sets keyboard output to the phone and checks that HeadSwap changed it to local. The second test closes the file descriptor of the running transport, waits for a response from a separate Android player, and only then delivers the late disconnect notification. Both tests are expected to return `INSTRUMENTATION_CODE: -1`. For music, a delay under one second, a single pause command and a single resume after picture and sound recover are also checked.

When testing with a head unit, keep the current activation between two USB sessions. In the second session, open a text field in DriveDeck itself and in a freshly opened app window. Type a character by tapping on the head unit. During navigation, check that the arrow returns and the distance updates after reconnecting; during music, check that it pauses on disconnect and that a late Android notification does not trigger a second pause.
