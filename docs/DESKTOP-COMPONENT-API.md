# RFC. Independent HeadSwap Desktop desktop components

**Profile API v1 is available in HeadSwap Desktop 0.5.1 (and NewEra).** This RFC describes the original 0.5.0 contract and further proposals. To implement a profile, use the [developer guide](../sdk/desktop-panel-v1/DEVELOPER-GUIDE.md). `API_MAJOR=1` denotes the contract version. The CarBridge adapter has its own `versionName` and `versionCode`. Publishing a registry and declarative cards belong to future stages.

## The 0.4.1 boundary

An author can release an APK under their own package and key. An enabled exported Activity with `MAIN` and `LAUNCHER` appears in the Android Desktop catalog after it is installed on the phone. This lets you test the UI on the head unit before the profile is connected. [App selection](https://github.com/SadykovIV/headswap_desk/blob/v0.4.1/android/app/src/main/java/com/headswap/desk/desktop/DesktopAppCatalog.kt#L16-L30) · [Activity launch](https://github.com/SadykovIV/headswap_desk/blob/v0.4.1/android/app/src/main/java/com/headswap/desk/desktop/DesktopAppPane.kt#L130-L150)

0.4.1 has three built-in profiles. The main APK is updated separately, and the catalog of extra APKs contains DriveDeck. Even for a local file, the installer checks the package and the HeadSwap signature. The private window service verifies the DriveDeck UID and the caller's signature on every call. [Profiles](https://github.com/SadykovIV/headswap_desk/blob/v0.4.1/android/app/src/main/java/com/headswap/desk/dex/DesktopModePolicy.kt#L4-L60) · [Catalog](https://github.com/SadykovIV/headswap_desk/blob/v0.4.1/android/app/src/main/java/com/headswap/desk/update/ComponentCatalog.kt#L6-L41) · [APK check](https://github.com/SadykovIV/headswap_desk/blob/v0.4.1/android/app/src/main/java/com/headswap/desk/update/ComponentPackages.kt#L47-L92) · [Service authorization](https://github.com/SadykovIV/headswap_desk/blob/v0.4.1/android/app/src/main/java/com/headswap/desk/embed/EmbeddedDisplayService.kt#L12-L32)

## Stage 1. A minimal host in the 0.5.0 project

**CarBridge is a separate profile in the main list, next to Android Desktop, DriveDeck and Samsung DeX.** Other installed adapters also appear there as standalone options. CarBridge and third-party profiles share one internal engine: HeadSwap's Android Desktop. Its `AndroidDesktopActivity` owns the parent display and manages windows and input. In regular mode the sidebar, catalog, Home and Back belong to HeadSwap. A profile with `PROFILE_CHROME=true`, including the CarBridge adapter, draws its own dock, home screen and menu in a **child Activity**. HeadSwap places the app window over it according to the layout state the profile reports. The host sets the window geometry, DPI and lifecycle. CarLife and the phone's system `HOME` stay under the existing control. DriveDeck and Samsung DeX use their standard entry points. [Android Desktop root and navigation](https://github.com/SadykovIV/headswap_desk/blob/v0.4.1/android/app/src/main/java/com/headswap/desk/desktop/AndroidDesktopActivity.kt#L144-L173) · [Engine entry points](https://github.com/SadykovIV/headswap_desk/blob/v0.4.1/android/app/src/main/java/com/headswap/desk/dex/DesktopModePolicy.kt#L40-L60)

The author declares the entry point in their APK's manifest.

```xml
<activity android:name=".HeadUnitDesktopActivity"
    android:label="CarBridge"
    android:exported="true" android:resizeableActivity="true">
    <intent-filter>
        <action android:name="com.headswap.desk.action.DESKTOP_COMPONENT" />
        <category android:name="android.intent.category.DEFAULT" />
    </intent-filter>
    <meta-data android:name="com.headswap.desk.component.API_MAJOR"
        android:value="1" />
    <meta-data android:name="com.headswap.desk.component.PROFILE"
        android:value="android-desktop" />
    <meta-data android:name="com.headswap.desk.component.MODE_ID"
        android:value="carbridge" />
    <meta-data android:name="com.headswap.desk.component.DASHBOARD"
        android:value="true" />
    <meta-data android:name="com.headswap.desk.component.PROFILE_CHROME"
        android:value="true" />
</activity>
```

The metadata goes on the Activity. `PROFILE=android-desktop` names the supported engine. `MODE_ID=carbridge` ties the entry to the CarBridge profile in the main list. For another module, `MODE_ID` is optional. Features and releasing the APK remain the author's responsibility. Any process can call an exported Activity. It must safely handle a standalone launch and not trust incoming extras with display IDs. A `MAIN`/`LAUNCHER` entry lets the APK run as a regular app in 0.4.1.

**How the host works**

1. The host declares `<queries>` for `DESKTOP_COMPONENT` and `DEFAULT`. For the current Android user it checks `enabled`, `exported`, that the Activity is accessible to the host, `API_MAJOR=1`, `PROFILE=android-desktop`, the package and the full Activity name. A shared UID, an unknown profile or an invalid `MODE_ID` exclude a candidate. [Android package visibility](https://developer.android.com/training/package-visibility/declaring)
2. The author gives the user the APK and, separately, the public certificate fingerprint. After installing, the user opens the **main profile choice**, taps CarBridge or another author's profile, and checks the package and fingerprints before confirming. Without an installed adapter, CarBridge cannot be selected. Candidates with the same name are shown separately. The host remembers the full `ComponentName`, the Android user's serial number and the set of SHA-256 of the current signers. The choice can be reset. A new certificate requires new confirmation. [SigningInfo](https://developer.android.com/reference/android/content/pm/SigningInfo)
3. The root creates a window through `DesktopAppPane` / `EmbeddedSessionRegistry` and checks the profile, session generation, signer, permissions and display ownership. The target is an explicit `ComponentName`, and the display is a child ID different from zero and from the parent. The module does not get the parent ID. If the module crashes, the host frees its slot and shows the catalog. Home leads there too; Back acts inside the active window. [0.4.1 launch path](https://github.com/SadykovIV/headswap_desk/blob/v0.4.1/android/app/src/main/java/com/headswap/desk/desktop/DesktopAppPane.kt#L130-L150) · [Android launch rules](https://source.android.com/docs/core/display/multi_display/activity-launch)

You can check the Activity registration on a test phone with

```sh
adb -s "$SERIAL" shell cmd package query-activities --brief --user current \
  -a com.headswap.desk.action.DESKTOP_COMPONENT -c android.intent.category.DEFAULT
```

The command checks the manifest filter. The entry point may use `standard` or `singleTop` with `documentLaunchMode="none"` and `allowTaskReparenting="false"`. The defaults work. This lets the adapter open a separate task even if its app is running on the phone. The host sets the child display through `ActivityOptions.setLaunchDisplayId` or the backend equivalent and verifies the actual placement. If the screen does not match, the host keeps the catalog available without moving or closing the phone task. [ActivityOptions](https://developer.android.com/reference/android/app/ActivityOptions#setLaunchDisplayId(int))

**Launching an app from the panel.** The host puts a `Bundle` under the key `com.headswap.desk.extra.DESKTOP_SESSION` with a temporary `session` Binder into the chosen panel's Intent. On a shortcut tap, the panel calls `IDesktopPanelSession.requestLaunch(packageName, activityName)` with the package and full class name. The host checks the chosen publisher's UID, trust, the active window and the availability of a public `MAIN`/`LAUNCHER` Activity. A `true` answer means the request was accepted for processing. This API accepts no arbitrary Intents, input or display IDs. When the panel changes, the old Binder is revoked. A standalone launch of the Activity also works without a Binder. [Public panel SDK](../sdk/desktop-panel-v1/README.md)

**Author's shell.** The optional `DASHBOARD=true` and `PROFILE_CHROME=true` together let the author draw a desktop and dock over the whole area of their Activity. On top of it, HeadSwap places a child navigation window with its own input and DPI. The `setDashboardLayout` call reports the music side and visibility, the app visibility and the measured height of the bottom dock. The profile can expand its own menu and then bring back the already open map. A regular panel works with a single window. An app chosen in the profile opens without a question, like in Android Desktop: if it is already open on the phone, it continues on the car screen. The host then checks that the app is really there. If it is not, the host starts it once more as a separate window, and after that says that it could not be opened. [Layout contract](../sdk/desktop-panel-v1/BUILDING.md#your-own-shell-and-bottom-bar)

**Player access.** The user separately allows reading the current track and controlling playback in the dialog for choosing a specific panel. Existing trust in the APK does not by itself unlock music. When a local player is available, `ProfileSession.getNowPlaying()` returns the title, artist, state and an optional scaled-down cover. Three commands skip back, skip forward and toggle play/pause. Every operation requires a visible panel window, an active session, the same signature, UID and consent. [Using the Media API](../sdk/desktop-panel-v1/BUILDING.md#current-track-and-playback-control)

## Future catalog and update delivery

The local 0.5.0 test involves only already installed APKs. For distributing components later, we propose a signed registry. The author submits the package, Activity name, public certificate fingerprint, compatibility, release address, license and support contact. For each build the registry records the `versionCode`, minimum Android, URL, size and file SHA-256. The host verifies the index signature with a built-in public key, then compares the downloaded APK against the registry entry. The private key stays with the publisher.

The download ends by handing the verified file to the system installer with user confirmation. An already installed APK can be discovered without downloading. An unknown signature, a version downgrade, an incompatible API, a name mismatch or a revoked publisher leave the component inactive. Rotating a single key requires a new approved entry and an Android-confirmed signing chain from the previously pinned certificate. For an APK with several current signers, the whole set is checked. When the package is replaced or removed, the host revokes active session permissions and re-checks the entry. [Android information on signers and rotation](https://developer.android.com/reference/android/content/pm/SigningInfo)

Example of a future registry entry for the CarBridge adapter.

```json
{
  "schemaVersion": 1,
  "kind": "desktop-ui",
  "profile": "android-desktop",
  "modeId": "carbridge",
  "packageName": "com.example.carbridge.headswap",
  "activity": "com.example.carbridge.headswap.HeadUnitDesktopActivity",
  "apiMajor": 1,
  "capabilities": [],
  "signerSha256": "<SHA-256 of the publisher certificate>",
  "release": {
    "versionCode": 1,
    "minSdk": 33,
    "apkUrl": "<approved HTTPS address of the APK>",
    "apkBytes": 123456,
    "apkSha256": "<SHA-256 of this APK>"
  }
}
```

## Stage 2. Actions and cards on the host desktop

A later stage will let authors describe their own sets of cards to be placed by HeadSwap. In the current test build, the author draws the dock and manages their own shell, while the host checks requests and places the app window.

For an "Open navigation" button, the module proposes the text, action and target. HeadSwap places the button, waits for a tap, checks that the target is accessible to the module itself and launches it in its slot. Layout and input belong to the host. The permission is limited to the publisher's UID, the Android user, the profile and the session generation. Disconnecting the head unit, changing profiles, Binder death or replacing the APK revoke it. The window limit, pixel budget and confirmed surface release are kept. [Geometry limits](https://github.com/SadykovIV/headswap_desk/blob/v0.4.1/android/app/src/main/java/com/headswap/desk/dex/EmbeddedDisplayPolicy.kt#L5-L48) · [Window ownership](https://github.com/SadykovIV/headswap_desk/blob/v0.4.1/android/app/src/main/java/com/headswap/desk/embed/EmbeddedSessionRegistry.kt#L116-L154)

Declarative music cards will be able to rely on the player access already implemented for an open Activity. The new contract is versioned independently of DriveDeck's private AIDL. [Current DriveDeck interface](https://github.com/SadykovIV/headswap_desk/blob/v0.4.1/android/app/src/main/aidl/com/headswap/desk/embed/IEmbeddedDisplayGateway.aidl#L5-L27)

For the microphone and voice channel, the SDK separately reserves `CAP_MICROPHONE_INPUT` and `CAP_VOICE_CHANNEL`. Both are unavailable in 0.5.0. User permission, source, stream direction, audio focus and revocation on lock or disconnect have to be agreed first. The later `CAP_VOICE_SEARCH` gives a profile neither: it lets the built-in launcher start the voice search of the host, which listens and writes by itself. [Reserved capabilities](../sdk/desktop-panel-v1/BUILDING.md#reserved-for-microphone-and-voice-channel)

## Acceptance criteria by stage

- **0.5.0 base.** Two APKs with the same `MODE_ID=carbridge` and different keys are available for individual selection. An update with the same certificates keeps the choice. A trust reset, a changed signature, an incompatible API and a disabled Activity cannot launch the chosen panel.
- CarBridge is chosen directly in the main profile list. When it starts, the standard Android Desktop root comes up first, then the CarBridge UI in a child area. Choosing the regular Android Desktop, DriveDeck or Samsung DeX does not launch the adapter. A warm Activity on the phone and the child window disappearing during launch are tested.
- The session survives rotation, a head unit DPI change, the shell dying, package removal and a repeated USB session. The phone display keeps its original scale and system `HOME`.
- **Music panel.** Without the access checkbox, after the panel is minimized or the head unit is disconnected, reads return an empty result and player commands are rejected. A test module cannot use another window's ID or a stale Binder, or launch a protected Activity using the host's privileges.
- Diagnostics show the package, API version, stage and the reason for falling back to the built-in desktop. Music, route and window contents never go into an exported report.

[Working example for 0.4.1](../examples/component-activity/README.md) · [CarBridge pilot](history/CARBRIDGE-PILOT.md)
