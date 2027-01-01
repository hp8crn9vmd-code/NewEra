# 0.6.0 input and locking audit

Date: 2026-11-09. Items 4–7 of the original plan were reviewed. Audit base: `511f74a`; original HeadSwap: `8ab72c8846e7777ac355ae6260ab1ce78cba0af4`. Later upstream changes up to `5c2b66778a650f1b612846e91f98b31aceb7bd06` affect the music slots, not these mechanisms.

This is a repeated audit: previously passed tests do not mean the requirements are fully implemented.

## Gaps found

| Item | Finding before the fix | Action |
|---|---|---|
| 4, locking | On the tested API33–36, the parent and child displays are independent; API37 returns group 0, and the physical lock also turns off the projection. | An honest capability status and panel blanking without a lock were kept. Universal power-button behaviour is not claimed. |
| 5, double Back | The voice command was handled outside the service, so it did not reset a previous Back. A direct child touch also did not reset the sequence. | An explicit `resetHardwareInput`, internal protocol 16, was added; reset on local actions, Home and child touches. |
| 6, Alice | `ASSIST`/`VOICE_COMMAND` are not equivalent to the Alice button inside Navigator. A voice conversation and input from the car microphone were not tested. | **PARTIAL**. The hidden 1×1 display, dragging/closing Yandex tasks and parsing its internal transitions were not ported. |
| 7, rotary knob | In our own catalog, rotation was DPAD_UP/DOWN: that moves by rows, not by each app. NAVI was lost, and MUSIC could fall into system key handling. | Our own semantic focus, scrolling, tilts, OK, a visible frame, control of side buttons. In third-party windows, the old DPAD. |
| 7, key target | The new runtime on API37 reproduced the parent from getTasks(1) after a real child touch. Multi-display focus is not the same as the task list order. | The global task-order reader was removed. The service keeps its own live token of the last successful launch/touch; Home, closing a child and a new generation invalidate it. |
| Wireless profile | `AndroidDesktopActivity` still had two wireless bans, for component dashboard launch and the panel request. | Only those bans were removed; a current live parent/session and the user's consent are still required. |

## 4. What the display policy really guarantees

`DesktopModePolicy`, `DesktopDisplayIsolation`, `DelegatedDesktopRuntime` and `DexUserService` request an independent group and ALWAYS_UNLOCKED only when the matching temporary permission is present. The actual group is checked, not just successful Surface creation or the presence of the permission. The wake lock is tied to the confirmed group of our own display. There is no removal of the phone password, keyguard unlocking or global lock disabling here.

Previously saved instrumented evidence is in `artifacts/runtime-qa/0.6.0-input-matrix` of the neighbouring working directory. `api33..36-display-isolation.txt` record a real PIN keyguard, the internal panel OFF and the projection ON. `api37-display-isolation.txt` records group 0 and both panels OFF. The probe finishing successfully does not mean independence is supported: you need to read `independent`, the group and the screen states.

This cannot be generalized to all Android 17 firmware. The current public AOSP main has regular OWN_DISPLAY_GROUP handling in `LogicalDisplayMapper` and `VirtualDisplayAdapter`; the original separately documents `separate_timeouts`, and the API37 available to us actually returns group 0. The specific implementation of this branch is not confirmed by the public main we reviewed. So the app goes by the capability of the observed display, not by the Android version number.

Samsung DeX uses Samsung's own standard path and its own flags. This is a meaningful manufacturer profile, but the new independence of its physical lock was not tested on a real Samsung in this audit. Also, an app that stops working on its own when the user locks, or forbids secure projection, is not required to keep rendering just because the display is ALWAYS_UNLOCKED.

### Is there a proper VirtualDevice without a fake CDM association

In the reviewed AOSP, `VirtualDeviceManagerService.createVirtualDevice()` requires CREATE_VIRTUAL_DEVICE, an association belonging to the calling UID/package and, with `persistentDeviceIdApi`, the APP_STREAMING, AUTOMOTIVE_PROJECTION or NEARBY_DEVICE_STREAMING profile. A regular Bluetooth association with `profile=null` does not pass this profile filter. `AssociationRequestsProcessor` obtains the matching role before saving a profile association. The streaming roles have `systemOnly=true`; automotive also has `static=true`. The permissions to request a streaming profile have the signature|privileged level. A temporary CREATE_VIRTUAL_DEVICE alone, or user confirmation of a real Bluetooth device, is not enough for a user-installed APK.

The original `VdmHostMain` creates an association for `com.android.shell` through a synthetic restore payload and a fallback shell command. This is not a regular user CDM flow, and it was not ported.

A less categorical option was checked separately: the system Shell package does declare the streaming-profile permissions. A real, user-confirmed association on behalf of Shell could **theoretically** be used by a separate Shell host. This is not our APK's association, and our main process cannot use it under its own UID. Such an architecture would require separate research into the privileged host's lifecycle on adbd/USB restart, the real CDM UX and a hardware head unit. It is not implemented and is not presented as a universal solution found. OEM/system integration remains the standard way to grant the role; the current installation supports HeadSwap panel blanking without keyguard.

The existing model exception `PhonePanelPolicy.needsPhoneCurtain(HONOR, ABR-LX1)` is kept. It chooses dimming instead of hardware blanking on a device where the projection was previously seen to turn off. This is a specific exception, not a universal capability check. Removing it without re-testing this phone could cause a regression; its presence is not hidden.

## 5. Back and routing

The first Back is not delayed to wait for a second one; the priority of our own child with an open IME is kept. A second completed press within 500 ms returns the selected desktop. A repeated single DOWN does not count as a second press. DOWN/UP hold one live display token; closing a child does not move the UP to another window.

The new explicit sequence reset is needed for local semantic input and the voice command, which do not go through `injectKey`. It is a service method with the same `enforceClient` and serialization, not a fake KEYCODE_UNKNOWN. `showDesktop` and a direct child touch also reset the previous Back. In the fallback Samsung ADB connector, the sequence was already reset on any other key; raw NAVI/MUSIC are no longer injected either.

A repeated `HardwareInputProbe` on API37 (`api37-hardware-input-build24.txt`) revealed a bug: the first RunningTask pointed to the parent after a child touch. The earlier PASS with a single child did not prove that task ordering was reliable. `DesktopFocusReader`, its gateway API and the runtime query were removed. The target is now chosen from the token of our last successful launch/touch; both halves of a key gesture are still pinned to one token. Home switches to the parent, removing a child immediately invalidates its selection, and a new Session does not inherit the old selection. The assistant passes the ID of the actually launched display of our own through a checked private API. The IME priority for Back is kept separately.

A new regression switches between two real children with touches, then checks the key events received in each test window's log, rather than the questionable getTasks value. This is a check of producer/input routing; it is not presented as a separate check of the compositor geometry of two tiles. In build26 this scenario passed on API34, but API37 revealed a separate early input: the second Task was already registered while the touchable window did not exist yet. In the saved logcat, `interceptKeyBeforeQueueing` took 4950 ms because of a WindowManager transition; the input service deadline is 2000 ms. The injection mode is already ASYNC. The new QA waits for a real frame of its own test window and the focus callback, then sends exactly one touch and checks its delivery before the key. This is not retrying until it works and not increasing the production timeout.

**Unpassed edge case:** a hardware key right after a child launch, before its window is ready, can still fall into the slow system transition policy. Fixing the choice of our own token is not declared a fix for this race. A separate production readiness solution before the first window is not implemented; the test guarantees apply to ready windows.

## 6. Why a standard Intent does not mean "Alice as in the original"

`DesktopAssistant` checks real exported ASSIST/VOICE_COMMAND Activities and does not move tasks from the phone. A STANDARD entry can get a separate task; a singleton is allowed only with a confirmed task on our own screen and full access to the task list. This is a safe placement restriction, but not a Yandex contract for opening the built-in Alice in the current Navigator window.

The original `PhoneAssistant`, `LauncherActions` and ADR0034 use the separate "Yandex with Alice" app, its AssistantActivity/MainActivity, a hidden child screen and task monitoring. The ADR explicitly describes moving the phone window during the first seconds, closing extra Navigator tasks and a window that once stayed behind and intercepted gestures. These dependencies on Yandex's internal implementation contradict the requirement for a universal solution and were not ported.

The official Navigator help describes the Alice button inside the app, the microphone permission and voice activation; no universal external Intent for this button is published in the documentation reviewed. The lack of such a contract cannot be replaced by guessing an Activity/URI.

The CarLife microphone in `AaBridge` is routed to `AaPeer.sendMicPcm`. The desktops do not implement this method; the Android Auto `AapSession` does. So capturing USAGE_ASSISTANT to play back answers and launching an Activity do not prove voice input through the car microphone. The honest status of item 6 is **PARTIAL**, with no claim of compatibility with Navigator/the head unit microphone.

## 7. The fixed rotary knob contract

`DesktopHardwareUi` registers only a live Activity of our own on a specific secondary display. The connector re-checks the generation and ID after switching to the main thread. The catalog intercepts rotation/tilts/OK only when the catalog itself is shown; another app keeps the DPAD fallback. Our own elements are determined by the Activity's model, without Accessibility, UIAutomator or reading third-party app windows.

`DesktopKnobFocus` works with stable app and control IDs, including rows not yet visible. Rotation moves one element at a time, tilt moves by geometry. Selection scrolls the list, and the frame is drawn inside the card. The first move or OK after a touch only shows the frame; a hidden target is not activated. The catalog, pinned apps, Back, Home and the selected component's button take part in the traversal.

NAVI/MUSIC in our own Android Desktop use only standard MAIN+APP_MAPS/APP_MUSIC category handlers. If there are several candidates without a default, the user chooses; if there are none, the catalog explains that no supported handler exists. Packages are not guessed. DriveDeck/DeX do not get a fake NAVI=65538 or an Android MUSIC that the system might handle on the phone: these launcher actions are not declared there. Rotation/directions/OK for another app's window require DPAD support in that app.

`DesktopKnobFocusTest`, `DesktopKnobProbe` (real catalog, offscreen scroll, frame pixels, touch/reveal, OK→child, Home) and new `HardwareInputProbe` checks were added. The new `wireless-dashboard` uses an external test-APK provider with a real Binder v1 and checks that Settings appears in a child and that the panel confirmation dialog appears with wireless=true. Transport session readiness is set by the bench; physical Wi-Fi and power are not checked by this probe. The re-run on API37 with production build26 and QA build27 passed on the first attempt: `hardware-input` confirmed both children in turn, Back and the sequence reset; `desktop-knob` 210 actual frame pixels, offscreen scroll, touch/reveal, OK→child and Home; `wireless-dashboard` a real external Binder, Settings in a child window and the panel dialog. The main APK did not change between the failed QA26 and the successful QA27. The `api37-*-build27.txt` files and the failed `*-build24.txt` / `*-build26.txt` are kept in `artifacts/runtime-qa/0.6.0-audit` of the working directory.

The causes of individual bench errors are not masked by retries: (1) TaskInfo appeared before the window was ready and led to early input; we now wait for our own frame/focus and the delivery of the single touch; (2) the ImageReader callback read the buffer after the reader was closed; we now detach and drain first; (3) the provider broadcast was not synchronized with registerReceiver; the first and only request now follows the external process's ready marker; (4) on API35 a NoSuchMethodError was confirmed for the test's Files.writeString; QA28 uses a compatible FileOutputStream/UTF-8. The last fix affects only the test APK and the external fixture's readiness log. The result checks (real key, pixels, child task, dialog) are kept. The main build26 passed this targeted matrix on API33–37: seven probes each (hardware-input, desktop-knob, wireless-dashboard, pairing-ui, wireless-opt-out, media-artwork, surface-timing). API33/35/36 and the API34 provider re-run use QA28 with FileOutputStream; API37 uses QA27. API34 hardware-input was also re-run with QA28 and strict window readiness. All original failures are kept; the main APK did not change in these re-runs.

### An additional case found: our own modal dialog

After this matrix, a read-only review found a functional gap: `hardwareAvailable=false` during three of our own AlertDialogs sent DPAD/OK to the underlying child. A child IME could also pull Back away from the modal window. The fix is not hidden behind the initial PASSes: it required a new build29 and a separate check.

Now a visible dialog of our own live parent receives a complete DOWN/UP pair on one captured instance. Navigation happens only inside its decor; even an unhandled key at the edge is consumed. For a list, rotary uses DPAD; for a row of buttons, standard sequential focus. When closing on DOWN, the UP is not redirected to another window. This does not read third-party app windows.

Back stays in the single service `DesktopBackSequence`: private protocol16 `injectModalBack(parentDisplayId)` checks the current parent and sends one pair to the parent without requesting the child app's IME. UP uses the same pinned token; a second regular Back keeps the return to Home. No new public SDK for components is introduced. An old private service is rejected by the startup gate before the new method is called, with a request to re-activate.

The `wireless-dashboard` runtime regression checks a real external Binder → dialog, rotary/DPAD → Cancel → OK, no change to the panel, reopening, ignoring the old ID and closing with service Back. `hardware-input` checks modal Back → regular Back → Home on a real parent. On API34 and API36 both new checks passed on main/test build29 on the first run. API33 passed the shared Back sequence and rotary/OK check, but stopped before sending modal Back on the `hasWindowFocus` condition: global focus is not the same as input window readiness on a separate parent. QA30 tried to identify the InputDispatcher window by a title changed after show; a live dumpsys on API37 confirmed that the input channel keeps the original Activity name. This is a second bench readiness-condition error, before Back is sent. Instead of global focus/name, QA31 waits for OnDraw of the exact decor of our own and the end of its traversal, checks the parent ID, isShown and layout, then sends exactly one Back and requires real closing. The InputDispatcher state is kept for diagnostics only. The main build29 is not changed by this; the result of the other modal checks is added after they run. The pinning PopupMenu is not extended by this path and remains a separate menu opened by touch.

## APK provenance in the repeated checks

- Base targeted matrix after the audit: main build26, SHA-256 `011d4f4782b98e4f214b341653d75f1398f4d7155e4abbcbbdfcc281f9e4b4be`; QA27/28 changed only readiness conditions and test APK compatibility.
- Additional fix for our own modal windows: main build29, SHA-256 `dc4e0b7960b1274de52b89a774600f6222c16cae4d980181decafd4acf46b05e`; a separate re-run of `wireless-dashboard` and `hardware-input` covers the changed paths. Media/transport/activation main did not change after the base matrix.
- Failed runs are kept separately with a build suffix; final files without a suffix denote the latest check, not deleted history.

## Primary sources

- [VirtualDeviceManager and the restriction to system roles](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/companion/virtual/VirtualDeviceManager.java).
- [VDM: UID, package, association and allowed profile](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/companion/java/com/android/server/companion/virtual/VirtualDeviceManagerService.java).
- [Role grant before saving an association](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/companion/java/com/android/server/companion/association/AssociationRequestsProcessor.java).
- [PermissionController roles](https://android.googlesource.com/platform/packages/modules/Permission/+/refs/heads/main/PermissionController/res/xml/roles.xml).
- [System Shell permissions](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/Shell/AndroidManifest.xml).
- [Virtual display flags and groups](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/display/VirtualDisplayAdapter.java).
- [Official help for Alice in Navigator](https://yandex.ru/support/navigator/ru/alice).
