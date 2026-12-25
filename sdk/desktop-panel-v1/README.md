# SDK v1 for an independent HeadSwap profile

**Profile API v1 · [HeadSwap Desktop 0.5.1](https://github.com/SadykovIV/headswap_desk/releases/tag/v0.5.1) (also used by NewEra) · Android 13+.** The author ships their own APK, signs it with their own key and decides the launcher's UI, settings and features. The user selects it through **"Profile" on the home screen**. The name **CarBridge** refers to a separate entry in that list. All independent v1 profiles run on the Android Desktop engine. The host manages the parent display, input, app placement, CarLife and the HUD. A full-screen profile draws its own dock and home screen.

**Start here:** [a separate project from scratch, the full API, installation, signing, updates and diagnostics](DEVELOPER-GUIDE.md). [Full-screen working example](../../examples/android-desktop-panel/STARTER.md).

## 1. Register the launcher

Set your own stable package name and a separate exported Activity. The class name is part of the profile identifier. For CarBridge the author declares `MODE_ID=carbridge`; other authors choose their own values. Lowercase Latin letters, digits, dot, hyphen and underscore are allowed, up to 64 characters in total. The same mode name in two APKs does not merge their signatures. If two CarBridge adapters are installed, the user picks the exact component. The app's name and icon on their own do not confirm the publisher.

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <!-- Needed only if the launcher offers a list of installed apps. -->
    <queries>
        <intent>
            <action android:name="android.intent.action.MAIN" />
            <category android:name="android.intent.category.LAUNCHER" />
        </intent>
    </queries>
    <application android:label="My launcher">
        <activity android:name=".PanelActivity" android:label="My desktop"
            android:exported="true" android:resizeableActivity="true"
            android:launchMode="standard">
            <intent-filter>
                <action android:name="com.headswap.desk.action.DESKTOP_COMPONENT" />
                <category android:name="android.intent.category.DEFAULT" />
            </intent-filter>
            <meta-data android:name="com.headswap.desk.component.API_MAJOR" android:value="1" />
            <meta-data android:name="com.headswap.desk.component.PROFILE" android:value="android-desktop" />
            <meta-data android:name="com.headswap.desk.component.MODE_ID" android:value="routeboard" />
        </activity>
    </application>
</manifest>
```

The panel entry supports `standard` or `singleTop`. Keep the regular document mode and task reparenting off. If the author also ships a standalone phone product, give the panel a separate Activity or install a separate APK. The filter above is all a profile needs; no registration as a system `HOME` or USB handler is required.

## 2. Add the contract

The quickest path is to copy the shipped **`headswap-desktop-profile-sdk-v1-dev.aar`** into `app/libs/` of your Android project and add the dependency in `app/build.gradle.kts`. The SDK does not need to be installed on the phone as a separate app.

```kotlin
dependencies {
    implementation(files("libs/headswap-desktop-profile-sdk-v1-dev.aar"))
}
```

For a fully standalone project, use the local SDK ZIP. [Building the library and adding the AAR](BUILDING.md). When developing inside the repository, you can use the library's Gradle project instead of the AAR. Pick one of these paths so the APK does not contain duplicate classes. [Profile sources and Gradle settings](../../examples/android-desktop-panel/README.md) · [Source AIDL v1](src/main/aidl/com/headswap/desk/component/api/IDesktopPanelSession.aidl).

The host creates the child window itself, opens the selected profile's Activity in it and passes a handle to the current session. Get the client from the Activity's Intent. On a new Intent, use the new client; do not keep the Binder between launches. Below, `target` is the exact `ComponentName` from the `MAIN/LAUNCHER` result for the shortcut the user chose.

```kotlin
// Activity field. Shut the executor down in onDestroy().
private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()

// In the current Activity's handlers, session is the client from ProfileSession.from(intent).
openAppButton.setOnClickListener {
    val current = session ?: return@setOnClickListener
    worker.execute {
        if (!current.requestLaunch(target)) runOnUiThread {
            showStatus("Open the profile again or choose another app")
        }
    }
}
allAppsButton.setOnClickListener {
    val current = session ?: return@setOnClickListener
    worker.execute { current.openCatalog() }
}
```

`true` means the request was accepted for further checking against the open window. The host verifies the UID, the current session, the signer and the availability of the target Activity. To be launched, it must have an exported MAIN/LAUNCHER entry with no special permission. A regular panel uses targets with `standard` or `singleTop` mode, the regular document mode, and no Activity reparenting between tasks. A full-screen profile with `PROFILE_CHROME=true` can request a public Activity with `singleTask`. If it is already open on the phone, it continues on the head unit. Leaving the panel or closing the USB session revokes the handle. Inside your Activity you can freely draw the UI and implement your own features with regular Android tools.

### Microphone and voice channel

`CAP_CLOSE_APP` lets a profile offer a control that closes the app in front (`canCloseApp()`, `closeApp()`). NewEra gives it to every full-screen profile; an older version does not announce it.

Four more capabilities are optional: `CAP_SPLIT` and `CAP_SPLIT_STATUS` (two apps side by side), `CAP_EDGE_WORKSPACE` (the dock on another edge) and `CAP_CATALOG_WORKSPACE` (the app list beside the open app). A host that does not support one leaves it out of the capabilities and answers its calls with `false` or `null`. NewEra supports none of them yet, so hide such controls when `canUseSplit()`, `canUseEdgeWorkspace()` or `canUseCatalogWorkspace()` returns `false`.

The SDK separately reserves `CAP_MICROPHONE_INPUT` and `CAP_VOICE_CHANNEL`. In Profile API v1, `canUseMicrophone()` and `canUseVoiceChannel()` return `false`. Separate flags are needed because capturing microphone audio and the head unit having a voice route are different conditions. SDK v1 declares no recording permission, records no audio and opens no audio stream. A profile may show its own voice actions only when the capability becomes available in future versions. Separate consent, choice of source and direction, audio focus, revocation when the session ends, and a policy for calls must be defined before audio methods are added.

## 3. Install and choose the profile

Install the author's APK with the Android system installer. While the head unit connection is stopped, tap **"Profile"** on the home screen, pick the name you want and check the package, Activity, version and certificate SHA-256. Tap **"Use"**. Then connect to CarLife. The host saves the choice for the current Android user. For a regular panel, Home returns to the host catalog. A full-screen profile can expand its own home screen while keeping the navigator window.

If the list shows **"CarBridge · not installed"**, install an APK with the contract above. Standalone CarBridge Offline v0.43 does not declare this entry point. The SDK includes its own examples of a full-screen profile, a regular panel and a HeadSwap music panel. They have separate packages and identifiers. [Example sources and testing](../../examples/android-desktop-panel/README.md).

## 4. Release updates independently

On the phone, open **"Components"**. Each installed package has its own card with the component name, version and the **"Update from APK…"** and **"Remove component…"** actions. For an APK with one profile, the card name comes from the localized `android:label` of its Activity. If one APK exports several profiles, the shared card uses the app name. In the app's `android:description` you can state the publisher and purpose of the adapter. Android confirms replacing or removing the whole APK, including all of its profiles.

The author can add the optional `ProfileContract.META_UPDATE_PAGE` field to the Activity and point it to an HTTPS page with updates for that specific component.

```xml
<meta-data android:name="com.headswap.desk.component.UPDATE_PAGE"
    android:value="https://publisher.example/headunit/releases" />
```

Replace the example address with the publisher's page. The **"Developer update page"** button opens it on tap. The user downloads the publisher's APK and picks the file in the card. Without an address, updating from a file remains. The host checks the package, the current signing certificates, an increasing `versionCode`, the Android version and a compatible Activity. Stop projection before replacing or removing the active component.

Keep the `applicationId`, Activity name, `MODE_ID` and publisher key. Increase `versionCode`, release the APK through your own channel and install the update over the previous one. New screens, grids, favourites and panels inside your own Activity can ship without updating the host. If the signer or profile identity changes, a new explicit choice is required. You never need to share your private key. The prototype discovers installed APKs. A built-in version downloader for third-party profiles and a signed publisher registry belong to the next stage.

## 5. What to check before handing it to users

- The profile is visible on the home screen, and its package and certificate are shown when selecting it. Android Desktop and DriveDeck launch as usual without this APK.
- The parent screen and host buttons appear, with the author's UI in the work area. Open an app from the author's grid and check the return to its home screen or to the host catalog, depending on the profile type. The profile code does not ask for a shared host key, USB rights or wireless debugging.
- Resize your own panel and check that touches land correctly. The phone's main screen keeps its DPI. After the profile closes, the package changes or USB disconnects, a request with the old handle must not open an app.
- A crash, removal or incompatible update of the panel returns the user to the standard catalog. A profile with an unknown major API is not offered. Active projection must not enter a restart loop.

## Full-screen profile with its own UI

A regular panel implements only `DESKTOP_COMPONENT`. To draw your profile's home screen, bottom bar, favourites and other elements, additionally declare two logical flags on the same Activity.

```xml
<meta-data android:name="com.headswap.desk.component.DASHBOARD" android:value="true" />
<meta-data android:name="com.headswap.desk.component.PROFILE_CHROME" android:value="true" />
```

The full-screen window belongs to your APK. The host shows a separate app window over the part of the work area the profile set aside for navigation. The bottom bar height is passed in pixels of the current **head unit screen**. When opening your own grid, keyboard or shade, you can give the whole screen back to the profile, then show the running app again. Set the layout state when opening and when the UI changes. Save the layout settings in your APK.

```java
// Music widget on the left, app on the right, and 39 dp for your own bottom bar.
int dockHeightPx = Math.round(39 * getResources().getDisplayMetrics().density);
session.setDashboardLayout(true, false, true, dockHeightPx);
// Your own grid or shade is open.
session.setDashboardLayout(true, false, false, dockHeightPx);
```

From a worker thread you can also call `sendDashboardAction(ProfileContract.DASH_BACK)` or `DASH_NAVIGATION`. On `false`, keep the profile UI available. The profile itself chooses the labels, icons, spacing and functions of its buttons.

For the music card, the user separately ticks the permission when choosing the profile. Check `session.canUseMedia()`. `getNowPlaying()` returns the title, artist, state and a small cover image of the available media session, or `null`. `sendMediaCommand()` accepts `MEDIA_PREVIOUS`, `MEDIA_PLAY_PAUSE` and `MEDIA_NEXT`. Stop polling when the screen is closed. The profile has no need to request access to all notifications. [SDK sources](src/main/java/com/headswap/desk/component/api) · [Components project](../../docs/DESKTOP-COMPONENT-API.md).
