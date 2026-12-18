# HeadSwap Desktop 0.6.0 manual testing

Publishing version 0.6.0 was approved by the user after installing and activating the verified build on a Samsung. The remaining hardware limitations are listed below. The APK installs over 0.5.1 and keeps its settings. After installing, activate access again. To test in a car, stop and park first.

## New block menu and shade disabled: build58

Main APK58: `9fcba210b789d12a48a3841646e1c43a0d78f23e95b5f837533491baa2ebd7c9`. Build, 1254 app tests (1227 passed, 27 existing AA skips), 7 SDK tests and lint with no errors; lint 156 warnings. QA59 only changes the cleanup of the test desktop before a separate activation check; the user APK58 did not change.

Android 13–17: PASS for flat blocks, preserving settings and scroll position after Activity recreation, a single nested permissions page, coloured statuses, activation without re-running the wizard, and two consecutive component cards. The system APK picker was intercepted by a safe test monitor; component downloads and installation were not performed in this scenario.

On these versions, disabling of the HU overlay, model, capability and gateway was separately confirmed even with a saved enable. A real notification reaches the shared HUD listener, and the independent pairing service shows the code entry RemoteInput. This is not a test of TLS pairing, a real HUD manoeuvre or music. The original QA58 failure is kept: it tried to activate the app while its own test desktop was active, which was correctly rejected. QA59 releases that display first.

Main APK58 was installed on the Samsung, the SHA-256 match was confirmed, and re-activation returned `HEADSWAP_READY`. The DriveDeck profile, 8 Mbit/s bitrate, enabled USB audio and disabled panel control were preserved. The look of the blocks, permissions and component catalog was checked on real Android 13 screenshots. The earlier shade checks below describe the disabled implementation, not a feature available now.

The Android 13–17 matrix is complete: settings 13/16 checked with QA58, settings 14/15/17 with QA59, the disabled shade on all five versions with QA59. The unchanged main APK58 is used everywhere. Results are next to the repository in `artifacts/runtime-qa/0.6.0-notifications` and `0.6.0-notifications-disabled`.

## Current checkpoint: independent screen and new UI

The earlier matrices below are kept as history with build numbers. The checkpoint of the core mechanisms before the settings split is build47: main SHA-256 `aecee6de83b83ef3c4c610eb911567c7b79cd1cba19f80c95f76706ea8e6f8b8`, QA `9a45e04b7a78809ca64ec0670e1fc88b625fccce12a27a8491cc0491b706740b`. Version 0.6.0 / code43, private protocol18. The main module has 1247 tests: 1220 passed, 27 existing AA skips; the SDK has 7 passing tests. No failures. Lint: 0 errors, 156 warnings.

- Production VDM on Android 17 passed a real PIN lock: frames and touches continue; child windows are created and released, resized, and a new parent starts while the phone is locked.
- Android 13–16 re-passed PIN isolation, hardware input and the catalog on the LOCAL backend. Real independence is checked; for LOCAL, separate windows may have different independent groups. The requirement of a single shared group for one family applies to VDM.
- Gboard on Android 17 is visible on the virtual screen with the phone off and accepts letters; Back hides the keyboard and keeps the field. The screenshots and check refer to QA45.
- VDM audio capture was confirmed with a PCM signal for music, navigation and the assistant with the panel off; the ALARM negative control is not captured.
- On Samsung build42 the user confirmed the side button: the map and touches keep working. Actual state: the phone keyguard is locked, the physical group is in DOZE, the virtual family is on.
- On the same Samsung, activation from the phone was performed, then a physical USB reconnect while locked. App access was kept, the separate host recovered through the saved Wi-Fi pairing, and video and music resumed. Wi-Fi was on: this does not prove recovery of a dead host without a network. Port 5555 was not enabled.
- On Samsung build46 with DriveDeck code333, the real Yandex Navigator sent an arrow and distance over USB to the emulator. The hint persisted and changed: manoeuvre 3/2000 m changed to 12/2100 m, then the distance changed 2000/2100 m. This confirms a live source and transport; the physical Honda has not been tested yet. The title and artist of the current music are also visible at the receiver.
- Android 13–16 / main47: our own full-screen window was actually drawn, a second slot was rejected, and the previous embedded window was kept. A call from a separate APK with a foreign UID was rejected before resources were allocated. On Android 13 and 16, settings at 320dp/1.3 and 360dp/1.8 were checked, as well as shared code entry from the app and the notification, rejection of stale actions, cancellation and unavailable channels. The home screen and the three initial setup steps were checked visually on Android 13.

The new icon `Headswap-desk.png` was checked on main42: the adaptive icon, the home screen and the 1280×720, 1024×768, 640×480 placeholders. The image was not regenerated.

### Build 48: launching apps from notifications

Build48: main SHA-256 `5f6c66e192e0fc66c6af686a1359d9789b1f24b8631cab102cb4b470288b9b25`, QA `2f200caa7066b2baf470d8530a272397759459af6a8fa4100f212b861b948a24`. The full build, 1247 app tests (27 AA skips), 7 SDK tests and lint finished with no errors. The explicit Activity PendingIntent sender mode required by Android was added; it is used only from a visible window of our own after checking the current user tap. Cleanup of unused one-time requests when the notification session ends was fixed. The new runtime matrix checks that the Activity actually opens, not just that the card exists.

### Settings by section and hardware Back: build53

Main53 SHA-256 `32d66e62a66afacf885275af5205f2cd8d142c5dc8c40ea8aa94878ecbb1b9dc`. The full build, 1247 app tests (27 existing AA skips), 7 SDK tests and lint finished with no errors; lint 156 warnings. All previous settings were moved into seven sections without changing the storage keys. The blanking method and the timer are visible even when the feature is off. [Full distribution of items](SETTINGS-UX-0.6.0.md).

On Android 13 and 14 with main APK55 and QA55, and on Android 16 and 17 with main APK53 and QA54, all seven pages, real toggles and transitions, preservation of chosen values, page restore after Activity recreation and the hierarchical Back button were confirmed. Geometry was checked at 320 dp / font 1.3 and 360 dp / font 1.8. Accessible button semantics are checked on a real row in the window: the original check of a detached test View was incorrect and was fixed only in QA54. The section list, the phone screen with control off and the HUD were checked visually; no text is clipped. Paths to the original results: `artifacts/runtime-qa/0.6.0-notifications/api36-settings-build54.txt`, `api37-settings-main53-qa54.txt`, `api33-settings-build55.txt`, `api34-settings-build55.txt`. On Android 16 the path HUD → Permissions → Back → HUD → Back → section list was also checked with real taps.

Notifications on Android 16 and 17 passed the full runtime scenario with main53: a real tap on the DriveDeck area, opening the card in a child window, real app pixels, hardware Back, rejection of the callback after another touch/going home, returning to the previous tiles, and a cancelled notification. This is a separate confirmation of hardware Back in the full-screen window; it is not substituted by tapping the on-screen button.

### Final build 55: exact permission status

Main APK 0.6.0 / code43: `5e98b5962acbda1c31b43a379c89733322a52688c96df09ccc6c09e47a00386a`. The main change relative to 53 is the permission status and the link to a disabled pairing channel. The full build, the same 1247 app tests (27 skips), 7 SDK tests and lint finished with no errors; 156 lint warnings remain. The signatures of both APKs were verified; DriveDeck stays at code333, SHA-256 `fcb5e530386a8d9bb40de5fec8906d633366bd0c103466d31c09e6b48eef6dec`.

On Android 13, only the system channel "Pairing code entry" was turned off manually, with the app's notification permission kept. The section list shows "Needs setup: code entry notification", the permissions page names the disabled channel, and its row opens exactly that Android channel. After the channel is turned on, the status recovers. Original PNG/XML: `api33-main55-channel-*` and `api33-main55-permissions-*`. The full section list was captured from the real app at 360×800 dp (`api33-main55-settings-index-800dp.png`), without editing the image.

### Completed notification and Back checks

Final matrix of the new notification path: Android 13/14 main55, QA56; Android 16/17 main53, QA53. On all four versions, the standard DriveDeck icon area, a real tap on the card, moving an existing Activity to the managed screen, actual app pixels, hardware Back, cancelling a stale Back after a touch/Home, returning the two tiles and refusing a cancelled notification were confirmed. On Android 13/14 the legacy KeyEvent was handled, on Android 16/17 the predictive callback. The first 13/14 test wrongly registered only the predictive callback: the real window closed with a standard Back, but the test did not write the marker. The QA56-only fix added the second public handler; production did not change after 55. Details and exact artifacts: [NOTIFICATION-SHADE-INTEGRATION.md](NOTIFICATION-SHADE-INTEGRATION.md). Initially Android 15 was not part of this re-run. During the later audit of 19 requirements, main55/QA56 Settings and drivedeck-notifications were run on Android 15: both PASS, hardwareBack `back display=5 via=legacy`. The real card/pixels/Home and stale actions were checked; evidence: `api35-settings-main55-qa56.txt`, `api35-drivedeck-notifications-main55-qa56.txt`, `api35-main55-qa56-results.json`. The new notification path is now checked on Android 13–17.

### Delay after locking

On a disposable Android 17, 72 touches on a test Activity were measured: over 3 minutes of PIN lock, no delay growth was found. The medians of a new frame appearing before/after locking were 62 ms and 39–53 ms; this is not an end-to-end measurement of real CarLife and Yandex.

On Samsung build46, the shared early aggregate contains 471 events: queue average 0.30 ms (max 15.99 ms), injection 1.94 ms, max depth 2. The late aggregate about 15 minutes later contains 56 events: queue average 10.82 ms (max 49.01 ms), injection 4.63 ms, depth up to 6. No errors. Gesture intensity differed, so these samples cannot be taken as proof of growing delay; a brief queue growth was recorded. The receiver kept showing about 30 frames/s; the video byte queue and transport write time stayed at zero in the aggregates. The observations do not measure the full delay of Yandex and the decoder, and the encoder aggregate excludes frames older than two seconds. The slowdown reported by the user is not declared fixed yet. Primary data and calculation: `samsung-vdm/input-aggregate46-analysis.json` in the local artifacts.

Publishing is deferred. The wireless radio channel, output on the physical Honda and final audio/picture sync remain in manual acceptance.

## Quick pass

1. Activate HeadSwap on the phone over Wi-Fi. For a new pairing, keep the Android window with the code open and enter the code through the HeadSwap notification. Wait for active access. Check the name of the new `headswap-desk` entry in wireless debugging.
2. In components, check DriveDeck and CarBridge. Install the profile you need, choose it on the home screen and connect USB. Check the home screen, two apps, the keyboard and regular touches.
3. Press Back with the keyboard open. Press twice to return home. Check rotation and OK on the hardware knob. Call the voice assistant with the car's button, if the installed app supports an external voice entry.
4. Choose 2, 4 and 8 Mbit/s in turn, then a custom valid value and a custom resolution, reconnecting after each change. Compare a moving map and a video. Element density and resolution must not change together with the bitrate.
5. Start music and check the title, cover art and track switching. Unplug and replug USB. Check automatic pause and resume with autoplay on. Repeat with autoplay off: after connecting, music should not start by itself.
6. The head unit notification shade is temporarily disabled: its toggle is inactive, and tapping the DriveDeck icon area does not open the HeadSwap shade. Check separately that phone pairing notifications and navigation hints keep working.
7. Check the panel blanking timer and double tap. Look at the independent lock status. If it is confirmed, press the side button separately and make sure the head unit desktop stays active. If isolation is not supported, use HeadSwap panel blanking.
8. If the head unit supports wireless CarLife, choose Wi-Fi on the home screen, select the car and connect. Check audio, input, stopping, reconnecting and switching to USB. For a USB-only head unit this item does not apply.

## Sync check

Use a short video in which a flash and a sound signal appear at the same time. Check the start of playback, pause, seeking, swapping DriveDeck app positions and reconnecting. Note separately how audio is output: CarLife or Bluetooth. If the delay appeared only after a particular action, export the log right after it.

The local kit includes `HeadSwap-AV-Sync-24s.mp4`: a white flash and a short tone every two seconds. Open it in the video player you use on the head unit. Compare full screen and the DriveDeck window, then swap the windows and repeat. If needed, film the head unit screen together with the sound of its speakers using another device, without changing the recording method between attempts. In the decoded file itself, the signal starts coincide to within 0.1 ms; the player, head unit and recording delays are not included in this number. On the first pulse the audio path may be starting up, so compare the following ones too.

In the 0.6.0 log, `DESKTOP AV` lines show the video write delay, pending video bytes and expired audio packets. They help separate the HeadSwap queue from player or head unit delay.

## Automated checks

Separate disposable Android 13–17 emulators were tested. Android 10–12 are outside the supported range: the project's minimum SDK is 33. The main APK of functional build 21: `fa2d7b4bd37aabd172a676a9331b77847dcd5494b5e97cefc49219c7fd780272` (SHA-256). Rebuilding instrumentation APK 22 refined the full-screen window image check; the main APK did not change.

After the functional checks, build 23 replaced the visuals. Final APK 0.6.0 code43: `23238ab77ebe100de321701bf63f03f50120421b87e977862dd06f0b0d187a3b` (SHA-256). The build succeeded; 1188 unit tests: 1161 passed, 27 skipped due to missing Android Auto certificates, 0 failures. Lint: 0 errors, 141 warnings. The full functional matrix below refers to the listed functional builds; the image replacement was checked separately on the final APK.

| Check | Android 13 / API 33 | Android 14 / API 34 | Android 15 / API 35 | Android 16 / API 36 | Android 17 / API 37 |
|---|---|---|---|---|---|
| Parent and child screens, phone DPI unchanged | Yes | Yes | Yes | Yes | Yes |
| Single/double Back, DPAD and OK on a child screen | Yes | Yes | Yes | Yes | Yes |
| Local IME policy, recovery after a service channel break | Yes | Yes | Yes | Yes | Yes |
| Capture of music, navigation and assistant audio categories; ALARM negative control | Yes | Yes | Yes | Yes | Yes |
| Pause on transport loss, resume and autoplay off | Yes | Yes | Yes | Yes | Yes |
| Media session cover art and its removal | Yes | Yes | Yes | Yes | Yes |
| Settings at two screen sizes and enlarged font | Yes | Yes | Yes | Yes | Yes |
| Shade: real notification, one tap, window removed after the session | Yes | Yes | Yes | Yes | Yes |
| DriveDeck 0.6.9 code332: two apps, Home keeps the pair, phone HOME unchanged | Yes | Yes | Yes | Yes | Yes |
| Package, signature and integrity check of DriveDeck / CarBridge | Yes | Yes | Yes | Yes | Yes |
| Panel off, return on timeout and connection loss | Yes | Yes | Yes | Yes | Yes |
| Isolated screen group under a real phone PIN lock | Yes, group 1 | Yes, group 1 | Yes, group 1 | Yes, group 1 | No, group 0 |

The PIN lock check measures real display states: the phone is off and protected by the lock, while the separate screen stays on. The content of arbitrary third-party apps is not inspected by this test. On Android 17 the firmware keeps a regular virtual screen in group 0; the app shows that independent locking is unavailable and offers HeadSwap panel blanking. No PIN bypass or disabling of the system lock is used.

DriveDeck was checked separately on Android 14 in full-screen mode: the window filled with the picture, and a single tap on the real "Home" button brought back the two previously open apps. CarBridge was checked as an installable and verifiable component; this is not a claim that all its features were tested.

A real pairing with system wireless debugging through a notification reply finished with READY status on Android 17. Notification actions, retry after a wrong code, cancellation and rejection of an old reply were also checked. The full network pairing cycle on Android 13 is not confirmed: the emulator lost ADB during preparation. The already completed Android 13 desktop checks are not affected by this.

The matrix was assembled sequentially: the shared Android 13/14 checks were run on intermediate builds, with affected scenarios repeated after changes; Android 15 was fully checked on build 19, Android 16 on the final 21. Android 17 passed the shared checks and repeated media, component and shade checks after changes. The new safe assistant launch policy is covered by unit tests; native Samsung DeX, the fallback SecondaryLauncher launch via ADB and the voice entry of a specific Yandex version need a Samsung and the installed apps.

Local primary results are in `artifacts/runtime-qa/0.6.0-input-matrix` next to the repository: one log per version and check, `matrix-status.json` and the SHA-256 of the APKs used. Additional Android 13 component results are in `artifacts/components-20261109/final-qa-api33`.

Emulators do not replace real testing of Bluetooth/Wi-Fi Direct, the car microphone, its decoder delay, the hardware buttons of a specific head unit and cover art on the instrument cluster. Protected system windows on the phone are entitled to hide non-system overlays, including the shade on another display; when testing the shade, the phone should show a regular screen, for example the home screen.

## New visuals

Per the user's latest choice, the resource and the image in the documentation were replaced with the original `Headswap-desk.png` without changing pixels or transparency; SHA-256: `455c1cc851ae90c80f01e3e2e0d36124b22a057b7605c8ecb8f8c50fcd871302`. The icon uses an adaptive frame, while the status and themed icons use a single-colour head unit and phone image. Colour images are shown without tinting. The new PNG was checked on main42; the build23 screenshots described below refer to the previous image.

On Android 14, final build 23 was checked: the home screen at 360 dp width, the first setup step and the expanded code entry notification. The real adaptive icon and the placeholder rendering path shared by USB/Wi-Fi at 1280×720, 1024×768 and 640×480 were checked. The image, title and status are not clipped. The image cache is limited to 512×512 and reused. Screenshots and the instrumented check result are in `artifacts/runtime-qa/0.6.0-branding` next to the repository. The full functional matrix was not repeated for the image change.

## Repeated audit after the request to re-check all requirements

Build 26 includes the fixes found by the repeated audit. Main APK: `011d4f4782b98e4f214b341653d75f1398f4d7155e4abbcbbdfcc281f9e4b4be`. Both APKs built successfully; 1217 unit tests, 1190 passed, 27 skipped for the same AA certificate reason, no failures. Lint: 0 errors and 138 warnings. The [per-requirement report](AUDIT-0.6.0.md) separately lists incomplete features and hardware limitations.

The new checks use real notification PendingIntents, our own virtual displays, a separate component APK, MediaCodec and TCP sockets. For the component callback, the ready-wireless-transport flag is set by the test bench: this checks window launch and the panel control dialog, but not Bluetooth, Wi-Fi Direct or the phone's physical power. The cover art check goes through the real `CarLifeSession` serializer into a recording USB/TCP6 test receiver; this is not a check of the image on the cluster.

In `surface-timing`, the EGL producer passes a frame with a time 200 ms earlier than submission. The real MediaCodec output, preservation of the next frame's time through the FPS limiter, a monotonic static repeat and the private VirtualDisplay/ImageReader timeline are checked. This checks capture and encode timing, not audio measured from the head unit speaker.

Primary results of the re-runs are in `artifacts/runtime-qa/0.6.0-audit` next to the repository. Failed original runs are kept with their build number rather than deleted from history. The full previous matrix is not repeated without reason: scenarios affected by new code are re-run.

### Completed checkpoint before VDM adaptation

Main APK build33: `e6e5b32dff72354005486f74e995a472502c4d559e14da44e6a627fdb704e021`. Private protocol17. The full build passed: 1217 unit tests, 1190 passed, 27 existing AA skips, 0 failures; lint 0 errors, 138 warnings. The later QA build34 (`1277e22c45664a42058d33466c8e85915f7cf8362971bf4230fe5467d8cc939f`) fixes only the test's Predictive Back handler; the main APK did not change.

| Instrumented check group | Android 13 | 14 | 15 | 16 | 17 |
|---|---|---|---|---|---|
| Pairing: notification actions, stale attempts, disabled channels | PASS | PASS | PASS | PASS | PASS |
| Surface → GL → MediaCodec: source PTS, delayed frame, FPS gate | PASS | PASS | PASS | PASS | PASS |
| Hardware input: two child windows, rotary/OK, shared Back/Home sequence | PASS | PASS | PASS | PASS | PASS |
| Real catalog: scroll, frame, launch, single Back in a child window, rejection of a stale callback | PASS | PASS | PASS | PASS | PASS |
| External panel: Binder callback, Settings, panel dialog, Back/rotary and stale dialog | PASS | PASS | PASS | PASS | PASS |
| MediaSession → JPEG → MEDIA_INFO for USB/TCP6 | PASS | PASS | PASS | PASS | PASS |
| Turning off wireless mode: closing the listener/channels without restarting | PASS | PASS | PASS | PASS | PASS |

The four groups not affected by later changes were checked on main26. The three input/catalog/panel groups were repeated on main33, QA33–34; the catalog on all five versions was additionally checked with QA34 using the public Predictive Back callback. This is 35 successful version/group combinations, not confirmation of all the car's hardware capabilities. The exact original files and checksums were independently verified in `artifacts/runtime-qa/0.6.0-audit/matrix-main33-qa34.json`.

A separate comparative API33 check showed: after the old raw injection into the non-focusable parent, no Back was registered in the child Activity within 2500 ms, and its task stays alive. The new path through the pinned callback of our own host reaches the child Activity with the same test handler. The original timeout of the old `onKeyUp` marker alone is not treated as proof of a lost event: Android 17 uses Predictive Back, and this was fixed in QA.

This checkpoint is kept from before the new mandatory VDM work. Independent Android 17 locking is not implemented here yet; its separate check must confirm the phone's PIN/keyguard, new frames and touches on the isolated display. The kit is not considered fully ready for publishing.
