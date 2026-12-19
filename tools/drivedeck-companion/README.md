# DriveDeck 0.6.9 for HeadSwap Desktop (code334)

The current adaptation is based on the [official DriveDeck 0.6.9 code331](https://github.com/RotkivKiv/DriveDeck-Updates/releases/tag/stable-code331). The update keeps the separate `ru.drivedeck.headswap` package, the two-window settings, DPI control from the host app (HeadSwap Desktop / NewEra) and the full-screen app buttons. Choosing the system launcher, DriveDeck's own updater and changing the phone screen remain disabled. The adaptation must not be replaced with the author's regular APK.

`profiles.py` pins the SHA-256 of the two supported source APKs. For 0.6.9, `patch_069.py` and `app_update_patch_069.py` are chosen; the old adapter is kept for the previous 0.6.8. The names of obfuscated methods are checked before compilation and passed to the helper code through the generated `CompanionSymbols`; an unknown APK is not patched. For the current release, pass `DriveDeck-0.6.9-code331.apk` to the [rebuild command](#rebuilding). The output is `DriveDeck-HeadSwap-0.6.9-code334.apk`.

| 0.6.9 input | SHA-256 |
| --- | --- |
| DriveDeck-0.6.9-code331.apk | `e32ac90ed66d7d325653ed475cd3623d41d7737aeb321813991aedab7b06a003` |

After the build, `package.py` automatically picks the matching version and produces `DriveDeck-0.6.9-code331-to-HeadSwap-code334-patch.zip` and `DriveDeck-0.6.9-source-patches.zip`. Restoring from the binary patch must match the SHA-256 of the built APK. A successful build does not replace testing on Android: `patch-report.json` contains the build results, and the app checks are recorded separately in the [HeadSwap 0.6.3 report](../../docs/TESTING-0.6.3.md).

In HeadSwap Desktop 0.6.3 **the head unit notification shade is temporarily disabled** by the shared flag `HuNotificationFeature.AVAILABLE = false`. Code334 contains a compatible entry through the connection indicators in the left panel, but the host does not grant the notifications capability and rejects opening the shade and cards. So this entry does not open notifications in the current release. This does not disable entering the pairing code in the phone notification, navigation hints or music information on the instrument cluster.

Release APK code334: SHA-256 `7cde71424f2d70b505033ee2e246101bc31c66f8de67493e533d5593817aa356`. Checks of early builds with the shade enabled are kept as history in the [integration report](../../docs/NOTIFICATION-SHADE-INTEGRATION.md); they do not describe a feature available in the current release. Current checks and limitations are in the [0.6.3 report](../../docs/TESTING-0.6.3.md); the base scenarios are kept in the [0.6.0 matrix](../../docs/TESTING-0.6.0.md).

The adapted package is `ru.drivedeck.headswap`, and the Activity is `ru.drivedeck.launcher.MainActivity`. It has its own data. Code334 updates the previous adaptation with a lower versionCode under the same signature, keeping its data. To talk to the host app, both APKs must be signed with **the same key**. Install the update from a file or through **Settings → Components → Install and update components** in the host app.

The working DPI of embedded apps is set in the host app. If correction is enabled for a particular app, it applies in a split-screen tile and in full-screen launch. Other apps keep the regular buffer sizes. The setting is applied on the next connection; older hosts without a per-package configuration request keep the previous rules for Maps and Navigator.

**System settings on the head unit.** The DriveDeck shortcut opens the exported Android "Settings" Activity on the active host desktop. If the firmware does not provide an accessible shortcut, an error message appears.

DriveDeck's own update checks and downloads are disabled: the automatic timer, manual check, APK download and the author's channel choice. Presets, device info, diagnostics, weather updates and the shared HTTP/download methods are kept. Launching the phone hotspot and connecting DriveDeck to a hardware Bluetooth controller are also disabled. Wireless CarLife is managed by the host app.

## Music widget and cover art

In the host app, open **Initial setup → Permissions → DriveDeck permissions** or the same button in the component catalog. Allow **DriveDeck · HeadSwap** notification access in the Android system window. The host shows the status of this access and does not grant it automatically. The host's own permission for the instrument cluster does not replace DriveDeck's separate permission.

After granting access, open DriveDeck's own music screen through the "Music" shortcut and start a player. The title, artist and available cover art come from the player's media session. This feature needs no access to photos or accessibility services. A separate app's window, for example Yandex Music, uses its own UI and is not the DriveDeck music widget.

## Buttons for full-screen apps

In DriveDeck, open **Settings → Dock → Dock behaviour** and turn on "Back in full-screen apps" or "Home in full-screen apps". Both options are off by default. They apply the next time an external app is opened full screen. The app takes up the whole screen. Round buttons appear over it in the bottom-left corner. "Home" returns to DriveDeck. If both buttons are on, "Back" sits above "Home" and returns to the app's previous screen.

To make a single dock shortcut open an app full screen, turn on **Settings → Home screen → Advanced → Single dock apps full screen**. This setting chooses how the shortcut opens. The **Dock → Dock behaviour** section controls button visibility in an already open full-screen app. When two apps are shown side by side, DriveDeck uses the regular dock.

In the current kit the buttons are handled by the active HeadSwap Desktop 0.6.3 (or NewEra). It accepts a regular app launch from the catalog or dock on the current DriveDeck display. Embedded windows keep using their own controls. Intents with data, special links, result requests and system actions keep the standard route.

On Android 13, tapping an embedded app gives it focus for on-screen keyboard input. When you tap DriveDeck's own elements, close a window or leave the launcher, focus returns to the launcher. The keyboard on the head unit display is configured by the host app.

## What the adaptation does

- The home screen combines an embedded map on the right with a music widget, clock and weather on the left. A separate page shows two real apps, for example a navigator and a player.
- `TextureView` receives the picture of a child display created by the active host service. The companion does not get a shell Binder and does not request its own Shizuku permission. Access to the limited gateway is protected by signature and a UID check; at most two child displays per DriveDeck session.
- In code334, touches go through a buffer shared with the host: new moves replace stale pending moves of the same gesture. Gesture start, end and cancel, multitouch and command order are preserved. This limits delay build-up under load.
- Touches and Back are routed to the right area. The Surface is kept until the producer confirms closing or its separate empty lifetime Binder dies; app state polling runs off the UI thread. After a page change, the previous areas are closed.
- Chosen apps and user layouts are kept. Only an exact match with the old standard layout of 0.6.7 or adaptation 0.2.0 is replaced with the new one. If the selection is empty, setup uses previously saved packages, then installed Yandex Navigator/Yandex Music. There is no scan of all apps for a random pick.
- HOME/LAUNCHER/ASSIST registration, the HOME role request, the system UID, root commands, autostart, telemetry and changes to the shared theme/brightness were removed. There is no overlay permission or `Presentation`. Our own full-screen launches also stay on the secondary display.

Embedded apps need active host access and support for secondary displays on the phone. In HeadSwap 0.6.3 you can activate access from the phone or a computer; a Shizuku option is also available. Access must be activated again after a reboot. This is not a separate Android system: apps use their regular data and accounts, and an existing task may move from the phone. Protected surfaces, incompatible apps and firmware quirks can limit what is shown. The audio channel is configured separately in the host app.

The host app sets the active desktop's DPI for embedded apps. When splitting the screen and moving the divider, the window size in pixels changes while the logical DPI is kept. Extra buffer upscaling applies only to apps chosen for DPI correction.

When returning to DriveDeck, visible windows are re-assigned the current desktop parameters. The client requests them on a service thread by the current display ID. The answer applies only to the same connection, window and active generation. The map checks its task placement before restoring. For other apps, DriveDeck updates the window size while keeping the open page. An older HeadSwap uses the previous code301 rules, including separate handling for Navigator.

Touches go through the existing `render pixels / TextureView pixels` transform exactly once. Buffer and renderer parameter changes run on the UI thread, and create/resize in a sequential Binder queue. Input is blocked during an unconfirmed resize; a lost answer does not count as confirming the old size. With capability bit 3, a single buffer can be at most 3840×2160, DPI 1280; the host limits the total budget of child displays. A higher resolution increases GPU and memory load. The changes do not touch the Navigator APK, its settings or the phone screen parameters.

Resize has bounded retries: requests are coalesced to the latest geometry, and after an error there are at most three retries at 250, 1000 and 3000 ms. An unchanged layout does not reset this limit; a new size replaces the pending request. App launch waits for a confirmed size, and input before the ACK is blocked. Sending release is retried at 500, 1500 and 5000 ms, only to the same gateway and the same handle.

Optional capabilities extend the previous protocol 1: bit 1 is two pointers (`touchPoints`, transaction 9), bit 2 is an empty Binder for the producer process lifetime (`producerLifetime`, transaction 10). Pointer IDs, action index and coordinates are copied from the already transformed `MotionEvent`; there is no re-scaling. Without bit 1, the previous single-pointer input is kept. The separate lifetime Binder offers no methods, commands or privileges. After it dies, the consumer can be released; after a regular release ACK the death listener is removed. Death of the shared gateway, a timeout or an unknown create result do not count as an ACK. If create returned no handle and the lifetime token could not be obtained, a potentially used Surface is still held until the process safely exits.

The HeadSwap Desktop 0.6.3 kit targets Android 13–17. The companion's own minSdk does not widen support for the main app. Successful compilation does not confirm compatibility with every firmware; device checks and limitations are listed in the release matrix.

## Rebuilding

Run the commands below from the repository root. You need Python 3, JDK 17, an Android SDK with `platforms/android-37.0` and `build-tools/36.0.0`, the standard debug keystore with the same signature as the host app, and [Apktool 3.0.3](https://github.com/iBotPeaches/Apktool/releases/tag/v3.0.3). Keep the dependencies outside this directory. `--work` is a separate output folder; a rebuild recreates its `decoded`, `generated-aidl` and helper compilation directories.

```sh
python3 tools/drivedeck-companion/build.py \
  --original "/path/DriveDeck-0.6.9-code331.apk" \
  --work "/path/companion-build-output" \
  --jdk "/path/jdk17" \
  --sdk "/path/android-sdk" \
  --apktool "/path/apktool_3.0.3.jar" \
  --keystore "/path/headswap-debug.keystore"
```

The standard debug keystore is supported: alias `androiddebugkey`, the standard debug password `android`. No key is created or downloaded. For a different signing scheme, change the signing command in your copy of the script; never add passwords or keys to the sources.

CI uses `ci-build.sh` instead: it takes the published code334 APK (SHA-256 above), removes its signature and signs it with the NewEra key, because the original code331 release is no longer available.

The script checks the hash of the original APK and Apktool, picks the pinned profile from `profiles.py`, decodes the original, applies `patch_069.py` for code331, generates Java from AIDL and `CompanionSymbols`, verifies isolation of the app's own updater, the geometry policy, the retry queue, the Surface release conditions, the packets and the touch buffer, then compiles the helper classes, adds their DEX, builds and signs the APK. It then checks the signature, zipalign and manifest restrictions. Output: `DriveDeck-HeadSwap-0.6.9-code334.apk` and `patch-report.json` inside `--work`. A `build: PASS` status does not mean it passed testing on a phone. Binary identity of the APK is not guaranteed with a different environment or signature.

Fixed inputs whose SHA-256 is checked by `build.py`:

| File | SHA-256 |
| --- | --- |
| Original DriveDeck-0.6.9-code331.apk | `e32ac90ed66d7d325653ed475cd3623d41d7737aeb321813991aedab7b06a003` |
| apktool_3.0.3.jar | `dbf930b076c6b9be08d57c449cacefc3bdd6b71ebd59b3066fc0e1f5b14f9423` |

Additional SDK fingerprints from the environment used, for comparison when reproducing:

| SDK file | SHA-256 |
| --- | --- |
| platforms/android-37.0/android.jar | `bf1b4387cc7ca94fc6ef684f040d9d16fbf16248e181819f020736ea2053f177` |
| build-tools/36.0.0/lib/d8.jar | `4097ff9c46c185c6e7214da7fe9b1befb5adeea5cc9ca349270e0249904f9240` |
| build-tools/36.0.0/lib/apksigner.jar | `3716d9311e55d2b0918a2fd9d54ba9e406c5f6abeea700b287f11259bc163dec` |

The AIDL in `aidl/com/headswap/desk/embed/IEmbeddedDisplayGateway.aidl` is an exact copy of the host interface, gateway version 1 with the optional `capabilities()` (8), `touchPoints()` (9), `producerLifetime()` (10), `desktopRenderConfig()` (11), `appRenderConfig()` (12), `notificationStatus()` (13), `showNotifications()` (14) and `openNotification()` (15). Its current SHA-256 is `42423112ff89ebd5cdba49fd34462eee677d704a28334737db59822345bf38e2`. When the protocol changes, sync both sides before rebuilding the companion.

## Contents and licensing

`profiles.py` picks the adapter by SHA-256: `patch_069.py` for 0.6.9 code331, `patch.py` for the previous 0.6.8 code300. Both adapters check the expected smali fragments before modifying. `DisplayOnlyLaunch.java` limits full-screen launches to the current secondary display and migrates the standard layout. `EmbeddedDisplayClient.java` manages the Surface, Binder link, input and the choice of initial apps. `EmbeddedRenderProfile.java` plugs in the shared DPI policy or uses the old limits when working with an older host; `EmbeddedResumeGate.java`, `EmbeddedRetryGate.java`, `EmbeddedSurfaceRelease.java` and `EmbeddedTouchPacket.java` contain testable rules for resume, retries, ACK and input copying; the shared `shared/com/headswap/desk/shared/MotionDispatchBuffer.java` manages the touch queue. Standalone tests are in `tests/`. The `build.py` in this directory differs from the temporary script by having portable required paths; the adaptation logic is unchanged.

The project license is in [LICENSE](../../LICENSE). It does not define rights to the original DriveDeck, its resources or trade name. The original 0.6.9 APK was obtained from the author's stable release. Static analysis found no licensing/DRM mechanism; no bypass of a subscription, purchase or entitlement check was added to the patch. The original stays unchanged and is not included in this directory.


### Binary patch

The `package.py` script packages the changes relative to the verified original code331. Releasing the patch requires Python 3 with `bsdiff4`. After `build.py` finishes, run:

```sh
python3 tools/drivedeck-companion/package.py \
  --original "/path/DriveDeck-0.6.9-code331.apk" \
  --target "/path/companion-build-output/DriveDeck-HeadSwap-0.6.9-code334.apk" \
  --output "/path/companion-release"
```

The binary patch archive contains the restore program and both checksums. After unpacking, the user applies `apply_patch.py` to the original APK. The program checks the SHA-256 of the result before writing the signed file. The source archive contains the adapter and the source AIDL.


## Previous 0.6.8 input

A separate profile is kept for reproducing the old adaptation: the original [DriveDeck 0.6.8 code300](https://github.com/RotkivKiv/DriveDeck-Updates/releases/tag/stable-code300), SHA-256 `bb67e07ff14a6300082a33fa75be2082ab250e5aec1bd6f75e72b5b034b157c4`, adapter `patch.py`, output `DriveDeck-HeadSwap-0.6.8-code305.apk`. It uses the same `build.py` command with a different `--original`; the profile is determined by content, not by file name. This is a historical compatibility branch, not the APK of the current 0.6.3 release. Builds code304 and below remain earlier versions; they are not the output of the current command.
