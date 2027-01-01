# How to develop and release a profile for HeadSwap Desktop

A profile is a separate Android app with its own name, UI, settings and signature. After installation it appears in the list of the host: **"Profile" on the home screen** of HeadSwap Desktop, **Settings → Car screen** in NewEra. The user selects it exactly like the built-in modes. The host sources, modifying its APK, the host team's key and registration with the host developer are not needed for this.

This guide is for **HeadSwap Desktop 0.5.1, Profile API v1, Android 13+**. v1 profiles also work with the 0.5.0 preview. The API number, the host version and your profile APK version change independently. All external v1 profiles use the Android Desktop engine; they do not replace DriveDeck or Samsung DeX.

## 1. From an empty folder to an installed profile

Download the [Profile SDK v1 kit](https://github.com/SadykovIV/headswap_desk/releases/download/v0.5.1/HeadSwap-Profile-SDK-v1-dev.zip) and [HeadSwap Desktop 0.5.1](https://github.com/SadykovIV/headswap_desk/releases/download/v0.5.1/HeadSwap-Desktop-0.5.1.apk) (or NewEra). On the computer you need JDK 17, Android SDK Platform 37 and Platform Tools (`adb`); the easiest way is to install them through Android Studio. Set the JDK path in `JAVA_HOME` and the Android SDK in `ANDROID_HOME`. The Gradle Wrapper is included in the kit. The first build downloads Gradle and the Android Gradle Plugin. The phone needs Android 13 (API 33) or newer.

**The shortest path:** unpack the ZIP into a `headswap-sdk` directory, go into it and run the commands below. Python 3.8+ is needed only to create the project; the ready example builds without Python. Substitute your own unique package, identifier and visible name. Leave the `CarBridge` name and the `carbridge` ID to their author.

```sh
python3 tools/new_profile.py ../RouteBoard --package org.example.routeboard --mode routeboard --name "My desktop"
cd ../RouteBoard
./gradlew :app:assembleDebug
adb devices -l
adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
```

On Windows, from PowerShell use `py -3` instead of `python3` and `.\gradlew.bat :app:assembleDebug`. Replace `SERIAL` with the device from `adb devices -l`. Install the host APK on the same phone if it is not there yet. The first installation can also be done with the regular system installer from the APK. The script creates a **new directory**, keeps your project separate from the SDK and leaves a single app variant inside (`debug`/`release` are build types). It does not write a signing key and does not change files of another project.

On the phone, stop the connection and the head unit wait; in the host app open **"Profile" → "My desktop"**. Check the package name and certificate fingerprint against your APK and tap **"Use"**. If needed, tick access to player information. Activate the host the usual way and connect the car or the CarLife HeadUnit Emulator. Expected result: the home page and bottom buttons of **your** APK appear on the head unit screen. Open the catalog and choose one of the installed apps: its window should accept touches while the dock stays available. Disconnect and reconnect the head unit; the profile should start a new session.

**If you only need a sample:** from the root of the unpacked ZIP run `./gradlew :app:assembleStarterDebug`. Output: `app/build/outputs/apk/starter/debug/app-starter-debug.apk`; the list name is **"Starter desktop"**. In the same kit, `:app:assembleExampleDebug` builds a minimal panel and `:app:assembleCarbridgePreviewDebug` builds the HeadSwap music example (historical build name). These are three separate examples. Android Studio can open the ZIP root or the created `RouteBoard` as a regular Gradle project.

## 2. Who is responsible for the screen

| You do in your APK | The host does |
| --- | --- |
| Home screen, catalog, icons, favourites, widgets, animations, themes and settings | Creates the head unit display and manages its lifecycle, video, input, USB/CarLife and the instrument cluster |
| Choose the public app the user wants to open | Checks the request and places the real app in a separate child window |
| Draw your own dock and pass the work area sizes | Reserves space for the dock, resizes the app window, keeps the task while the home page is shown |
| Show the cover, title and player buttons with the user's consent | Reads the current available media session and sends it supported commands |

A small panel can use the host's standard navigation. A full-screen profile draws its own buttons and catalog. It remains a regular Activity of your APK: through this SDK you cannot request a display address, inject code into the host, or get access to the microphone, USB, raw input or all notifications.

## 3. Connecting an existing launcher

If the launcher already exists, move its screen into a separate resizable Activity or Android flavor. Use a separate `applicationId` if the original app and the profile must install side by side. Move the views and your data model into the profile Activity, and route the "open app", "back" and layout change actions into the public SDK. No USB handler, system overlay or projection service of your own is needed. The standalone phone Activity can be kept separately.

1. Copy `libs/headswap-desktop-profile-sdk-v1-dev.aar` from the ZIP into **`app/libs/`** of your project. In the `app/build.gradle.kts` dependencies add `implementation(files("libs/headswap-desktop-profile-sdk-v1-dev.aar"))`. The ZIP sources already include the AIDL for reading; there is no need to compile the same interface again in the app next to the AAR. The prebuilt library adds no permissions, Activities or services.
2. Keep the `applicationId`, entry point class and `MODE_ID` constant. `MODE_ID` starts with a lowercase Latin letter or digit and matches `[a-z0-9][a-z0-9._-]{0,63}`. The visible name can be localized and changed. For a regular profile the list entry comes from the Activity label; the app name and `android:description` are useful in "Components".
3. Add the profile entry to the manifest. The example below is for a full screen with your own dock. For a small panel, omit `PROFILE_CHROME`; for a panel without music and separate layout, you can omit both `DASHBOARD` and `PROFILE_CHROME`.

```xml
<activity android:name=".PanelActivity" android:label="@string/app_name"
    android:exported="true" android:resizeableActivity="true" android:launchMode="standard">
    <intent-filter>
        <action android:name="com.headswap.desk.action.DESKTOP_COMPONENT" />
        <category android:name="android.intent.category.DEFAULT" />
    </intent-filter>
    <meta-data android:name="com.headswap.desk.component.API_MAJOR" android:value="1" />
    <meta-data android:name="com.headswap.desk.component.PROFILE" android:value="android-desktop" />
    <meta-data android:name="com.headswap.desk.component.MODE_ID" android:value="routeboard" />
    <meta-data android:name="com.headswap.desk.component.DASHBOARD" android:value="true" />
    <meta-data android:name="com.headswap.desk.component.PROFILE_CHROME" android:value="true" />
</activity>
```

For the entry Activity, use `standard` or `singleTop`, the regular document mode and task reparenting off. Do not require a restricted permission to launch the Activity. To show a list of programs, declare `MAIN`/`LAUNCHER` in `<queries>`, as in the included example. Get exact `ComponentName`s from the `queryIntentActivities` results; a package name alone is not enough. `QUERY_ALL_PACKAGES` is not needed for such a catalog. [Android app visibility](https://developer.android.com/training/package-visibility/declaring).

## 4. Session, lifecycle and launching apps

Get `ProfileSession.from(intent)` in `onCreate`. In `onNewIntent`, call `setIntent(newIntent)`, replace the reference and discard async results of the previous session. `null` is normal when the Activity is launched on its own or with an incompatible host: show "Open the profile through the host app" and keep local settings working. Do not save the Binder to disk or pass it to services or another APK. In `onStop`, stop timers and player polling; in `onDestroy`, release resources. Save your own favourites and app identifiers, not window handles.

Make session calls on a worker thread and update the UI on the main thread. `true` from a command means the host accepted the request for processing; the app may still not open. On `false`, keep the catalog available. The host checks the active profile, UID, signature, visibility and whether the launch is allowed; after a USB disconnect the old client is no longer valid. For automatic restore, first wait for `onResume` and an accepted `setDashboardLayout`, then send a single request. Cancel a pending restore on a manual choice, Home and leaving the screen. Do not loop until you get `true`.

| `ProfileSession` call | What it checks and returns |
| --- | --- |
| `getApiMajor()`, `supports(bit)` | The version and one known capability per call. For a combination of several bits, use separate checks. |
| `canLaunchApps()` / `requestLaunch(component)` | Opens the chosen exported `MAIN/LAUNCHER` Activity with no special permission. A regular profile supports `standard` and `singleTop`. A full-screen profile may use `singleTask`; an app that is already open on the phone then continues on the head unit. |
| `canOpenCatalog()` / `openCatalog()` | Requests the host catalog. For your own grid, draw it in your Activity. |
| `canUseProfileChrome()` / `setDashboardLayout(musicVisible, musicOnRight, targetVisible, dockHeightPx)` | Controls the map area relative to the profile UI. `targetVisible=false` expands your Activity while keeping the app task. |
| `getAppStatus()` | With `CAP_APP_STATUS`: `APP_NONE`, `APP_OPENING` or `APP_OPEN` for this profile's app area, never which app it is; `-1` if unknown. Call it at most once per second while the profile believes an app is open. |
| `canCloseApp()` / `closeApp()` | With `CAP_CLOSE_APP`: ends the app in front in this profile's app area, like swiping it away from the recent apps of the phone; other open apps stay open. Unlike a command it returns when Android has answered, so call it on a worker: the package if this profile opened the app, `""` for any other app, `null` if nothing was closed. Hide the control when `canCloseApp()` is `false`. |
| `sendDashboardAction(action)` | `DASH_BACK` requests Back for the target window; `DASH_NAVIGATION` returns the app area to the host's navigation; `DASH_PHONE_TOGGLE` requests the phone screen action according to its settings and with confirmation. |
| `canUseMedia()` / `getNowPlaying()` | Metadata for the visible music card, or `null`. Access does not guarantee that music is playing right now. |
| `sendMediaCommand(command)` | `MEDIA_PREVIOUS`, `MEDIA_PLAY_PAUSE`, `MEDIA_NEXT`. `false` means the command was not sent. |

## 5. Layout, DPI and touches

Read the size from `resources.displayMetrics` of the **profile Activity on the head unit** and measure its container after layout. Do not use the phone's physical screen metrics and do not change its `wm density`. The profile screen belongs to your APK; the running program's window is shown on top only within the assigned rectangle. With `musicVisible=true`, the host gives the card 30% of the width on the chosen side; `false` gives the width back to the app. The dock height is set in head unit display pixels: for example `round(46 * resources.displayMetrics.density)` for 46 dp. In this version the host limits the reserve to at most 128 dp (96 dp up to NewEra 0.0.66) and at most one fifth of the screen height, even if the profile asked for more.

Use a single computed size for both your panel and `setDashboardLayout`. When opening the catalog, toggle `targetVisible` without restarting the map. When sizes change, apply a new layout rather than scaling the finished screen. For the dock, keep a comfortable tap area, centre the drawing inside it and scale it equally on both axes. Measure the clock and battery by their text; give the remaining space to indicators. Test a wide head unit and 4:3. [Android Activities in resizable windows](https://developer.android.com/develop/ui/views/layout/support-multi-window-mode).

## 6. Music, voice and the instrument cluster

For the music card, the user separately ticks the permission when choosing the profile. The host itself must have access to the active media session. When `canUseMedia()` is true, read `getNowPlaying()` at a moderate rate, only while the panel is visible. Show the title, artist, state and an optional cover (up to 192 × 192 px); on `null`, clear the information. Send commands on user taps. Do not keep a listening history without a separate feature the user knows about.

The microphone and voice channel are reserved independently: in API v1 `canUseMicrophone()` and `canUseVoiceChannel()` return `false`, and there are no methods for recording or exchanging audio. `CAP_VOICE_SEARCH` with `DASH_VOICE_SEARCH` is announced only to the launcher that is part of NewEra: it starts or ends the voice search of the host, and the profile receives neither sound nor words. The profile does not subscribe to raw notifications through the SDK, does not replace the HUD channel and does not intercept system keys. A navigation app can be shown live in a child window. The car's instrument cluster and HUD are served by the host separately from the profile UI.

## 7. Updating, signing and removal

The user installs the first APK the usual way. After installation, a card with the installed component's name, version and package appears in **"Settings" → "Components"**. If one APK provides several profiles, there is one card per package: Android installation and removal apply to the whole APK.

Create **your own permanent key** for distributing Android APKs. For a trial local install, a debug signature is enough. For a public release, in Android Studio choose **Generate Signed Bundle / APK → APK**, your keystore and the release configuration. Keep the private key separate from the repository. Give the user the certificate SHA-256 through a channel they know, and the file SHA-256 to verify the download. These are two different values. You can check the certificate of a finished file with a command from the Android SDK Build Tools:

```sh
apksigner verify --verbose --print-certs profile-release.apk
```

For an update, keep the package, class, mode ID and certificate, and increase **`versionCode`**. Changing `versionName` alone is not enough. Publish the signed APK and the version. If you want to show a link in the card, put `com.headswap.desk.component.UPDATE_PAGE` on the Activity with the HTTPS page of **this particular APK** as its value. The link is optional: it leads to the author's page. It is not an auto-update catalog and does not start a background install.

The user stops projection of the chosen component, taps **"Update from APK…"**, picks the file and confirms the installation in Android. The host checks the package, the set of current signers and a higher version code; if they do not match, the system installer does not open. For removal, the **"Remove component…"** button opens a separate system dialog. Cancelling leaves the app in place; removing the whole APK removes its profiles from the list. If the key is lost, the user has no regular way to update the installed copy from this card under a different signature. [Signing Android releases](https://developer.android.com/studio/publish/app-signing).

## 8. If something goes wrong

| Symptom | What to check first |
| --- | --- |
| The profile is not in the list | A compatible host, the same Android user, the package installed and enabled; the `DEFAULT` filter, metadata on the Activity, integer major `1`, the case of the ID. Check the **merged manifest** of the built APK. |
| `ProfileSession.from()` returned `null` | The Activity was opened directly or with a stale intent. Open it from "Profile" in the host app and take a new client after reconnecting. |
| An empty area is shown after selection | Wait for the container size and an accepted layout. Show your own grid while there is no target. Check the exact launcher component; for a warm `singleTask`, look at the dialog on the head unit. |
| No track, or a button did not work | Check the separate consent for the profile, the host's media session access, the music panel visibility, an active player and support for the specific command. |
| A touch lands in the wrong place or the map covers the dock | Compare the real Activity size, its `density`, `dockHeightPx`, the music panel side and `targetVisible`. Do not compute coordinates from the phone. |
| "Update from APK…" refuses | Stop the active projection, check the `applicationId`, the current certificate and the new `versionCode`; if Android asked for an install-source permission for the host app, the user decides. |

Before handing it to others, test cold and repeated connection, choosing among several profiles, the state when the SDK refuses, Home/Back and touches in a live window, two geometries and DPIs, no player, denied music access, an update under the same key, and cancel/confirm removal. Make sure the regular Android Desktop brings back the standard UI after a profile change and that the phone screen scale did not change.

## 9. What is in the kit and how to rebuild the SDK

`libs/` contains the prebuilt AAR; `sdk-source/` the corresponding Android library sources and tests; `api/` the AIDL for reference; `app/src/` the three example APK sources; `tools/new_profile.py` creates a standalone project with your identity. `SHA256SUMS.txt` lists the ZIP contents except the checksum file itself. On macOS/Linux you can verify it with `shasum -a 256 -c SHA256SUMS.txt`. The distribution terms for the HeadSwap/SDK sources and examples are in the included `LICENSE` (GPLv3). The CarBridge APK and other authors' resources are not part of the SDK.

To rebuild the AAR itself and run its tests from the ZIP, run `./gradlew -p sdk-source assembleRelease testDebugUnitTest` (Windows: `.\gradlew.bat -p sdk-source assembleRelease testDebugUnitTest`). The built library will be in `sdk-source/build/outputs/aar/`. When you change your panel, rebuild your APK: the host does not need rebuilding.

### Notification entry (optional capability 64)

A visible panel can call `getNotificationStatus(true)` about once per second. The returned Bundle contains `enabled`, `connected`, and `count`; it never contains notification text or PendingIntents. Hide the panel's native entry when `enabled` is false. Call `getNotificationStatus(false)` when the entry is hidden or the Activity pauses. While a native entry refreshes its visibility, the host hides its duplicate floating handle; a stale visibility lease expires automatically.

Call `openNotifications()` only after a click on that entry. The host displays its own notification shade on the current HU display. Card actions remain entirely in the host: only current same-user Activity PendingIntents are accepted, and the target receives a managed fullscreen window with Back/Home controls. Unknown/older hosts return no notification capability, so components must retain their previous UI without attempting the new IPC methods. Installing this SDK does not itself add a notification button to a third-party component; its author wires the native control.
