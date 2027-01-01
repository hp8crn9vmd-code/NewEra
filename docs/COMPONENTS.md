# How to connect your own app to HeadSwap Desktop

To show a separate window on the head unit, release a regular Android app, sign it with your own key and open it from the Android Desktop catalog. The user will see its UI on the head unit and can pin it to the sidebar. This way you can ship your own player, a diagnostics screen or a panel prototype for Android Desktop.

**The component platform belongs to HeadSwap.** In HeadSwap Desktop 0.5.1 (and NewEra), an independent developer can declare their Activity as a profile. On the home screen the user opens "Profile" and sees HeadSwap's own modes, CarBridge and other installed panels. The host keeps the parent screen, buttons and input, while a launcher can implement its own grid, favourites and panels and ask the host to open a chosen program. CarBridge uses only our Android Desktop engine. The DriveDeck and Samsung DeX profiles keep their own launch paths. [SDK v1 and step-by-step integration](../sdk/desktop-panel-v1/README.md) · [Download SDK v1](https://github.com/SadykovIV/headswap_desk/releases/download/v0.5.1/HeadSwap-Profile-SDK-v1-dev.zip) · [CarBridge plan](history/CARBRIDGE-PILOT.md).

| What the author wants to do | What is available |
| --- | --- |
| Show their own Activity on the head unit | Supported in Android Desktop since 0.4.1. Installed through the system installer. |
| Add an app to DPI correction | Already works. The user adds the package through "App scaling". This is an output setting, separate from installation. |
| Release their own profile with a launcher | SDK v1. The profile is chosen on the home screen. The host verifies the package and certificate and opens the panel inside its own desktop. |
| Open an installed app or the standard catalog from their launcher | SDK v1 has the `requestLaunch` and `openCatalog` requests. The calling UID and the current window are verified for them. |
| Place another app's navigator next to their widget | Next stage. The host will need a contract for layout and control of nested windows. |

## Who owns the UI and the session

| Part of the system | Owner and responsibility |
| --- | --- |
| HeadSwap core | CarLife negotiation, creating and ending the session, the encoder, virtual display sizes and density, audio, touches, keyboard and instrument cluster subscriptions. |
| Android Desktop host in HeadSwap | The parent Activity, the system Home and Back buttons, the catalog, publisher verification and component launch. If the panel is removed or crashes, it shows the built-in catalog in the same session. |
| CarBridge profile | An independent APK by its author. Through API v1 the launcher requests opening an allowed Activity. It can already lay out its own elements 70/30. Laying out a live navigator together with the host's music card will need the next stage. |
| NewEra Launcher | Part of the NewEra APK, in the module `android/launcher`. It uses the same API v1 as an independent profile, so it is also a complete example of one. [Details](NEWERA_LAUNCHER.md). |
| DriveDeck and Samsung DeX profiles | Their selection, launch and permissions stay independent. The Android Desktop component is not activated for them. |

## Launch your first screen in Android Desktop

1. **Take the minimal example** from the `main` branch or create an Android project with one Activity. The example has no dependency on HeadSwap, no background service and no USB permission. The example was added after the 0.4.1 release and works with its public APK. [Sources and build commands](../examples/component-activity/README.md).
2. **Choose your own identifier and signature.** For a distributed APK, set your own stable `applicationId`, use a permanent publisher key and increase `versionCode` with each update. The author's package installs alongside HeadSwap and DriveDeck. A debug build is enough for testing the example locally. [Signing Android apps](https://developer.android.com/studio/publish/app-signing).
3. **Make the entry point visible.** Export one enabled Activity with `android.intent.action.MAIN` and `android.intent.category.LAUNCHER`, and allow resizing with `android:resizeableActivity="true"`. Do not require a restricted permission on this entry point. HeadSwap discovers launchable Activities and re-checks the export, the permission and that the entry point belongs to the package before launching. [App discovery in 0.4.1](https://github.com/SadykovIV/headswap_desk/blob/v0.4.1/android/app/src/main/java/com/headswap/desk/desktop/AndroidDesktopActivity.kt#L254-L274) · [Entry point check](https://github.com/SadykovIV/headswap_desk/blob/v0.4.1/android/app/src/main/java/com/headswap/desk/desktop/DesktopAppPane.kt#L130-L155).
4. **Install the app and test it through the head unit.** On a phone with Android 13 or newer, install HeadSwap Desktop 0.5.1 (or NewEra) and your APK. Choose the Android Desktop profile, activate access the usual way and connect to a head unit or a USB CarLife emulator. Open the catalog on the head unit, then your app. The example shows the display number and window density. When launched through the head unit, the number must be positive. Tap the example's button, press Back, and open it again from the catalog. [Installing and activating the app](../INSTALL.md).
5. **Check the lifecycle.** During projection, switch to another app and come back. Reconnect USB. The app should restore its own state. Display numbers may change between sessions. If you changed the resolution or DPI in the host app, start a new session and compare the window data. Read the UI size through the Activity context on the head unit. The phone's original system DPI must be preserved. [Android and multiple displays](https://developer.android.com/develop/ui/compose/layouts/adaptive/support-connected-displays).

For diagnostics from a workstation, you can separately check whether the entry point is registered. Substitute your test device's serial number and your package name. The example's package name is shown below.

```sh
adb -s "$SERIAL" shell cmd package resolve-activity --brief \
  -a android.intent.action.MAIN -c android.intent.category.LAUNCHER com.example.headswap.displayinfo
```

The command should return the example's component `com.example.headswap.displayinfo/.DisplayInfoActivity`. The actual launch is checked by tapping in the host catalog. Launching via `adb shell am start` would test an action by the shell user with different privileges. If the icon is missing, check the installed package in the current Android user, the Activity filter and its state. If the phone UI appears, check where the Activity was launched from and whether a separate phone task with `singleTask` is being reused. [Rules for launching tasks on displays](https://source.android.com/docs/core/display/multi_display/activity-launch).

## Updating and removing components

In **Settings → HeadSwap Desktop components**, the main app, DriveDeck and each installed profile have a card with their name and version. For an independent profile you can choose "Update from APK…" or "Remove component…". To update the APK, the author uses the same package and signing key. The HeadSwap certificate is needed for compatible DriveDeck, while publishers sign their own profiles with their own keys. [Installing and updating your own profile](../sdk/desktop-panel-v1/DEVELOPER-GUIDE.md).

## What to give the maintainers for a first Android Desktop component

To discuss a pilot, prepare the package and class of the entry Activity, a link to a public test release, the APK SHA-256, the SHA-256 fingerprint of the publisher's **public** certificate, the minimum Android version and a list of required capabilities. Separately attach the results of a head unit run: where the window opened, how Back and reconnection behaved, what DPI the screen got. The private key stays with the publisher. For local use, installing the signed APK and choosing the profile on the home screen is enough. Future centralized delivery will require a separate admission procedure. [Admission process and implementation plan](DESKTOP-COMPONENT-API.md).
