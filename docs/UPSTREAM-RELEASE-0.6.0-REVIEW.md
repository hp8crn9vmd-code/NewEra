# Review of the new original HeadSwap 4.1.1

Checked on 9 November 2026 via the GitHub API. This is a read-only audit: no merge, HeadSwap Desktop version change or publication was done.

**HeadSwap Desktop activation from the phone over Wi-Fi and entering the six digits through a notification are implemented in 0.6.0.** The absence below of certain internal mechanisms of the original does not mean this feature is missing. We have our own `PhonePairingService`, RemoteInput, port discovery, pairing and activated-access launch; fixes in the original are checked for applicability to this path.

## Exact release contents

- Latest release: [HeadSwap 4.1.1](https://github.com/YegorkaPomidorka/headswap/releases/tag/v4.1.1), published `2026-11-09T09:53:49Z`.
- Tag `v4.1.1` and the checked `main` point to commit [`43c32c6a00f7bbfe99f5db12a60abbd40484a26b`](https://github.com/YegorkaPomidorka/headswap/commit/43c32c6a00f7bbfe99f5db12a60abbd40484a26b), versionCode 73.
- Since the previous check at `5c2b66778a650f1b612846e91f98b31aceb7bd06`, **only `android/app/build.gradle.kts`** changed: version 4.1.0/code72 → 4.1.1/code73. [Comparison](https://github.com/YegorkaPomidorka/headswap/compare/5c2b66778a650f1b612846e91f98b31aceb7bd06...43c32c6a00f7bbfe99f5db12a60abbd40484a26b).
- Relative to the saved researched base `8ab72c8846e7777ac355ae6260ab1ce78cba0af4`, a change to five files of the original's own launcher and a test was added: choosing any player in both slots. Beyond that, only the version number. [Full comparison with our researched base](https://github.com/YegorkaPomidorka/headswap/compare/8ab72c8846e7777ac355ae6260ab1ce78cba0af4...43c32c6a00f7bbfe99f5db12a60abbd40484a26b).

The release notes describe the whole transition **from tag 4.1.0**, not only the latest commits after our snapshot. So the Pixel/Samsung and notification shade fixes mentioned there are not missed new changes: they were already present in `8ab72c8`. This was verified with a separate [comparison of tags 4.1.0 → 4.1.1](https://github.com/YegorkaPomidorka/headswap/compare/v4.1.0...v4.1.1).

## Applicability to HeadSwap Desktop

| Change in the original | Source and behaviour | Decision for our 0.6.0 |
|---|---|---|
| Android 17 Pixel: do not block activation because USB debugging reads as off | [`38f3597`](https://github.com/YegorkaPomidorka/headswap/commit/38f35973e527a05a559502838e2feae7914f6202), `VdmDesktop.usbDebugMissing`: the `Settings.Global.ADB_ENABLED` check is limited to Samsung. `PhoneActivationBlock` adds diagnostic fields. | Our `PhonePairingService` and `DexSetupActivity` path has no such USB-debug gate and no dependency on `ADB_ENABLED`. The pairing notification checks its own permissions/channel. The logic itself does not reproduce the bug; full self-pairing was confirmed on API37. No new fix is needed. |
| Samsung: restore the external shell VDM host without Wi-Fi after an adbd restart | [`1b25f0d`](https://github.com/YegorkaPomidorka/headswap/commit/1b25f0d15483d07a62ead7ad9d08d236ebe7ceb3), [`3a851b3`](https://github.com/YegorkaPomidorka/headswap/commit/3a851b3662ba2ad0a871f4ae87e47ab8432d4c2f). After a successful Wi-Fi restart, `VdmHostRestart` asks adbd for `tcpip:5555`, then uses that port on loopback. [`ADR 0033`](https://github.com/YegorkaPomidorka/headswap/blob/43c32c6a00f7bbfe99f5db12a60abbd40484a26b/docs/adr/0033-android17-vdm-shell-host.md) describes the lifetime and limitations. | We have no `VdmHostMain/VdmHostRestart`: the main producer is the app's non-exported `:delegated` service, with a separate Shizuku backend. Our helper recovery is implemented in `BridgeService` and checks the current live USB/TCP6 output. This restart makes sense together with the VDM backend; copying `tcpip:5555` on its own would change the phone's debugging mode without providing isolation. Per the user's clarification, VDM must now be adapted, and launch/recovery methods are checked together with it. Until that work is done, the physical Android 17 lock in our APK remains an open requirement. |
| Notification shade handle position, avoiding status bar text, width on wide screens and compactness at 1280×480 | [`7115082`](https://github.com/YegorkaPomidorka/headswap/commit/7115082bd02afdce8053efead7bc3dce4441d9cf), [`d419892`](https://github.com/YegorkaPomidorka/headswap/commit/d419892fe3f5024a874d29a1d10fb4ce801b5f45), [`2ea60f9`](https://github.com/YegorkaPomidorka/headswap/commit/2ea60f96e2c27cca8644821edbbb8e3c5769c56b). The Compose layout and tile coordinates of the original's own launcher were changed. | Our `HuNotificationShade` is a separate window on a display we own, also used for DriveDeck/external components, without that tile grid. The expanded width is already bounded by the screen at 60%; the original `LauncherRoot/LauncherSpec` do not exist here. A direct patch does not apply. Matching UX on every external launcher and at 1280×480 is not claimed. |
| Any player in each of the two music slots | [`f74ebea`](https://github.com/YegorkaPomidorka/headswap/commit/f74ebea82fe957d4e5cea27219f19d550d22f060): `PlayerChip.Kind.APP`, lists of all players, removing slot duplication, updating the selection and icon. | Our architecture has no `PlayerChip` and no two slots of the original Compose launcher. Our own catalog allows any published apps; `DesktopMusicPlayback` uses the local MediaSession selected by Android without an allow-list of music packages. DriveDeck owns its own music card. The change is not ported as a transport or autoplay fix. |

## Transport, media, input and lock review

The **8ab72c8 → 4.1.1** diff has no changes to `CarLifeSession`, the TCP/USB transport, the encoder/GL, audio capture, timestamps, hardware input or display independence policies. No new upstream fix to these mechanisms after the researched base was found.

In the **4.1.0 → 4.1.1** diff, the desktop changes concern the activation check and the shell VDM host restart described above. This release adds no new universal API for Alice, A/V sync or independent locking on all Android versions. It also does not remove the legacy ADB DeX limitation in our own architecture.

Delta review result: the new version of the original was taken into account; there are no additional transport/media/input fixes after the researched base. This does not mean all user requirements are complete: the VDM mechanism already exists in the original but has not yet been ported to HeadSwap Desktop. Per the user's repeated clarification, adapting it and verifying a real Android 17 lock are mandatory before 0.6.0 is ready; see the continuation of the main plan. Our own input and lifecycle defects are checked independently.

The GitHub API responses (`tag.json`, `delta.json`, `full.json`, `release-delta.json`) are saved outside Git in `../artifacts/upstream-review-4.1.1/`. This allows the release contents check to be repeated without relying only on its description.

## Component re-check

At `2026-11-09T10:24:42Z` the release metadata was read again; no APKs were downloaded. Versions, sizes and GitHub SHA-256 match the previously checked sources:

| Component | Checked release | APK / size / SHA-256 |
|---|---|---|
| DriveDeck | [stable-code331](https://github.com/RotkivKiv/DriveDeck-Updates/releases/tag/stable-code331), 0.6.9, published 7 November 2026 | `DriveDeck-0.6.9-code331.apk`, 838817 bytes, `e32ac90ed66d7d325653ed475cd3623d41d7737aeb321813991aedab7b06a003` |
| CarBridge | [v0.52-headswap.2](https://github.com/kukulkanod-source/CarBridge-0.52-HeadSwap-profile/releases/tag/v0.52-headswap.2), published 4 November 2026, prerelease | `CarBridge-0.52-HeadSwap-profile-v2-debug.apk`, 4345554 bytes, `a7a0181fe236a6507ca060cf11cf7fc276c74bbe5ebc5223e47be0715df2e54b` |

For CarBridge the full list of published releases was checked: GitHub `/releases/latest` excludes prereleases and returns 404, so it alone is not suitable for this check. There is no newer release in the list. The full HeadSwap commit, check time and assets of all three projects are recorded in `../artifacts/upstream-review-4.1.1/sources.json`.
