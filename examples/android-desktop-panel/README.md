# Android Desktop panel

For your own launcher, start with the [full-screen starter variant](STARTER.md): it has its own dock, an Android app catalog and a music card next to the running app. [Full SDK guide](../../sdk/desktop-panel-v1/DEVELOPER-GUIDE.md).

A profile example for HeadSwap Desktop **0.5.1** (and NewEra), API v1. It has its own package `com.example.headswap.panel`, its own version `1.0` and a single exported `.PanelActivity`. It shows the ID and geometry of its window, the Activity's resource density and a tap counter. On the right is a note taking 30% of the window width. It can be moved to the left, hidden and brought back; the layout is drawn by the author's APK. This is a local UI sample without music or route data. The example declares its own entry point and an Android shortcut visibility query. The "Open app" button shows a local catalog and sends the chosen package and Activity through the session Binder. The project uses the public Android SDK v1 library. Microphone and voice channel capabilities are reserved by the contract for the future. The panel shows that they are unavailable in this host version, does not request microphone permission and does not start recording. It has no permissions, no USB filter, no background services and no dependency on HeadSwap's private interface.

## Build

From the repository root, on a machine with JDK 17 and Android SDK Platform 37:

```sh
./android/gradlew -p examples/android-desktop-panel :app:assembleExampleDebug
```

The output is `examples/android-desktop-panel/app/build/outputs/apk/example/debug/app-example-debug.apk`. This APK is meant for local development. For your own product, set a unique package, release it under your own permanent key and determine compatibility by the API version declared in the manifest. To test publisher independence, sign the example with a key different from the host's; when building APKs on one machine, the standard debug key is often shared between projects.

The `carbridgePreview` variant contains the HeadSwap music panel. Its package is `com.example.headswap.panel.carbridgepreview`, version code 2. The name shown during publisher verification is "HeadSwap music panel". The HeadSwap team wrote the UI and prepared the graphics independently. The original CarBridge Offline is distributed separately by its author.

Build the variant with `./android/gradlew -p examples/android-desktop-panel :app:assembleCarbridgePreviewDebug`. The APK appears at `app/build/outputs/apk/carbridgePreview/debug/app-carbridgePreview-debug.apk` in the example directory. Both variants can be installed at the same time.

The same example can be built against a standalone binary AAR instead of the SDK project. Pass an absolute path in `-PdesktopPanelSdkAar=/path/to/sdk.aar` to the same Gradle command.

## Check

Install [HeadSwap Desktop 0.5.1](https://github.com/SadykovIV/headswap_desk/releases/download/v0.5.1/HeadSwap-Desktop-0.5.1.apk) (or NewEra) and the example APK in the same Android profile. On the home screen, open the "Profile" list, choose "Demo panel", check the offered package, Activity and certificate SHA-256 and tap "Use". It runs on the Android Desktop engine. Connect the head unit. The parent display and the sidebar belong to the host. Inside, the example window should open with a positive display ID. Tap "Check tap", move or hide the note. Tap "Open app", pick an installed shortcut, then return to the standard UI using the host controls. When the chosen component is disabled or removed, the built-in desktop must remain available.

For the music panel, install the `carbridgePreview` variant. Choose CarBridge in the main profile list, confirm the publisher and decide whether to give the profile access to music. Open a navigator in the host workspace and start music in a player. Title, artist and cover art come from the active media session. If the player provides no cover art, the panel uses its own background. At the bottom of the panel are previous track, play or pause, and next track. When there is no data, the panel shows an explanation. The profile reads only the snapshot available to it while its Activity is shown and stops polling when it closes. The navigation window, app selection, and panel position and visibility are controlled by the host.

A regular example for HeadSwap Desktop 0.4.1 with an Android `MAIN/LAUNCHER` filter is [in a separate project](../component-activity/README.md). [Panel contract](../../docs/DESKTOP-COMPONENT-API.md).

## Create your own mode

1. Set your own permanent `applicationId`, full Activity name and display name. For the CarBridge author's adapter this could be "CarBridge". Publish it under your own key and increase `versionCode` with each update.
2. On the exported, resizable Activity keep the action `com.headswap.desk.action.DESKTOP_COMPONENT`, the category `android.intent.category.DEFAULT` and the metadata `com.headswap.desk.component.API_MAJOR=1`, `com.headswap.desk.component.PROFILE=android-desktop`. Set a stable `com.headswap.desk.component.MODE_ID`: `example-panel` in the example; the author's adapter could use `carbridge`. The name sets the user-facing label in the home screen profile list, and the ID identifies the mode within the package.
3. Add the [SDK v1](../../sdk/desktop-panel-v1/README.md) and get `ProfileSession.from(intent)` in `onCreate` and `onNewIntent`. When `canLaunchApps()` returns true, pass the chosen `ComponentName` of a public `MAIN/LAUNCHER` Activity to `requestLaunch`. To return to the standard catalog, check `canOpenCatalog()` and call `openCatalog()`. If the session is unavailable or the request is rejected, keep the panel UI working. A true value confirms the request was accepted, not that another app's Activity was placed.
4. Draw your own UI inside the Activity. The component can rearrange its own elements. Choosing an app from the list goes to the host through the verified session. System Back and Home, launching the chosen task, the display and the transport stay under the host's control. Your own 70/30 layout does not create a second Android window and gives no access to controlling other apps or media sessions.
5. The user installs the APK, checks the package/certificate and selects it through "Profile" on the home screen. Release compatible updates with the same package, class, mode ID and certificate.

The demo panel was written specifically for this example. The published standalone CarBridge v0.43 APK does not declare such an adapter. [Plan for the CarBridge author](../../docs/history/CARBRIDGE-PILOT.md).

The music example and the author's CarBridge profile are installed separately. The Gradle variant name `carbridgePreview` and the old package are kept so the existing example can be updated. The "CarBridge" entry on the home screen refers to the package with a valid `MODE_ID=carbridge`.
