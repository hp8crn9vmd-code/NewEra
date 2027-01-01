# Android 17: VirtualDeviceManager and independent head unit locking

Source review and a separate runtime prototype: 9 November 2026. This is research into the limits of a new backend, not a claim that integration is ready. Checks were run on a disposable AVD; the user's phone was not modified.

## Conclusion

On Android 17, creating a regular `VirtualDisplay` and creating a `VirtualDeviceManager` device display are different paths. The second has its own display group and the `LOCK_STATE_ALWAYS_UNLOCKED` policy. This is a suitable mechanism for keeping the head unit desktop alive while the phone is locked; it has to be verified together with child windows, input, the keyboard and the USB lifecycle.

Delegating `CREATE_VIRTUAL_DEVICE` to the app is not enough. VDM requires a Companion association with an allowed profile, belonging to the same package and user. All four suitable profiles in Android 17 correspond to system roles. So a regular HeadSwap APK cannot obtain such an association through a user dialog, even with a temporary right to create a VDM.

The working direction is a dedicated shell host, as in the original, but with the regular CDM command to create the association, a check of the actual display group and an explicit lifecycle. Restoring a synthetic backup is not a required AOSP step: the standard `associate` command goes through the same processor and role grant. The command syntax changed in Android 17; the original's old positional call does not match the new `cmdOptions`.

## Primary sources

Snapshots of the `android17-release` branch:

- frameworks/base: `94b4c163b7dfe5ce3607f7bb8456f9573f7de57d`.
- packages/modules/Permission: `1093eca7407576c72e51b1a88550ee0667a6e5dc`.
- Local sources and SHA-256: `../artifacts/0.6.0-local/android17-vdm-research/sources.json` relative to the repository root. This folder lives in the workspace outside Git.
- The original HeadSwap: ADR 0033 and `VdmHostMain.kt` from the examined `8ab72c8` snapshot; the corresponding code did not change in release 4.1.1 (`43c32c6a00f7bbfe99f5db12a60abbd40484a26b`).

Main references:

- [VirtualDeviceManager](https://android.googlesource.com/platform/frameworks/base/+/94b4c163b7dfe5ce3607f7bb8456f9573f7de57d/core/java/android/companion/virtual/VirtualDeviceManager.java): `createVirtualDevice(int, VirtualDeviceParams)`, lines 225–250.
- [VirtualDeviceManagerService](https://android.googlesource.com/platform/frameworks/base/+/94b4c163b7dfe5ce3607f7bb8456f9573f7de57d/services/companion/java/com/android/server/companion/virtual/VirtualDeviceManagerService.java): profiles 127–132, Binder method 609–636, owner attribution 652–670, association lookup 891–909.
- [roles.xml](https://android.googlesource.com/platform/packages/modules/Permission/+/1093eca7407576c72e51b1a88550ee0667a6e5dc/PermissionController/res/xml/roles.xml): SYSTEM_SHELL 663–700, APP_STREAMING 1286–1293, NEARBY_DEVICE_STREAMING 1378–1385, VIRTUAL_DEVICE 2083–2100.
- [Role.java](https://android.googlesource.com/platform/packages/modules/Permission/+/1093eca7407576c72e51b1a88550ee0667a6e5dc/PermissionController/role-controller/java/com/android/role/controller/model/Role.java): `FLAG_SYSTEM` check 901–910.
- [CompanionDeviceShellCommand](https://android.googlesource.com/platform/frameworks/base/+/94b4c163b7dfe5ce3607f7bb8456f9573f7de57d/services/companion/java/com/android/server/companion/CompanionDeviceShellCommand.java): both forms of `associate`, 107–179.

## Platform checks

| Path | Required checks | Conclusion |
| --- | --- | --- |
| `VDM.createVirtualDevice(associationId, params)` | `CREATE_VIRTUAL_DEVICE`; an association of the same package/user; one of 4 profiles; attribution UID and package | Temporary permission delegation passes only the first check. |
| `VDM.createVirtualDevice(params)` without association | No such Binder/public SystemApi overload exists in Android 17; also confirmed by an inventory of framework.jar API 37 | A backend cannot be built on a method that does not exist. |
| Internal `createLocalVirtualDevice` | A private method inside system_server, used by a separate computer-control mechanism | Not an API for HeadSwap. |
| Association with profile `null`, WATCH, COMPUTER, etc. | The profile is not in the VDM list | A regular user CDM pairing is not enough. |
| APP_STREAMING / NEARBY_DEVICE_STREAMING / VIRTUAL_DEVICE / AUTOMOTIVE for the HeadSwap APK | A system role; `Role.isPackageMinimallyQualifiedAsUser` checks `ApplicationInfo.FLAG_SYSTEM` | A consent dialog does not override the system check. |
| APP_STREAMING for `com.android.shell` | Shell is a system package; the SYSTEM_SHELL role already grants CREATE_VIRTUAL_DEVICE | A workable direction. |
| Public `CDM.associate()` from Shell | Requires `<uses-feature companion_device_setup>`; Shell does not declare it; the only exception is UID 1000 | Even a self-managed request with user consent hits the manifest requirement. |
| `AssociationRequest.setSkipRoleGrant(true)` | TestApi, `ASSOCIATE_COMPANION_DEVICES` and no secure keyguard | Not suitable for a phone with a PIN; do not use as a fix. |
| `cmd companiondevice associate` from Shell | The standard CDM service path; processor and real role grant; correct syntax for the version | Preferred bootstrap, checked on an AVD with a PIN. |

`CREATE_VIRTUAL_DEVICE` is not necessarily visible in the Shell manifest: it is granted by the `SYSTEM_SHELL` role. The same role carries `ADD_ALWAYS_UNLOCKED_DISPLAY`, and since API 36 `ASSOCIATE_COMPANION_DEVICES`. You need to check the actual grants and roles, not just the uses-permission list.

`AssociationRequest.setExtraPermissions()` in API 37 offers no alternative: the public list of extra groups contains only nearby-devices. CREATE_VIRTUAL_DEVICE cannot be requested through it.

## CDM: why the original uses restore, and what can be improved

The original first calls `apply-restored-payload`, creating an APP_STREAMING record for `com.android.shell` with a pre-chosen MAC. It then tries the old form `associate USER PACKAGE MAC PROFILE`.

In the Android 17 sources, with `cmdOptions` enabled, the named syntax is required:

```text
cmd companiondevice associate USER com.android.shell --mac-address MAC --profile android.app.role.COMPANION_DEVICE_APP_STREAMING --self-managed false
```

On the AVD 37 under test, the help text shows this new form, but the actual parser rejected `--mac-address` as a MAC, meaning it uses the old positional branch. So the help text alone is not enough: the form has to be chosen by the result, and the created association verified. This does not prove that the original's old call is broken on every Android 17 firmware.

The command also accepts a self-managed association without a MAC. This is potentially a more accurate model of USB/Wi-Fi projection than a made-up Bluetooth address. It needs separate runtime confirmation; a successful probe with a MAC does not prove this variant.

Both `associate` and restoring an installed package call `maybeGrantRoleAndStoreAssociation`. This means restore does not replace the role grant and does not remove the fundamental system-package check. The main difference here is the bootstrap interface and the syntax version.

A production implementation must own only its own record: record the created ID, validate package/profile/user, not reuse a stray association of the original HeadSwap, and not delete other records. If the creation result is ambiguous, it is safer to report an error than to pick the first Shell record.

## Minimal backend design

1. On explicit activation on API 37, check VDM availability, Shell grants and the supported form of `cmd companiondevice associate`.
2. Create or verify our own CDM association; pick the real user ID rather than always `0`.
3. In the shell host, create a `VirtualDevice` with `LOCK_STATE_ALWAYS_UNLOCKED`. Do not change the phone's lock, PIN or system timers.
4. Create **the parent and built-in child displays** through this device. Use TRUSTED/OWN_CONTENT_ONLY and DEVICE_DISPLAY_GROUP; do not fall back to a regular display in the phone's group on error.
5. Check the actual `displayGroupId > 0`, ownership by the device, and the state under a real PIN lock. A single successful API call or granted right does not count as confirmation.
6. Give the app a limited Binder interface for its own displays: create, resize/surface, release. Check the client UID, the activation nonce and the session generation. Do not expose arbitrary shell execution.
7. When the client stops or dies, close the child displays, the parent display and the VirtualDevice. When the host dies, stop or recover this backend with an explicit status; do not carry on with a silently locked screen.

VDM strictly checks the owner UID in `VirtualDeviceImpl.createVirtualDisplay` (1582) and `checkCallerIsDeviceOwner` (1780). Handing the app a raw Shell-owned `IVirtualDevice` does not give it the right to create further child displays. So the host lifetime covers the whole desktop, not only the initial parent display.

## What still has to be proven

- Working with a PIN **in the integration**: the main display is really locked, while our own parent/child displays keep drawing and accepting input.
- Home, Back, the keyboard, launching regular apps and remote-display manifest restrictions. Do not widen access against `canDisplayOnRemoteDevices=false`.
- USB reconnect on a real Samsung. A shell host from `app_process` may die together with the adbd group, while our current app-UID activation survives. Success on an AVD does not prove independence from Samsung's USB lifecycle.
- Clean shutdown and re-activation without accumulating associations, devices, displays or roles.

The original's automatic `tcpip:5555` is a separate ADB lifecycle change, not a prerequisite of VDM itself. It is not included in this research. Instrumenting `com.android.shell` with our APK is not a substitute either: ActivityManagerService 15357–15379 requires matching signatures on production Android.

## Confirmed API 37 runtime prototype

A separate probe created a Shell association with the regular positional `associate` command. `apply-restored-payload` was not used. Through it, one VDM display was created and one QA Activity launched.

With a test PIN set, `secure=true`, `locked=true`, `phoneState=OFF`, `displayState=ON`, `groupId=1` were recorded at the same time. The number of received frames, their timestamps and CRCs kept changing after locking. A touch on this display recorded the marker `touches=1` while the phone was still locked. This is positive proof of the VDM mechanism, but not proof of HeadSwap parent/child windows or of resilience during Samsung USB switching.

Materials outside Git: `../artifacts/runtime-qa/0.6.0-vdm/`:

- `api37-gates.txt`: CREATE/ADD_ALWAYS before and after temporary delegation; the single overload; a missing association rejected.
- `api37-cmd-associate-positional.txt`, `api37-after-associate.json`: standard creation of the Shell record.
- `api37-pin-lock-positive.json`, `api37-frames.csv`: simultaneous lock/power/display/frame/touch readings.
- `api37-before-pin.png`, `api37-locked-after-touch.png`, `HeadSwapVdmProbe.java`: images and the source of the isolated probe.

An association must be removed by its own ID. `DisassociationProcessor.disassociate` checks other records of the same profile before revoking the role; if Shell is currently in the foreground, removal may be deferred through the `revoked` state. After the host closes, a reconciliation against the original list is required, not an unconditional removal of all Shell associations.
