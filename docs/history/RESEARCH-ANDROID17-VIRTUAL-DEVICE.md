# Android 17: an independent screen under a real PIN lock

Date: 2026-11-09. Research on a new disposable AVD `headswap060-vdm-api37`, `emulator-5860`, separate ADB server `5156`. The user's Samsung was not touched. The production APK was not changed: main33 SHA `e6e5b32dff72354005486f74e995a472502c4d559e14da44e6a627fdb704e021`. QA35 SHA `4c2c1f1094d017110bc460f1c3c05ab336a8ebfbb25c646da2040bac631a2509`.

## Result

**The VirtualDevice mechanism works on the tested Android 17:** the screen of a real Activity of another UID keeps updating and accepts touches while the main screen is off and the phone is really PIN-protected and locked. The last frame is not passed off as a working stream: new timestamps, changing pixels and the reaction to a separate touch were checked.

The initial experiment below proves one VirtualDevice/VirtualDisplay in a separate shell process. A check of the production integration with a parent and child windows is added as a separate section at the end. Physical USB reconnection, Samsung and a specific head unit need their own testing.

## Verified API limits

- The framework.jar of this exact API37 has only `VirtualDeviceManager.createVirtualDevice(int associationId, VirtualDeviceParams)`. There is no overload without an association in either the manager or the Binder interface. The same-named method with a single `params` in AOSP is `VirtualDeviceManagerInternal.LocalService`, available inside `system_server`, not to apps.
- The regular HeadSwap UID has neither `CREATE_VIRTUAL_DEVICE` nor `ADD_ALWAYS_UNLOCKED_DISPLAY` before activation. After a limited `UiAutomation.adoptShellPermissionIdentity`, both rights are actually available. Shell gets them through the `SYSTEM_SHELL` role; the permission's absence from the Shell manifest does not mean there is no grant.
- Rights alone are not enough: `createVirtualDevice(-1, params)` passes the permission check and is rejected with `No association with ID -1`. A CDM record of the matching owner/profile is needed.
- Taking over someone else's role or removing the PIN is not required for this. The prototype uses the real UID2000, a `com.android.shell` AttributionSource and its own experimental CDM record; the UID check in the service stays in place.

Primary sources: [VirtualDeviceManager](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/companion/virtual/VirtualDeviceManager.java), [VirtualDeviceManagerService](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/companion/java/com/android/server/companion/virtual/VirtualDeviceManagerService.java), [limited inheritance of Shell permissions](https://developer.android.com/reference/android/app/UiAutomation#adoptShellPermissionIdentity(java.lang.String...)). Results from the specific AVD image take precedence over conclusions drawn from another AOSP branch.

## Minimal positive experiment

1. CDM associations, roles and PIN state were saved. Baseline: associations empty, `secure=false`, `locked=false`; the helper checks `uid=2000`, `SDK=37`, `HARDWARE=ranchu/goldfish`.
2. Exactly one record was created with `cmd companiondevice associate 0 com.android.shell 02:48:53:06:00:37 android.app.role.COMPANION_DEVICE_APP_STREAMING false`. ID1 was returned. `apply-restored-payload` was **not used**. The named syntax printed by `help` was not actually supported by the active parser: `--mac-address` was taken as the MAC and rejected without changing any records. This calls for checking the result rather than trusting the help text.
3. The shell helper created a VirtualDevice with `LOCK_STATE_ALWAYS_UNLOCKED`, then a trusted own-content VirtualDisplay of 640×360, 128 DPI. Display2 got its own group1. Only `VirtualDeviceLockFixture` from a separate test APK was launched. It has no `showWhenLocked` and no `KEEP_SCREEN_ON`; its changing drawing works only while the Activity is resumed.
4. A known test PIN was set on the initially unprotected AVD and `KEYCODE_SLEEP` was sent. Measured: `secure=true`, `locked=true`, physical screen `OFF(1)`, virtual `ON(2)`.
5. Within 1.5 seconds after locking, the number of new frames grew 483→496, PTS 373549262885→375200986969, and the CRC changed. A single `input -d 2 tap 120 260` changed the marker `touches=0→1` and the rectangle colour from cyan to magenta. The phone stayed protected, locked and off. After the touch, 510 frames had been received.
6. The helper closed the VirtualDevice normally. Only the verified test record ID1/unique MAC was removed. Only the PIN created by the test, with its known value, was cleared. Baseline restored: associations empty, secure/locked false, one physical display left. Role holders match the baseline; only the technical `packages_hash` changed, not the role assignment.

The temporary helper initially could not read KeyguardManager from `app_process`: Android 17 requires ApplicationSharedMemory initialization for WindowManagerGlobal. The diagnostic read was replaced with a read-only ITrustManager Binder; no lock bypass or change to global framework flags was used.

## Evidence

Workspace directory `artifacts/runtime-qa/0.6.0-vdm/`:

- `api37-gates.txt`: real permissions before/after adoption, the method list, the negative association gate.
- `api37-helper-baseline.txt`, `api37-after-associate.json`: the exact baseline and created record.
- `api37-cmd-associate.txt`, `api37-cmd-associate-positional.txt`: the difference between the help text and the active parser.
- `api37-pin-lock-positive.json`, `api37-frames.csv`: secure lock, groups/states, new frames and the touch.
- `api37-before-pin.png`, `api37-locked-after-touch.png`: reviewed images of the real test Activity.
- `api37-after-cleanup.json`, `api37-role-*-cleanup.txt`, `api37-display-after-cleanup.txt`: targeted cleanup.
- `HeadSwapVdmProbe.java`, `helper-dex.zip`: the reproducible temporary helper. Production does not depend on it.

The option of pre-allocating displays through a short-lived shell factory was not chosen for production. The implementation keeps the real shell owner UID in a limited VDM host; all native create/resize/release go through it, without moving callback tokens between UIDs.

## Production host: build40

Main APK SHA `c33db1b5c32cf4dbc0376ac528cef4884583a5a7f19926deb38163a871160827`, QA SHA `e5e1a618d8a8f5bc1bdbcb3c7dd2ceeca2d50762032f7014be43b940588b8021`. Checked on the same disposable API37, exclusively with `-s emulator-5860`.

`vdm-runtime` uses the real `VdmHostBootstrap`, a one-time nonce, a provider that checks UID2000/a live PID, `DelegatedInputGateway`, the delegated producer and the shell `VdmHostCore`. Result PASS:

- A 1280×720 parent and a 640×360 child window are in the same non-zero group3.
- Under a real PIN lock the physical display stays off; 7 more frames with new timestamps were received, and a touch changed the marker of a separate test app. The PNG was reviewed: `touch=1` and the magenta rectangle are visible.
- A second child window was created while already PIN-locked; changing the first one's DPI to 160 and closing the second were confirmed by the platform.
- A normal stop removes all native displays with an ACK, leaving the host usable for the next session. Ending the activation causes a real death of the host Binder.
- After the test, `secure=false`, `locked=false`, associations empty; the test PIN and only our own association were removed.

The real `ManualAccessLauncher --audio --screen` was checked separately: a new activation and a repeat of the command within the existing lease both return `HEADSWAP_READY`. The heartbeat confirms the keyboard, the audio route, panel control and the independent screen. Only the verified PID of our own host was killed; app PID6334 survived. A repeated manual command restored the host with a new PID6548 instead of 6397 and a new authenticated handoff. This tests recovery through a computer, not self-recovery without available ADB.

The history of found bugs is kept: build36 did not start the bootstrap because the QA `Runtime.exec` was given a shell assignment instead of argv; build38/39 revealed an unstable generated aconfig Flags name in app_process. The production parser is now detected with a negative command using a deliberately invalid MAC before creating the association, checking that the baseline is unchanged. The first build40 QA was mistakenly run without the process-level `--no-hidden-api-checks`; it was repeated with the same flags as the regular activation, without changing the production group guard.

Additional evidence in the same directory:

- `api37-vdm-runtime-build40-hidden-api.txt`, `api37-runtime40-before-lock.png`, `api37-runtime40-locked-touch.png`, `api37-runtime40-pass-cleanup.json`.
- `api37-manual-activation-build40.txt`, `api37-manual-reactivation-build40.txt`, `api37-manual-heartbeat40.json`.
- `api37-manual-host-recovery40.txt`, `api37-manual-host-recovery40.json`.

QA41 SHA `3d168458d9f982e31b04a6999e3269b507cc2ca1361301df1216815fcde2f573` with the same main40 additionally confirmed creating a new parent after a full stop while the PIN lock persists (`newParentSessionWhilePinLocked=true`). `hardware-input` and `desktop-knob` also PASS through the real host: focus of two child windows, touches, rotary/OK, double-Back/Home, regular Back without IME, rejection of a stale host callback. Results: `api37-vdm-runtime-main40-qa41.txt`, `api37-vdm-hardware-input-main40-qa41.txt`, `api37-vdm-desktop-knob-main40-qa41.txt`.

DriveDeck created Settings/Clock child tasks and brought them back via Home. Its fullscreen frame was reviewed and does contain Settings and separate Back/Home buttons. However, the old QA histogram gave a false negative on API37's small grey font (105 dark samples against a threshold of 250), and the split capture was taken before the child apps' frames appeared. So the screenshot/single Home tap/full split in this pass are not declared fully verified: it is the QA wait that is being fixed, and production is not changed based on this result.

At the build41 point, showing/closing the IME and a fully drawn component split through VDM, recovery through our own TLS pairing, physical USB and OEM firmware were not yet confirmed. These items are not substituted by the result of a separate host test.

## The limit of a USB restart without Wi-Fi

An already live host does not use the ADB socket continuously: regular CarLife and locking the phone do not require re-pairing. But `setsid`/`nohup` do not turn a shell process into an Android app process and do not move it out of the `adbd` service cgroup. AOSP `Service::Reap` and stopping the service kill its process group; a separate POSIX session does not avoid this mechanism. [AOSP init/service.cpp](https://android.googlesource.com/platform/system/core/+/refs/heads/main/init/service.cpp)

The original at `8ab72c8` notes this explicitly in `dex/VdmHostRestart.kt:16–20`. Its way of recovering without Wi-Fi on Samsung includes changing the mode of adbd itself: `pinViaAdbd()` sends `tcpip:5555`; later the saved port, 5555, `service.adb.tls.port` and mDNS are tried. The `ADB_ENABLED` check and limiting to Samsung are additional OEM conditions of the original, not universal Android permissions.

In AOSP, `tcpip:PORT` calls `restart_tcp_service`, and the `service.adb.tcp.port` property makes adbd listen on TCP/VSOCK. This is a change to the system debugging listener, not a private local VPN or an ordinary app capability. Our recovery does not apply it silently. [ADB services.cpp](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/daemon/services.cpp), [ADB main.cpp](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/daemon/main.cpp)

The current implementation's guarantees are limited to the following conditions:

- The host is alive: Wi-Fi is not needed for display and touches.
- The host has exited, the app activation is alive and a real ADB listener of our own is available: bounded recovery with the existing keys and a new nonce is possible. Manual recovery has already been verified; the TLS check is done separately.
- The host has exited, and Wi-Fi/wireless debugging turned the listener off, or its port changed and cannot be discovered: automatic recovery without a computer is not currently guaranteed. A saved port alone does not create a listener.

No change to adbd's global mode or OEM settings checks was made. A physical USB reset on a specific Samsung must separately show whether the host stays alive and which listener is available after switching to CarLife.

## Real Samsung check, build42

A separate physical run confirmed activation from the phone over Wi-Fi and self-recovery after USB disconnect under a real lock. This measurement was done by the owner of the main task on a Samsung; an AVD does not substitute for it.

- `artifacts/0.6.0-local/samsung-vdm/phone-activation42-sanitized.txt` and `physical-lock42-summary.json`: the phone activated access on its own; the physical panel in DOZE and keyguard locked, VDM group24 and parent139/child140–141 stay ON, picture and touches confirmed by the user.
- `usb-replug42-logcat.txt`: after EIO/cable disconnect, the old TLS port stopped responding. The app kept PID16023, discovered a new listener, restored host18726 and group25 with parent142/child143–144. Music got pause/resume ACKs, and new DriveDeck video was seen at the receiver. No extra activation, TCP5555 or computer command was used. Wi-Fi and wireless debugging stayed on.

Read-only discovery of `service.adb.tls.port` was added: only a valid port 1–65535 on 127.0.0.1, then the existing ADB keys and a check of the activation's private owner. The property is not changed and no listener is created. This added branch needs the next build; the physical PASS of build42 happened through the previous mDNS discovery.

A repeated UI first-pair on the AVD after VDM integration is not finished yet. The script mistakenly tapped the instruction text instead of the RemoteInput action and opened Settings; this counts neither as a successful pairing nor as proof of an app defect. The real phone activation and saved-TLS recovery checks on Samsung above remain separate positive evidence.
