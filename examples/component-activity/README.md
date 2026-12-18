# "HeadSwap Display" example

A small Android app with its own package, `com.example.headswap.displayinfo`. You can open it on the phone or from the **Android Desktop** app list in HeadSwap Desktop 0.4.1 and later (including NewEra). It shows the display ID, the density from the Activity's resources in DPI, and the current size of its window in pixels. A button counts taps and keeps the result when the Activity is recreated.

The app has a single standard `MAIN/LAUNCHER` entry point. This APK opens as a separate window on the desktop. To create a launcher that appears in the Profile menu of HeadSwap Desktop 0.5.1, use the [Profile API v1 example](../android-desktop-panel/README.md).

## Building and installing

You need JDK 17 and the Android SDK with API 37 and Build Tools 36.0.0. Set `JAVA_HOME` to the JDK and `ANDROID_HOME` to the SDK. Run the command from this example's folder.

```sh
../../android/gradlew -p . :app:assembleDebug
```

On Windows, use the command-line wrapper.

```bat
..\..\android\gradlew.bat -p . :app:assembleDebug
```

The output file is `app/build/outputs/apk/debug/app-debug.apk`. Gradle signs it with the developer's debug key. To publish your own app, set a unique `applicationId` and use your own permanent release key.

```sh
adb devices -l
adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
```

Replace `SERIAL` with your test device's ID from the first command.

## Testing in the app

1. On the phone, launch "HeadSwap Display" from the app list. The main display has ID 0. Tap "Check tap".
2. In the app, choose **Android Desktop**, activate access and connect to CarLife. On the head unit, open the app list and choose "HeadSwap Display".
3. The window on the head unit should show a secondary display ID other than 0. Tapping in this window should increase its counter. The numeric ID may change after disconnecting and starting again.
4. To check a DPI change, stop the session, choose another value under **Settings → Video settings**, then reconnect. To check the base DPI, keep this example out of the **Fix app DPI** list. For apps on that list, Android may report the increased density of the internal buffer.

The tested Activity uses its own context and attached window. It needs no USB, ADB, input or phone screen permissions. [Connection guide](../../INSTALL.md)

## Reference run result

On a dedicated Android 17 / API 37 emulator, the example was built with a certificate different from that of the published HeadSwap 0.4.1 (code 35). From a regular Android Desktop session, the test CarLife client sent a tap on the sidebar shortcut. `DisplayInfoActivity` became active on child display #4 at 128 DPI. Parent display #3 was 1280 × 720 at 128 DPI, and 92 video frames were received. The main display stayed at 420 DPI before launch, during the session and after disconnecting. The check ran over TCP on a test bench. Display numbers apply only to this run.
