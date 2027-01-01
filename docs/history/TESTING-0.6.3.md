# HeadSwap Desktop 0.6.3 test results

The tested APK is the same one attached to the release: **0.6.3, versionCode 46**.

| Check | Result |
| --- | --- |
| Unit tests | 1338 passed, 27 skipped |
| Android Lint | 0 errors |
| APK signature and ZIP alignment | Verified |
| Android 13–17 | 15 checks of first launch, settings and activation service scenarios passed |
| Real device | Activation, restoring the separate desktop service while keeping access, and correct status verified |
| USB head unit emulator | DriveDeck video and reconnecting without a new activation verified |

The Android matrix checks the listed UI and activation service scenarios; it is not a certification of every phone and head unit model.

Release checksums:

```text
921a4f0453a5585184e7df6cb7e33095bdeab8df93fa94fc71ed25e918693aee  HeadSwap-Desktop-0.6.3.apk
7cde71424f2d70b505033ee2e246101bc31c66f8de67493e533d5593817aa356  DriveDeck-HeadSwap-0.6.9-code334.apk
```

DriveDeck 0.6.9 code334 keeps the original app version and updates the HeadSwap adaptation. The signature, the build and reproducing the exact APK from the binary patch were verified.
