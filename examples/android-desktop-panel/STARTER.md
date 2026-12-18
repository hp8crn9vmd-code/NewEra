# Android Desktop full-screen profile

The `starter` variant shows a minimal desktop with its own bottom row of buttons. The project has two parts. `PanelActivity.java` connects to HeadSwap (and NewEra) through the public SDK and manages the lifetime of that connection. `StarterScreen.java` builds the UI and gets the list of available app shortcuts from Android. The example was developed independently for HeadSwap.

### Build and install

From the root of the unpacked SDK kit, with JDK 17, Android SDK Platform 37 and Build Tools 36.0.0, run the command for your OS.

```sh
./gradlew :app:assembleStarterDebug
```

```bat
gradlew.bat :app:assembleStarterDebug
```

Install `app/build/outputs/apk/starter/debug/app-starter-debug.apk` into the same Android user profile as [HeadSwap Desktop 0.5.1](https://github.com/SadykovIV/headswap_desk/releases/download/v0.5.1/HeadSwap-Desktop-0.5.1.apk) or NewEra. Open **Profile → Starter desktop**, check the publisher and confirm the choice. To test the track card, give separate consent for music. Open a head unit session. In the source repository, use `./android/gradlew -p examples/android-desktop-panel :app:assembleStarterDebug` instead of the command above.

| Identifier | Value |
|---|---|
| APK | `com.example.headswap.panel.starter` |
| Activity | `com.example.headswap.panel.PanelActivity` |
| MODE_ID | `open-dashboard-starter` |
| SDK client class | `com.headswap.desk.component.api.ProfileSession` |

### Check on the head unit

1. On the home screen, pick an installed app by name and package. The host opens its window next to the panel. For an app with a single Android window, the host may ask to confirm moving it from the phone.
2. Tap **Home**. The profile's own list appears. **Head unit catalog** opens the host's built-in catalog. **Back** passes the request to the active window.
3. Tap **Music** to hide or show the card, and **Side** to swap sides. With music consent and an active player, the card shows the real track. The **Play / pause** button sends the request to the player.
4. End the session and reconnect. The Activity receives a new `ProfileSession` object. When the session is unavailable, the screen shows an explanation. **Home** repeats the check once the connection is back.

### Adapt

The `app/src/starter` directory holds the Activity, the UI and the extra `DASHBOARD` and `PROFILE_CHROME` metadata. The main action, category and API version are declared in `app/src/main/AndroidManifest.xml`. When creating your own app, set a unique `applicationId`, `MODE_ID` and display name. Record the Activity name and keep the signing key for updates.

Once the Activity appears on the child display, call `setDashboardLayout(musicVisible, musicOnRight, targetVisible, dockHeightPx)`. The example reports the measured height of its dock in physical pixels of the current window. With `targetVisible = false`, the host expands the author's UI while keeping the task that is already running. Until the first frame appears, the host may reject the request. The example retries the current layout several times and offers a manual retry.

To launch an Activity, pass the exact `ComponentName` from the results of a `MAIN/LAUNCHER` query. A returned `true` means the request was queued. The host confirms the app placement. All calls run on a worker thread. After `onStop` the app stops polling the player and discards the results of stale requests.

Each operation's availability is checked separately through `canUseProfileChrome()`, `canLaunchApps()`, `canOpenCatalog()` and `canUseMedia()`. For the music card, the user's consent in the host app is enough. The profile requests no Android permissions and adds no virtual displays, USB handlers or background services.
