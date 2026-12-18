# Plan for integrating VirtualDevice into HeadSwap Desktop

Date: 2026-11-09. The original plan was written before the local checkpoint `a3438e6` (main33/input17). **Update: the owner-preserving VDM host and the integration are implemented in the sources, private protocol18 is compiled and covered by unit tests; production runtime main40 on API37 confirmed parent/child in one group, a real PIN, continuing frames/touches, creating a child under the lock and resize/release. The other profile and failure regressions are still running.** The earlier main33 matrix does not prove the new backend works. The token pool below remains only researched and is not used.

The goal is a single standard `VirtualDevice` per active desktop session: the parent, both tiles and the fullscreen child belong to one device and its group. DriveDeck, the public component SDK, Surface handoff, the current DPI, IME and the Back/rotary fixes are preserved. The legitimate way of obtaining a VirtualDevice is checked by separate research; a synthetic CDM association, changing other apps' policies and disabling the keyguard are not part of this plan.

## What was established from the original's sources

The snapshot `8ab72c8846e7777ac355ae6260ab1ce78cba0af4` was studied: `VdmHostMain`, `VdmDesktop`, `OwnedDisplay`, `DelegatedDesktopRuntime`, `DelegatedInputGateway`, `IVdmHost`, ADR0033. According to the main agent, these mechanisms did not change in the current upstream 4.1.1.

- `OwnedDisplay` is a small `display / resize / release` interface. `LocalDisplay` wraps a local VirtualDisplay, `GatewayDisplay` a display ID with operations through the app gateway. This is a suitable minimal seam: our `DexUserService` already uses almost only these three operations.
- `VdmHostMain` runs under the real shell UID, holds a single `device` and a map of the VirtualDisplays it created. It hands a Binder to the app, checks the client UID and watches for the death of the app-lifetime Binder.
- `newDevice()` sets `LOCK_STATE_ALWAYS_UNLOCKED`; `VdmDesktop.hostFlags()` strips OWN_DISPLAY_GROUP/ALWAYS_UNLOCKED from the display request and adds DEVICE_DISPLAY_GROUP. The original reads the real group separately.
- **Not ported literally:** the original creates the shell CDM association through a synthetic restored payload/associate. That is not a standard user association.
- The original tries VDM separately for each display and creates a regular VD on error. For our requirement this is not enough: the parent could end up in the VirtualDevice and a child in the phone's group. A single backend choice for the whole session is needed.
- The original's shell host dies on some USB/adbd switches. ADR0033 describes restarting through wireless ADB and a separate Samsung `tcpip:5555` path. This is not proof of independence from Wi-Fi/ADB and not equivalent to our keeping the activation on USB reconnect. Automatically opening TCP5555 or introducing a manufacturer exception in the new implementation is not proposed.

Sources: [OwnedDisplay](https://github.com/YegorkaPomidorka/headswap/blob/8ab72c8846e7777ac355ae6260ab1ce78cba0af4/android/app/src/main/java/com/yegorkapomidorka/headswap/dex/OwnedDisplay.kt), [VdmHostMain](https://github.com/YegorkaPomidorka/headswap/blob/8ab72c8846e7777ac355ae6260ab1ce78cba0af4/android/app/src/main/java/com/yegorkapomidorka/headswap/dex/VdmHostMain.kt), [ADR0033](https://github.com/YegorkaPomidorka/headswap/blob/8ab72c8846e7777ac355ae6260ab1ce78cba0af4/docs/adr/0033-android17-vdm-shell-host.md).

## Architecture choice

We keep `DexUserService` as the single engine for the session, children, input and teardown. We add a display creation backend, not a second launcher and not a second registry.

```text
CarLife / codec Surface                  DriveDeck / component Surface
          │                                         │
          └──────── DexUserService Session ──────────┘
                    parent + ChildSession tokens
                    input protocol17 / DPI / limits
                              │
                        OwnedDisplay family
                  ┌───────────┴───────────┐
             LOCAL backend           VDM backend
           local VirtualDisplay     one VirtualDevice
                                    parent + all children
```

Recommended minimal form:

1. `OwnedDisplay` provides `display`, `resize`, a confirmed `release`, family metadata and the **native producer lifetime**. The metadata contains the backend, generation/family token, owner UID, native device ID and the link to the host instance; Android display IDs themselves are not a capability.
2. `DesktopRuntimeAccess.createDisplay(...)` takes lifetime/session information and creates the parent and an immutable family. `createChildDisplay(parent: OwnedDisplay, ...)` takes the backend **from the parent** and does not try to choose it again. This is a small change to two creation points; the factory does not hide a mutable global "current device" in a reused RuntimeAccess.
3. `Session.display` and `ChildSession.display` change type from VirtualDisplay to OwnedDisplay. The checks of geometry, the trusted flag, pixel limits, displayId>0 and parent/child not coinciding remain.
4. The LOCAL backend uses a thin wrapper over the existing VirtualDisplay; its behaviour on Android 13–16 does not change. In the VDM backend, the parent, two tiles and an extra fullscreen child are created by one family/device. Within the current limits that is at most parent + 2 tiles + 1 fullscreen.
5. A child creation failure in VDM is an error of that request with a correct rollback, **not** implicit creation of a child outside VDM. To switch to the compatible LOCAL mode, the whole session is closed, a new generation is created and the independent-lock capability is explicitly changed.

The Android Desktop and DriveDeck profiles and Android Desktop components use this one policy. Samsung DeX remains a standard vendor profile: moving its special eligibility/windowing requirements into a VirtualDevice is not planned without separate proof. VDM is not chosen just by a manufacturer string; a working factory and a verified capability of the specific session are required.

## Obtaining the VirtualDevice: a separate mandatory gate

`VirtualDeviceFactory` must return a device with confirmed authority. It isolates the result of the current research: an allowed no-association API, a real user CDM flow, or standard OEM/system integration. By the time this plan was updated, a separate shell prototype on API37 passed standard association creation through `cmd companiondevice associate` without a restored payload and creation of one VDM display: a real PIN/keyguard, phone OFF, the VD in group1 ON, continuing frames/PTS/CRC and a touch. This proves the independence mechanism for one display, **not** a completed parent/children integration, moving ownership into the app, or resilience after the shell dies. The exact runtime evidence and prototype parameters are kept by the main agent.

If the device can belong to the activated app process itself, the OwnedDisplay interface is still needed, but the shell host and the extra IPC are not. If the legitimate path requires the shell UID, we use a separate native host with a limited Binder contract. `CREATE_VIRTUAL_DEVICE` on its own is not considered proof of an allowed attribution/association/role.

For each factory result, the real UID, Android user, policy, deviceId and the way it was obtained are recorded. Matching the app user with `Process.myUid()/100000` in the shell host cannot be done automatically: shell is usually UID2000, and the app may be in a different profile. An unsupported profile must get an explicit refusal, not a launch in the main user.

## The option without a persistent shell host: limits of capability handoff

**Status: SOURCE-CHECKED, NOT IMPLEMENTED, delegation runtime pending.** The exact `android17-release` sources were checked, frameworks/base commit `94b4c163b7dfe5ce3607f7bb8456f9573f7de57d`. This differs from proof of a specific OEM's behaviour and from the ABI of the stable public Android SDK.

Handing the app only an `IVirtualDevice` and an app-owned lifetime Binder is not enough for later display creation. `VirtualDeviceManagerService.createVirtualDevice` checks `AttributionSource.enforceCallingUid()` and that the package belongs to the calling UID; `VirtualDeviceImpl.mOwnerUid` is taken from that attribution. The lifetime token determines the lifetime, not the owner. `VirtualDeviceImpl.createVirtualDisplay()` calls `checkCallerIsDeviceOwner()`: the owner UID or SYSTEM_UID 1000 is allowed, and there is no permission override in this check. Temporary CREATE_VIRTUAL_DEVICE/ADD_TRUSTED_DISPLAY/ADD_ALWAYS_UNLOCKED_DISPLAY do not turn the app's UID into shell. The regular `IDisplayManager.createVirtualDisplay` offers no alternative attach: it passes `virtualDevice=null` to the private internal factory. [VDM service](https://android.googlesource.com/platform/frameworks/base/+/94b4c163b7dfe5ce3607f7bb8456f9573f7de57d/services/companion/java/com/android/server/companion/virtual/VirtualDeviceManagerService.java), [device owner checks](https://android.googlesource.com/platform/frameworks/base/+/94b4c163b7dfe5ce3607f7bb8456f9573f7de57d/services/companion/java/com/android/server/companion/virtual/VirtualDeviceImpl.java).

A narrower option is feasible according to this source: shell creates **in advance** a limited set of VDs with `IVirtualDisplayCallback` Binders owned by the app/producer, and a device with an app-owned lifetime. The app then changes the size/Surface or releases an existing VD through `IDisplayManager`, presenting the exact callback token. In this version, `resizeVirtualDisplay`, `setVirtualDisplaySurface` and `releaseVirtualDisplay` clear the calling identity and reach `VirtualDisplayAdapter` by the callback Binder; there are no extra UID checks on these three paths. DMS `linkToDeath` is tied to the passed callback, not to the PID of the shell command that made the call. `IVirtualDevice.close()` also does not call the owner gate in the reviewed version. These exceptions must not be wrongly generalized to the device's other methods. [DMS](https://android.googlesource.com/platform/frameworks/base/+/94b4c163b7dfe5ce3607f7bb8456f9573f7de57d/services/core/java/com/android/server/display/DisplayManagerService.java), [VirtualDisplayAdapter](https://android.googlesource.com/platform/frameworks/base/+/94b4c163b7dfe5ce3607f7bb8456f9573f7de57d/services/core/java/com/android/server/display/VirtualDisplayAdapter.java).

For now this is a candidate for a **pool of native slots**, not a ready replacement for create/release. Our maximum needs parent + two tiles + fullscreen, and the app's generation leases stay separate from the persistent slots. Important blockers before choosing such a backend:

- The lifetime/callback tokens must be passed by the surviving process itself; a callback created by shell and merely forwarded to the app will still die together with shell. A separate test-only bridge is needed, without a production provider and without handing a callable device Binder to third-party components.
- Calling `releaseVirtualDisplay` destroys the slot irreversibly; the app UID will not be able to restore it after shell exits. So a regular session/child close must park the slot, while "End access" really destroys the family. This is a contract change that must not be hidden inside the existing `release()`.
- `setSurface(null)` makes the VD STATE_OFF, but does not destroy its tasks. Our current close uses `DESTROY_CONTENT_ON_REMOVAL`, so without explicit, confirmed removal of only that slot's tasks, an old app/its audio/IME could outlive the lease and reach the next component. There is currently no separate REMOVE_TASKS permission in delegated activation; it should not be added without justification and tests.
- `setSurface(null)` returns after changing the server-side reference and scheduling a traversal; this is **not** a proven fence for the native producer fully detaching from the previous Surface. The disposal ACK, the absence of old frames after a consumer change, and timeout/death must be proven separately. Simply waiting a fixed delay does not replace this contract.
- IME/device policies and creating new virtual input objects remain owner-gated; immutable parameters must be set before shell exits, and input/IME then left to our existing verified gateway. The correct actual owner UID and membership proof are needed.
- `IDisplayManager.aidl` still describes these operations as same-UID, despite the reviewed implementation. In another reviewed VDA revision, the ownerUid argument of release is used for quota accounting, not access checking; the mere presence of this argument does not prove the path is closed. Still, a successful API37 probe does not promise a universal cross-process API; the capability should be determined by the real platform, not by SDK_INT alone.

Minimal experiment: one app-owned device token and callback → transient shell create → shell actually exits → app attaches Surface/resize → new frames/touches under PIN lock → detach → attach another Surface with a new image → release → confirmed disappearance of the display/device after app death. Then, separately, four slots and repeated leases/tasks/IME. A negative create call from the app UID must confirm the owner gate. Until these stages pass, the choice between host and pool stays open; automatically enabling TCP5555 is required neither for the experiment nor as a hidden fallback.

## Shell Binder and surfaces

For the shell option we keep the chain `:delegated DexUserService → same-UID DelegatedInputGateway → authenticated VDM host`. The host Binder is not handed to components. The Shizuku backend can create the VirtualDevice in its own shell process after the same factory gate; then a separate host is not needed.

The proposed private contract is a typed family capability:

- authenticated `openFamily(producerLifetime, sessionLifetime, generation, desktopMode)`;
- `createParent(family, displayLease, Surface, validatedSpec)`;
- `createChild(family, parentLease, childLease, Surface, validatedSpec)`;
- `resize(family, displayLease, validatedSpec)`;
- `release(family, displayLease)` and `closeFamily(family)` with confirmation that the native release completed;
- metadata and an empty native-producer lifetime Binder.

This is a sketch of the contracts, not ready AIDL methods. Changes to the private AIDL require the next protocol version and the startup gate; component SDK v1 and the already verified meaning of `routeHostBack` protocol17 are kept.

The host checks the expected app UID/user, the current activation/session capability and the specific lease tokens. The handoff must be tied to the current one-time activation challenge so an old host cannot impersonate a new generation. A displayId alone, a display name, TRUSTED or "ownerUid=2000" does not authorize an operation on an arbitrary shell display.

Flags and ranges are set by our policy; arbitrary flags/names/sizes from an external component are not passed through to the host. PUBLIC/TRUSTED, geometry and Display availability in the app process are checked before registration. All parent/children must have one confirmed deviceId and a non-zero device display group; the requested flags alone are not enough.

The Surface is passed as a standard Binder parcel without copying the video stream. Each process holds its own received Surface reference. The host keeps it next to the native VirtualDisplay and releases it **after** VirtualDisplay.release; the gateway releases only its intermediate parcel reference, not the owner's Surface. An error/lost reply after create must close exactly the created lease, even if the displayId never reached the client. A fault test for this boundary is needed.

## The most important boundary: producer lifetime and ACK

Currently `terminateStuckService()` and `childProducerLifetime()` rely on the fact that destroying the DexUserService process also destroys its native VirtualDisplay. With a remote VDM host this assumption is false. Killing `:delegated` does not prove that the separate host has stopped writing to the Surface.

So a simple port of GatewayDisplay is **not enough**. All of the following are needed:

1. The host ties the family to the Binder of the producer process itself and to the app/session lifetime. Session.token alone is not enough: it may belong to a main process that is still alive after the producer died.
2. A normal `releaseChild/stop` returns an ACK only after the remote native release. The order is kept: forbid new operations → cancel input → revoke input/IME lease → native VD release → Surface release → unlink.
3. Through `childProducerLifetime()`, the component gets an empty Binder of **the process that actually owns the native VD**, not a callable VDM interface and not the Binder of the intermediate producer. The LOCAL backend keeps returning the existing producer lifetime.
4. If the intermediate producer died or hung with an unconfirmed release, the host must reliably close the associated family. The failure path needs a separately verified mechanism to terminate the native host itself when an ACK is impossible, so that its lifetime death really allows the consumer to dispose of the Surface. A regular death callback queued behind a hung create/release gives no such guarantee.
5. With one native host, only one active session family is allowed. A normal close may leave the host for the next connection; a late death of an old producer after unlink must not end the new session. If a reliable guarantee needs a separate host per family, that is a separate decision about launch/recovery, not a hidden detail of the wrapper.

This gate blocks production integration until the fault-injection tests are done. An ACK must not be replaced with a delay, polling for "looks like it's closed", or releasing the Surface after a timeout without proven removal of the producer.

## Registry, IME, input and geometry

`EmbeddedSessionRegistry` remains the single public arbiter: the component UID, opaque handle, parent owner, token and close future are kept. DriveDeck does not receive an Android display ID as a capability or access to the host. Inside DexUserService, the current children, hardwareTarget/token pinning, double-Back and task-revision checks remain.

`DelegatedInputGateway` registers a VDM display only by a confirmed family/lease, not by a shared TRUSTED. The existing checks of coordinates, number of pointers, action/source and generation are kept. Input stays on the current INJECT_EVENTS path to a registered displayId; switching to VirtualTouchscreen/VirtualKeyboard is not needed for the first port and would not mask unverified compatibility.

There is a specific IME ownership mismatch: `ShellDisplayIme.enable/isVisible` currently checks the app's expected owner UID. A shell-owned VDM display has a different owner. The actual owner must be passed **from the live family capability**, after checking membership/token/deviceId, or these two limited operations must be performed in the native host. Simply allowing any UID2000 or all screens named HeadSwap is not acceptable. We register LOCAL before launching the Activity; retry and revoke work on the lease identity. The keyboard, its Back and callback17 then go through the existing checks without a second input system.

`resizeChildDisplay` keeps the current order: cancel gesture → native resize of the same lease → check the result → update geometry/input registry. The ID/device/family do not change. The public renderConfig and dynamic DPI do not change; map buffer correction remains the same shared mechanism. The fullscreen child and both tiles must stay in the VDM family during swaps/resize and returning Home.

`DesktopDisplayIsolation` and the wake lock must read the **actual** display group/flags, check device family membership and the proven lock-state behaviour. We do not substitute `independent=true` just because the factory returned a VirtualDevice or setLockState was called. If a specific VDM framework expresses the unlock capability differently, its new interpretation is introduced only after runtime proof. The wake lock must not hold the phone's group 0.

## Launching Activities and Settings

We reuse the current explicit/exported/launcher checks, the protection against moving a phone task and `isActivityStartAllowedOnDisplay`. Before moving to a shell-owned display, background launch is checked separately: the original's ADR mentions START_ACTIVITIES_FROM_BACKGROUND. We do not add a broad shell `start-any-component` API as a workaround. If a standard app launch really needs an extra temporary permission, it is set up as a separate activation capability with a clear explanation.

`android:canDisplayOnRemoteDevices=false` is a separate app opt-out. In the reviewed AOSP GenericWindowPolicyController, its absence in ActivityInfo blocks the remote Activity **before** the default activity policy/exemptions; adding an activity exemption is not a way around this restriction. [AOSP check](https://android.googlesource.com/platform/frameworks/base/+/1ed460e656efeceb4f6203316a36c8667da6aef0/services/companion/java/com/android/server/companion/virtual/GenericWindowPolicyController.java), [manifest contract, default=true](https://developer.android.com/guide/topics/manifest/activity-element#canDisplayOnRemoteDevices).

The original does not solve this: VdmHostMain does not override this policy, and ADR0033 describes Settings as an assumption not yet tested by the author. It cannot be concluded that all Settings are forbidden: the reviewed AOSP Settings main has no such opt-out in the manifest, but OEMs and nested Activities may differ. [AOSP Settings manifest](https://android.googlesource.com/platform/packages/apps/Settings/+/refs/heads/main/AndroidManifest.xml).

Our UI needs separate outcomes `LAUNCHED`, `REMOTE_DISPLAY_DISALLOWED`, `BACKGROUND_START_DENIED`, `SESSION_LOST`. The real ActivityInfo and the framework refusal are checked, including transitions to internal Activities after Settings launches successfully. A forbidden window is not secretly opened on the phone and does not get a child outside VDM. The user is offered to open it on the phone with an explicit action, or to switch **the whole** session to the compatible LOCAL mode with a warning about losing independent locking. Modifying the Settings APK, the app flag or the system policy controller is not proposed.

## Host death and reconnection

A host death event immediately invalidates the family, input/IME registrations, child handles and the independent-lock capability. The old host's callback checks host instance + generation and does not affect the replacement. The producer and consumer get a correct shutdown through the native lifetime/ACK described above; then the existing connector recovery can create a new generation.

Recovery is possible only after obtaining a new legitimate host/factory capability. If a USB/adbd restart kills the only shell host and there is nothing left to start it without Wi-Fi, that is an **unresolved limitation** of the chosen placement. It must not be hidden by a regular fallback VD that keeps the "independent lock" label. Testing a real USB switch is mandatory, even if regular stop/start and an emulator `kill` pass.

Media, navigation and the component lifecycle also need re-checking: a VirtualDevice changes the device context, and audio/permission/IME/recents policies may differ from a regular VD. In the first port we do not create a VirtualAudioDevice and do not replace our registered playback mix. But keeping USB audio, media metadata, the navigator's location and app switching is proven by tests; a single picture on a locked phone does not prove it.

## Minimal change points: after the proof gate

| File/area | Planned change | Status |
|---|---|---|
| New OwnedDisplay / DisplayFamily | LOCAL wrapper, VDM proxy, backend identity and native lifetime | NOT IMPLEMENTED |
| DesktopRuntimeAccess | Return OwnedDisplay; the child factory receives the parent family | NOT IMPLEMENTED |
| DexUserService | Session/ChildSession types, family validation, native lifetime/ACK; input17 is kept | NOT IMPLEMENTED |
| DelegatedDesktopRuntime / RuntimeAccess | Parent backend choice; all children only from its family | NOT IMPLEMENTED |
| DelegatedInputGateway + private AIDL | A narrow family broker, token-bound registration and IME ownership | NOT IMPLEMENTED |
| Native host + authenticated handoff | Only a proven factory; native process/lifetime and fault handling | NOT IMPLEMENTED |
| DesktopDisplayIsolation / connector recovery | Real capability status; atomic retire/recreate of the family | NOT IMPLEMENTED |
| EmbeddedSessionRegistry | Keep the SDK/handles; native producer lifetime for the existing ACK contract | NOT IMPLEMENTED |
| UI/status/activation | Explicit VDM support/refusal and extra permissions only when proven necessary | NOT IMPLEMENTED |

There is no need to rewrite the CarLife video transport, the DriveDeck compositor, DPI management or semantic navigation. If runtime evidence calls for new audio/launch policies, they are set up separately, not quietly added to this port.

## Work order and acceptance criteria

1. **Factory proof:** a real allowed call on the target Android 17, without a fabricated association. Record the API signature, caller identity, permissions and policy; distinguish a public API from an allowed system API.
2. **Minimal family prototype:** parent + two children + fullscreen in one device/group; a real PIN keyguard with the internal panel OFF, all output displays ON with continuing frames. Repeat with a new child created after locking.
3. **OwnedDisplay LOCAL refactor:** equivalence with the existing 13–17 matrix before VDM is enabled. A separate commit/stage, so the type change is not mixed with the new system policy.
4. **VDM lease/ACK:** child resize/release, owner death, producer kill, host kill, a late create reply, timeout release, simultaneous USB detach/create, an old callback after a new generation. Not a single orphan VD/Surface or action on display 0.
5. **Functional profiles:** Android Desktop and DriveDeck, two tiles + fullscreen + Home, touches/IME/Back/rotary, the profile component Binder, DPI; a test of an allowed app and an opt-out fixture. Settings is checked as a specific Activity, including transitions into its sections.
6. **Media/recovery:** USB/TCP6, playback mix and A/V timestamps, music/pause/resume, HUD metadata, navigation/location, a real USB/adbd restart. A saved activation is not considered a saved VDM host without observation.
7. **Regression:** the finished input17 matrix stays the base; the new matrix records LOCAL/VDM separately and the native backend hash. Firmware without the capability gets a clear status, not a false independence PASS.

Until these gates are met, the code is not published as a finished solution for independent Android 17 locking. The NOT IMPLEMENTED rows above record the original plan; the current state of the port is listed below.

## Port status after the checkpoint

- `OwnedDesktopDisplay`, the LOCAL wrapper and `VdmDisplayFamily` are implemented: the choice is made once per parent, children use its family, group0/mixed backends are not allowed. Android 13–16 stay on LOCAL, API37+ Android Desktop/DriveDeck require VDM, and Samsung DeX keeps its separate backend.
- `DelegatedInputGateway.openVdmSession` opens the capability only to the current parent token before the screen is registered. Before the first Surface handoff, the connector receives an empty Binder of the real native host. Input/IME on UID2000 is allowed only for the exact authenticated session and its display membership; the real owner/group is checked. Stable IME names do not change.
- `DexUserService` keeps the existing Back/rotary/geometry/child limits and returns the native lifetime to child clients. Shizuku opens VDM inside its own shell process. The new private protocol18 protects the gateway ABI; the meaning of Back17 did not change.
- `EmbeddedSessionRegistry.close` no longer accepts the death of the intermediate service as permission to release the consumer. The connector receives native-host death independently of service death; `AaBridge` keeps holding the encoder until a real ACK. Unit scenarios were added for intermediate death and a regular release with a live reusable host.
- The host performs the native release before Surface disposal. An unknown create outcome or a failed native release leads to terminating the real host. Producer death starts a watchdog outside the native lock; so a hung Binder does not produce a false ACK. These fault paths need runtime checks.
- `VdmHostProvider` accepts the bootstrap only from Shell. The live activated main process issues a one-time nonce for 30 seconds; the handoff checks the nonce, the main PID, the host's real Binder PID, the build version and the protocol. A new host does not replace a live one. Ending activation or cancelling a specific request voids the challenge; the old death callback compares the owner's Binder and does not clear the next host.
- `IVdmDesktopHost` issues a separate `IVdmDesktopSession` to a single producer only. External components get an empty death-only Binder, not a callable session capability. UID and current-session checks are also done in the native host. For host/main/producer death and explicit shutdown, a bounded shutdown with an independent two-second watchdog is provided: a hung native close does not hold the owner forever.
- The CDM bootstrap uses its own MAC `02:48:53:44:45:53`, different from the original HeadSwap's, an exact Shell/profile/ID match and a process file lock. The command is chosen not by the help text or the unstable name of a generated aconfig class, but by a safe parser probe: both branches reject a deliberately invalid MAC before creating an association. A non-zero exit, the exact MacAddress exception and an unchanged fingerprint of the association list are required. Blindly alternating syntaxes, a synthetic backup, another app's role and TCP5555 are not used. Stable names of individual displays are kept for IME; the VirtualDevice is named `headswap-desk`.
- Recovery uses a cancellable Request before creating the parent and our own saved ADB pairing; TCP5555 is not enabled. The confirmed isolation history is kept separately from the resettable UI status and used when recovering under a real keyguard.

The production main40 check on API37 went through the real authenticated host/bootstrap and `DelegatedDesktopRuntime`: the parent and child have one non-zero group, the PIN/keyguard stays locked, the physical panel is OFF, the picture changes and touches are accepted; a second child was created already under PIN, and resize/release were confirmed with no leftover displays. The first main40 run was started without the `--no-hidden-api-checks` flag required for the activated process: the framework refused the DisplayInfo constructor, and the strict group check correctly stopped creation. The QA launch was fixed; production ManualAccessPolicy already passed the flag. The owner and group checks were not weakened. The evidence is in the workspace at `artifacts/runtime-qa/0.6.0-vdm`; the exact successful run is recorded in the main agent's shared report.

LOCAL after the refactor is checked separately on the pinned main38: API33–36 passed hardware input, the real Android Desktop and PIN isolation (phone OFF, projection ON, group1). Full-screen Settings in DriveDeck on API33–36 showed an empty frame during loading/transition; the failed results and images before teardown were saved, and the cause is being investigated separately. This is not declared passed and is not hidden behind a softer pixel assertion.

Not declared complete: all profiles with parent + two tiles under PIN lock, IME/Back after locking, producer/host crash with Surface ACK checks, real USB/adbd transitions and the full-screen profile in the LOCAL 13–16 regression. On main42, API37 passed RegisteredPlaybackMix from a separate test-UID app specifically on a VDM child: media/navigation/assistant gave a recognizable synthetic tone, and the alarm negative control gave zeros; the physical panel stayed OFF in all measurements (QA43). QA44 confirmed LOCAL IME via WM and Insets with the phone OFF, typing a letter and hiding with a single Back without closing the field. Before visual confirmation, a separate compositor-frame gate was added to the screenshot: an early capture after the Insets change could still contain a frame from before the keyboard animation. These scenarios do not confirm the behaviour of an arbitrary OEM keyboard or audibility on a real head unit. Unit mocks with an empty asBinder were replaced with honest live Binder fakes; the production non-null native-lifetime contract is kept.
