# Building NewEra

NewEra is based on **HeadSwap Desktop 0.6.13 (versionCode 56)**. Its own version stands in `android/app/build.gradle.kts`. DriveDeck and CarBridge are no longer offered; the built-in Android Desktop is the default. [What changed in each version](CHANGELOG.md).

Building the APK requires JDK 17 or newer (CI uses JDK 21) and the Android SDK with API 37 and Build Tools 36.0.0. Set `JAVA_HOME` to the JDK and `ANDROID_HOME` to the SDK. Gradle downloads dependencies on the first run. The repository includes Gradle Wrapper 9.8.0. Its file and the sum of the Gradle it downloads are compared with what Gradle publishes each time the code is checked.

CarLife head-unit authentication needs the head-unit RSA key at build time. Pass it as the `CARLIFE_HU_AUTH_KEY` environment variable; in CI it comes from the repository secret `MY`. The key is never stored in the source.

From the project root on Linux or macOS, run:

```sh
cd android
./gradlew :app:assembleDebug :app:testDebugUnitTest :launcher:testDebugUnitTest :app:lintDebug :launcher:lintDebug
```

On Windows, the commands are the same; use `.\gradlew.bat` instead of `./gradlew`. The installable file is written to `android/app/build/outputs/apk/debug/app-debug.apk`. To check the signature, run `apksigner verify --print-certs app-debug.apk` from the APK's folder. `apksigner` is part of Android Build Tools.

Gradle signs debug APKs with a local key. Android only allows updating an installed package with a compatible signature, so keep your key for future updates.

To test USB audio and panel control on a dedicated Android 13–17 emulator, also build `./gradlew :app:assembleDebugAndroidTest` in the `android` folder. Install the regular and the test APK on that emulator. Replace `emulator-5554` with its ID from `adb devices`.

```sh
adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s emulator-5554 shell am instrument --no-hidden-api-checks -w -e probe audio com.newera.app.test/com.headswap.desk.qa.CompatibilityProbe
python3 ../tools/qa/panel_probe.py --serial emulator-5554
```

`probe audio` checks a music tone and a navigation tone from another UID, and that alarm audio is excluded. The panel script measures the internal display going ON → OFF → ON. It also checks that the screen comes back when the link is lost and when the timer is not extended. `INSTRUMENTATION_CODE: -1` means the check passed. The test APK is not part of the build for drivers.

## The release build and the check on real Android

The release leaves out the parts of the libraries that nothing uses (R8, `android/app/proguard-rules.pro`). NewEra itself and the two protocol libraries stay whole, because much of them is started by name, and names are not changed, so the log of a phone stays readable. A library that finds its own parts by name needs a rule there: a missing part shows only when the app runs, and only in the release build. `android/app/src/main/baseline-prof.txt` names the code Android compiles ahead of time. Android does that in a night on the charger; the activation asks for it at once (`PhoneActivationPolicy.settleCommand`).

Therefore the workflow **Device check** starts real Android systems (13 and 15, and 17 for the probes) and runs `tools/qa/device_check.py`: the update from inside the app, the download after a lost connection, the probes against the debug and the release build, a real pairing with wireless debugging, the whole first activation on a phone where nothing is switched on yet, once with the code typed and once with NewEra reading it, the return after an update and a restart without Wi-Fi, the start of the ads as the public demo app, the drive time after NewEra was removed and installed again, and size, start time, memory and processor time against a published release. Run it after a change of the rules, of a library or of the update. The update from one published version to the next (`from`, `to`) runs once, by hand, right after a release and before the file of the older version is taken down. `./gradlew :app:assembleRelease :app:assembleReleaseAndroidTest -Pprobe` builds the release and the test APK that belongs to it.

## Release signing

CI builds a signed release APK when these repository secrets are set: `KEYSTORE_BASE64` (the keystore, base64-encoded), `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. To sign locally, create `~/.android-keys/headswap-release.properties` with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`, then run `./gradlew :app:assembleRelease`.

## The workflows

| Workflow | When | What |
| --- | --- | --- |
| **CI** | every pull request, and `main` | links of the documents, Gradle wrapper, unit tests, Android lint, debug APK, signed release APK |
| **Device check** | a change of the probes or of the workflow, and by hand | real Android systems, see above |
| **Release** | by hand | the signed candidate, and with **Publish** the release |
| **Emulator** | a change below `emulator/` | the head unit for the computer |

Actions of others are named by the commit, not by a version that can be moved: the release is signed in the same jobs.

## Publishing a release

Raise `versionCode` and set `versionName` in `android/app/build.gradle.kts`. Run **Release** on the candidate branch with **Publish** cleared. Enter the new version and the previous published version to check that the signed APK uses the same signing certificate and has a higher version code. The workflow runs the unit tests, first activation on Android 13, 15 and 17 with the code typed and with NewEra reading it, and the activation, picture and sound probes. The signed candidate is available as a workflow artifact.

After the checks pass and the change is merged, run **Release** from `main` with **Publish** selected and the same version inputs. The workflow creates the tag and release after verification. It uses `docs/release-notes/<version>.md` for the release notes and attaches `NewEra-<versionName>-com.newera.app.apk` and `SHA256SUMS.txt` for the in-app updater.

## Embedded-window support (reserved)

NewEra no longer offers DriveDeck or CarBridge. The embedded-window service, its `signature`-level permission and the shared sources in `tools/drivedeck-companion/shared` stay in the app because they are the base for a future NewEra launcher. The DriveDeck patch kit in `tools/drivedeck-companion` is kept for reference only and is not built or released.

## Component updates

Every supported package is listed explicitly in `DesktopComponent`. For DriveDeck, publish a file named like `DriveDeck-HeadSwap-0.6.9-code334.apk` in the GitHub Releases of the HeadSwap repository. It can be part of a regular `vX.Y.Z` release or a separate `component-drivedeck-334` release. The catalog picks the highest compatible build number regardless of the app version, including published prereleases. The APK must carry the HeadSwap signature and a versionName and versionCode that match the file name. GitHub provides the size and SHA-256 digest; the catalog hides files without them, drafts and third-party links.

After installing both APKs and the test APK on a disposable emulator, run `adb -s emulator-5554 shell am instrument -w -e probe components com.newera.app.test/com.headswap.desk.qa.CompatibilityProbe`. This check confirms that installing a foreign package, a duplicate version or a file with a wrong checksum is refused. For an end-to-end check, update the previous DriveDeck from Components through Android's system installer and confirm that the saved app selection is kept.

Both APKs compile the window scaling formula and the touch buffer from shared sources in `tools/drivedeck-companion/shared`. `MotionDispatchBuffer` coalesces stale moves while preserving gesture boundaries and command order. The `desktopRenderConfig()` (11) and `appRenderConfig()` (12) transactions pass the parameters of the current display and the selected app; older hosts use the compatible previous calculation. Since HeadSwap Desktop 0.6.3, the head unit notification shade is temporarily disabled by a shared flag: the presence of notification methods in the companion does not enable it. The pairing notification on the phone and data sent to the instrument cluster work independently.

## Contents

NewEra is based on HeadSwap at revision `77dc69c`, via HeadSwap Desktop 0.6.13, with the CarLife protocol layer from [CarLifeProtocolSDK](https://github.com/hp8crn9vmd-code/CarLifeProtocolSDK). The Android app source is distributed under GPL-3.0. Licenses for the scrcpy, Kadb and Shizuku libraries are in `android/app/src/main/assets/dex/`, and licenses for the Golos Text and JetBrains Mono fonts are in `android/app/src/main/assets/licenses/`. Rights to the original DriveDeck app remain with its owner. The ad packages of Unity LevelPlay, Unity Ads, InMobi and Google Play services are downloaded at build time, are proprietary and keep their own terms: [docs/ADS.md](docs/ADS.md). [License](LICENSE) · [Original HeadSwap revision](https://github.com/YegorkaPomidorka/headswap/commit/77dc69c)
