# Contributing to NewEra

Reports from real cars help most: NewEra is tested on emulators, and every head unit has its own habits. [How we treat each other](CODE_OF_CONDUCT.md) holds for everything here.

## Reporting a fault

1. Look at **Settings → Help** in the app first. Its check finds most faults and leads to the fix.
2. Open an [issue](https://github.com/hp8crn9vmd-code/NewEra/issues/new/choose). Name the car, the phone, the version of Android and of NewEra, and what you did last.
3. **Settings → Help → Send log** makes a ZIP file. The log holds no passwords, contacts or messages, and addresses of devices are shortened. It does name the head unit, the phone and apps that did not open, so look into it before you attach it to a public issue.

Never post a pairing code, a password or a photo that shows other people's messages. Faults that put drivers or their data at risk go the way described in [SECURITY.md](SECURITY.md).

## Changing the code

- Read [How NewEra works](docs/ARCHITECTURE.md), above all **What must stay true**.
- [BUILDING.md](BUILDING.md) says what has to be installed. Then:

  ```sh
  cd android
  ./gradlew :app:testDebugUnitTest :launcher:testDebugUnitTest :desktop-panel-sdk:testDebugUnitTest :app:assembleDebug :app:lintDebug :launcher:lintDebug
  python3 ../tools/qa/check_docs.py
  ```

- One change for one pull request. Say what was wrong, what you changed and how you tried it, and also what you could not try.
- Rules that can be tested without Android stand in small classes of their own (`…Policy`) with unit tests. What depends on Android gets a probe in `android/app/src/androidTest`, which the workflow **Device check** runs on Android 13 to 17.
- A test is never switched off or loosened to get a green run. The same holds for Android lint: what it may leave out stands with its reason in `android/app/build.gradle.kts`.
- All text in the app is English and short. Buttons for the car are at least 72 dp high, those for the phone 48 dp.
- Nothing about a head unit is guessed. A rule for one car needs a log or a picture from that car.
- Passwords, names, numbers and lists of installed apps never go into the log.
- NewEra shows no ads in the car, and no check ever opens a real ad.

Contributions are published under the [GPL-3.0](LICENSE), like NewEra itself.
