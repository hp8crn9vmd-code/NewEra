# HeadSwap Desktop development plan

Request of 9 November 2026. The historical starting point before the sources were updated is the `dev/0.5.0-components` branch, commit `080bb92`, HeadSwap 0.5.0-hud.1 (40). We keep the independent profiles and the existing DriveDeck modifications. Changes from the original HeadSwap are ported after checking that they apply to the virtual desktop.

Target version: **0.6.0**. Per the user's clarification, publishing on GitHub is allowed only after their manual testing.

**Publishing approved on 9 November:** the user explicitly asked to release 0.6.0 with a short description of the changes. The verified build58 and DriveDeck code333 were chosen for the release; the earlier "do not publish" notes below refer to preparatory stages.

## Current UI refinement after testing on Samsung

1. [x] Temporarily disable the head unit shade and its DriveDeck entry point, keeping the HUD and phone pairing notifications.
2. [x] Bring back a single scrolling screen of blocks, combine the picture and phone display control, remove the app submenu.
3. [x] Separate activation from the already completed initial setup; show permissions with a separate button with ✓/✕ statuses.
4. [x] Show DriveDeck and CarBridge as consecutive cards with independent install state.
5. [x] Build58 and the checks of the new structure/saved settings passed on Android 13–17. The APK is installed on the Samsung, re-activation confirmed by HEADSWAP_READY, settings kept. No publishing before manual acceptance.

## Initial stage: history before the VDM additions and the new UI

1. [x] Compare local and remote sources, record the original HeadSwap revision. Analyse the three attached logs, separating confirmed failures from assumptions.
2. [x] Separate the `headswap-desk` ADB identity, including initial pairing and re-activation.
3. [x] Restore the wireless CarLife transport with lifecycle and permission management. Distinguish activation Wi-Fi from the wireless connection to the head unit.
4. [x] Add clear pairing through code entry in a notification. Make a short initial setup with permissions, battery and component installation.
5. [x] Compare locking with the original and check that the virtual screen is preserved. Do not substitute a bypass of phone protection for a real lock. Implement supported behaviour and describe platform limitations explicitly.
6. [x] Unify head unit commands: double Back → home, the Navigator voice assistant, rotation and press of hardware knobs.
7. [x] Introduce dynamic frame rate and bitrate choice in Mbit/s. Check adaptation to the encoder, head unit, load and bandwidth.
8. [x] Add a notification shade with explicit user access and a setting for automatic music playback.
9. [x] Investigate audio and picture delays. Fix queues and timestamps based on measurements, without a fixed delay for a particular player.
10. [x] Check the official DriveDeck release and port our modifications to a compatible new version. Add verifiable CarBridge updates from the specified repository without replacing the author's signature.
11. [x] Check sending cover art through supported CarLife messages together with the track title.
12. [x] Refactor the changing module boundaries, remove duplication and unused paths. Keep settings migration and component compatibility.
13. [x] Run the build, unit checks, checks on available Android emulators and the transport bench. For hardware features, record the verified result and the remaining phone/head unit checks separately.
14. [x] Update the guide and the final report. Publishing is not part of the current request.
15. [x] After the functional fixes, replace the icon and service images with the picture sent by the user, check the look and rebuild the kit. The user's addition of 9 November, done after the main matrix was completed.

## Definition of done

- Checks match the Android versions actually supported in the manifest (currently Android 13+), not just the developer's phone version.
- Clean install, update with settings kept, denied permissions, stop and reconnect are checked.
- Components are checked for package, version, source and signature. The DriveDeck source patches are reproducible.
- Notifications, the pairing code, media data and app content never end up in public diagnostic files.
- An emulator test is not passed off as a check of real Bluetooth/Wi-Fi Direct, the hardware lock button, the car microphone or the instrument cluster.

## History of the first builds and evidence (before VDM)

- At the start, the plan was created before any changes, and the working tree was clean. The local version is already newer than 0.4.0, so the existing 0.5.0 with the independent components API serves as the base.


- Sources updated from `origin/main`, 0.5.1 code42 (`e5c0bd6`). Work is done in `codex/desktop-connectivity-media`. The original is pinned at `8ab72c8846e7777ac355ae6260ab1ce78cba0af4`.
- The DriveDeck 0.6.9 code331 and CarBridge 0.52-headswap.2 code2 releases were checked. Checksums match the GitHub API. Public CarBridge certificate SHA-256 `4cb7c733435e69d2da1056711aa97021dfd5fd0235863cf76dc96c3406887d52`.
- A real first pairing through a notification on a disposable Android 17 ended with access ready; the new Android record is named `headswap-desk`.
- Shared rules were extracted for wireless start, hardware input handling, display independence, FPS control, audio queue limits, PCM clocks and the notification model. The DriveDeck 0.6.8 and 0.6.9 adapters are chosen by the exact checksum of the original and verify the contract before modifying the APK.
- Integrated build 19: APK and instrumentation APK built; 1185 unit tests, 0 failures, 27 skipped; lint 0 errors. Bugs found during checking were fixed: loss of child window focus, premature stop of the audio wait, an unbounded PCM queue and a race in applying the bitrate.
- Historical backend result before VDM: Android 13–16 kept independence under PIN, while Android 17 returned the shared group0. This defect was fixed by the new VDM path and no longer describes the current Android Desktop; positive results are given below.
- The initial Android 13–17 implementation matrix was completed; later changes need their own regressions. The final functional build 21 passed 1188 unit tests (0 failures, 27 skipped) and lint with no errors. Full-screen Settings and returning with a real tap on "Home" in DriveDeck were also checked visually on Android 14.
- Tasks that require a real car remain in manual acceptance: Bluetooth/Wi-Fi Direct of a specific head unit, its microphone, cover art display on the cluster and the final decoder/audio delay. Emulator and protocol checks do not substitute for these results.
- After the functional matrix, the user's original PNG was applied without changing its content. The adaptive icon, home screen and initial setup images, notifications and the video stream placeholder were replaced. The status bar uses a single-colour head unit and phone glyph.
- Final build 23: APK 0.6.0 code43, 1188 unit tests, 1161 passed and 27 skipped due to missing AA certificates; no failures. Lint: 0 errors, 141 warnings. On Android 14 the home screen, initial setup, a real pairing notification, the adaptive icon and 1280×720, 1024×768, 640×480 waiting frames were reviewed. The APK, guide, DriveDeck patches and checksums were prepared in a local kit; publishing was deferred.

## Repeated audit at the user's request

The repeated audit started from local commit `511f74a`, without publishing. The history is kept below; the current result refers to build 47. Having an implementation and a passing emulator test are not the same as meeting a hardware requirement on every firmware.

1. [x] Re-check the original HeadSwap and the official component releases.
2. [x] Independently check all 16 requirements against code, call paths and primary results; identify limitations and real defects.
3. [ ] Fix confirmed defects and run the related regression checks.
4. [x] Assess the real scope of refactoring and the remaining architectural limitations; do not substitute mechanical rewriting for verification.
5. [ ] Prepare a status table for each requirement and, if anything changes, update the local 0.6.0 kit.
6. [x] At the user's additional request, re-check the fresh release of the original HeadSwap: date and tag, changes relative to the examined sources, applicability of fixes to our profiles. 4.1.1 (`43c32c6a`) was checked; the result is in `UPSTREAM-RELEASE-0.6.0-REVIEW.md`. Release wording was checked against code; there are no new mandatory transport/media/input ports after the examined base.

## Mandatory continuation: Android 17 locking

The user clarified that independent head unit operation under a real phone lock is mandatory. Blanking the panel does not satisfy this requirement. Packaging the final 0.6.0 was deferred until the original's working VDM mechanism was checked and adapted; publishing remained forbidden until manual acceptance.

1. [x] Reproduce the original's VirtualDevice on a disposable Android 17: standard CDM associate without synthetic restore, a separate group1, a real PIN/keyguard with the panel OFF, new frames and touches continue. Evidence: `../artifacts/runtime-qa/0.6.0-vdm/api37-pin-lock-positive.json`. The association and test PIN created by the test were removed, and the original roles were kept. This is the initial proof of the mechanism; the later production integration was confirmed separately.
2. [x] Integrate a shared backend for the parent and child windows of Android Desktop/DriveDeck. Keep the owner check, producer shutdown before Surface release, IME and protocol17 input handling. Do not mix isolated and regular displays within one session.
3. [x] Integrate the host lifetime and recovery with the main activation. Samsung42 confirmed activation from the phone and recovery after a USB reset through the saved pairing/available TLS listener without a computer. Global TCP 5555 is not enabled; without a listener, recovery is not guaranteed. The new shared app/notification UI is checked separately in build47.
4. [ ] Finish the final regressions and the kit after VDM: the basic PIN/input/audio/IME checks and the Samsung42 physical lock/USB recovery are already confirmed. The new fullscreen/notification/setup changes in build47 are still being checked; the kit is not sealed yet.

The pass completed before VDM is kept separately: main APK build33 (`e6e5b32dff72354005486f74e995a472502c4d559e14da44e6a627fdb704e021`), QA build34, 35 successful version/group combinations of instrumented checks on API33–37. Primary files and hashes are listed in `../artifacts/runtime-qa/0.6.0-audit/matrix-main33-qa34.json`. This is a checkpoint, not a claim that independent Android 17 locking is ready.

## User addition: notifications and regressions before manual acceptance

All items refer to 0.6.0; publishing is still deferred.

1. [ ] Finish the code333 runtime check: opening the shade from the top-left area of the DriveDeck status bar is implemented; the previous code332 remains a separate verified point.
2. [ ] Finish the runtime check of opening a card: only the current Activity PendingIntent of the same publisher/UID/user in our own fullscreen host is implemented; refusal for a cancelled/foreign action and under PIN. Build47 checks are pending.
3. [x] Compare navigation with 0.5.1, fix the VDM UID/attribution regression and the phone-lock guard. Samsung46 confirmed real Yandex Assist and changing CarLife NAVI packets. The physical Honda remains manual acceptance; this item does not mean it PASSed.
4. [ ] Finish investigating the full delay path: raw VDM/PIN input passed a three-minute test without delay growth; this is not a check of the encoder/CarLife/receiver buffers. Continue the transport bench and measurement on the head unit without fixed compensation.
5. [x] Add custom Mbit/s and resolution values with bounds checks and persistence; build47 unit checks passed.

### Current checkpoint: build47

- Build and QA are ready. 1247 unit tests, 0 failures/errors, 27 AA skips; 7 SDK tests; lint: 0 errors / 156 warnings. The new runtime checks of notifications and the shared pairing flow are not yet declared passed.
- Samsung42: activation from the phone, a real side button/PIN, picture and touches on VDM; USB reset recovered through a new TLS endpoint and saved keys with the same app PID. Music got pause/resume ACKs. Wi-Fi/wireless debugging were on; TCP 5555 and the computer command were not used.
- Samsung46: the HUD reader under PIN reads the real Yandex card. The transfer confirms a change of direction 3→12 and distances 2000/2100/2200 m. This does not prove car movement or output on a physical Honda.
- AUTO: USB has priority; without a configured head unit it stays in the USB wait. When the transport changes, the new session starts after the previous one closes. Unit guards PASS; a real wireless head unit and handoff await manual testing.
- The main menu was restructured into Connection → Profile → Connection type; before activation, initial setup is at the top. Re-entry, hiding the block after confirmed access and a single app/notification attempt are implemented. The updated runtime transitions are still being checked.
- Earlier matrices/kits remain historical. The final 0.6.0 kit is not sealed; publishing on GitHub is not allowed until manual acceptance.

Primary files: `artifacts/0.6.0-local/samsung-vdm/phone-activation42-sanitized.txt`, `physical-lock42-summary.json`, `usb-replug42-logcat.txt`, `HeadSwapDesk-build46-current.log`; AVD `artifacts/runtime-qa/0.6.0-vdm/api37-latency-summary-build45.json`. Overall current status: [AUDIT-0.6.0.md](AUDIT-0.6.0.md).

## Reorganizing settings into sections: 9 November

- [x] Compare the full set of previous settings and actions, keeping their handlers and value keys.
- [x] Add seven pages and a shared list with current values. Keep profile, connection and activation on the home screen.
- [x] Keep the visibility of dependent settings; explain unavailability rather than hiding the timer and blanking method.
- [x] Keep navigation history, section and scroll position when the Activity is recreated; update the guide.
- [x] Check the build, large font, row accessibility and real actions on Android 16/17 (main53/QA54).
- [x] Check Android 13 and the fixed status of a disabled pairing channel: the real system toggle, jumping to the channel and status recovery (main55).
- [x] Check fullscreen Back and notifications on Android 13/14/16/17; prepare a local build55 kit with both APKs and the guide. Publishing is still deferred.

## Repeated audit of 19 requirements

- [x] Check each item against the source and primary results; remove outdated pending notes from the report.
- [x] Check the official DriveDeck/CarBridge releases and the real availability of the CarBridge APK with size/SHA.
- [x] Close the Android 15 gap: the new Settings and notifications on main55/QA56, including hardwareBack, pass.
- [ ] Unfinished functional requirements and hardware acceptance are listed in AUDIT-0.6.0.md; this audit mark does not declare them done.
