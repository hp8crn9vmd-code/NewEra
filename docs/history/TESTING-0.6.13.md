# HeadSwap Desktop 0.6.13 testing

A single `com.headswap.desk` build, `versionCode 56`, was tested with DriveDeck 0.6.9 (334) on five Android 13–17 emulators (API 33–37). All five checks passed on every version: first run, settings, activation behaviour, surface timestamps and media stream sync. On Android 13 and 17 a real ADB activation was also performed: `HEADSWAP_READY` was received, "Re-activate" appeared on the third page, and the "Finish setup" button returned the user to the home screen. No phone or car was used in this testing.

## What was measured

One flash on an Android surface and one PCM pulse are generated from a shared monotonic timestamp. The frame passes through EGL, the app's AVC encoder, the CarLife transport and the receiver's AVC decoder. On the receiver, the difference between the bright frame appearing in the decoder and the matching audio packet arriving is measured. A positive value means the audio arrived before the picture. All numbers below are medians of six pairs, in milliseconds.

In all three runs, 85 ms of delay was added to the video channel only. In the first run audio is sent immediately; in the second, automatic playout sync is on. The third, independent run uses the receiver offset measured in the second. Automatic mode is not told the delay in advance. The "At output" column shows the skew before decoding in automatic mode. The two right-hand columns give the median absolute error.

| Android | Audio immediately | Automatic | At output | With receiver offset |
|---|---:|---:|---:|---:|
| 13 | 180 | 77.5 | 13.5 | 5 |
| 14 | 179.5 | 76 | 11 | 4.5 |
| 15 | 178.5 | 76.5 | 10.5 | 5 |
| 16 | 179.5 | 77.5 | 8.5 | 5 |
| 17 | 177.5 | 79.5 | 10 | 6 |

These measurements do not include the time to show the frame on a physical display, processing in the car's amplifier, or Bluetooth audio. The head unit does not report the real frame presentation time back to the app. If, after automatic alignment, CarLife audio on a particular head unit still runs ahead of the picture, you can set a measured offset for that model and connection type in **Settings → Audio → Audio sync**. It defaults to zero.

## What else was checked

- Clean first run with DriveDeck: the second step shows the permissions of both apps and both debugging settings; the third contains the choice of method and the activation actions. Going back to the previous page and restoring after the screen is recreated are checked.
- Settings: on narrow screens with enlarged font, help, audio options, separate phone-screen control and going back are checked.
- For USB and wireless transports, the tests stall writing a video frame for 1.5 seconds. Dropping of stale frames, resuming from a key frame, and no accumulated audio after recovery are checked. Other tests cover a still picture, a slow encoder start, pause and session changes.
- App unit tests: 1388 passed, 27 skipped, no failures. All 7 component SDK tests passed. Android Lint: 0 errors, 159 warnings. The APK signature matches 0.6.3; file checksums are published in the release.

Measurement code: [AvPlayoutProbe.kt](../../android/app/src/androidTest/java/com/headswap/desk/qa/AvPlayoutProbe.kt). Queue and clock checks: [TransportTest.kt](../../android/app/src/test/java/com/headswap/desk/link/TransportTest.kt) and [DesktopAvTimelineTest.kt](../../android/app/src/test/java/com/headswap/desk/link/DesktopAvTimelineTest.kt).

To reproduce on a dedicated emulator, build `:app:assembleDebug` and `:app:assembleDebugAndroidTest`, then install both APKs and the adapted DriveDeck. Run the checks one at a time; concurrent software encoders on the computer affect the measurements. Example command (`SERIAL` is the ID of the target emulator):

```sh
adb -s SERIAL shell am instrument --no-hidden-api-checks -w -e probe av-playout com.headswap.desk.test/com.headswap.desk.qa.CompatibilityProbe
```

For the UI checks, replace `av-playout` with `first-run`, `settings` or `activation-flow`; for the capture timestamp check, use `surface-timing`.
