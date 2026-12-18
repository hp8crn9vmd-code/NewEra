# Independent re-audit of 0.6.0 transport and media

Requirements 2 (wireless CarLife), 8 (dynamic FPS / Mbit/s) and 13 (audio and picture) were reviewed. The audit was based on the sources, failure scenarios and existing tests, not only on the implementation reports. Changes after defects were found were agreed with the owners of each area. Nothing was published.

Comparison base: the original HeadSwap `8ab72c8846e7777ac355ae6260ab1ce78cba0af4`. `CarNetwork`, `P2pJoin`, `CarlifeBtProbe` and `HotspotBeacon` match it after the namespace change. This confirms where the implementation came from, but not that the radio channel works with a specific head unit.

## Defects found

| Requirement | Location before the fix | Reproducible scenario | Audit result |
|---|---|---|---|
| 13 | `aa/GlRelay.kt`, `onFrame()` and `draw()`; previously line 322 | A new virtual screen buffer is held in GL for 200 ms. PCM keeps its capture time, while video gets the time it was sent to the encoder. | Confirmed by reading the code. The fix preserves the source PTS for the native Surface. AA with its own media timeline is unchanged. |
| 8 | `CarLifeSession.kt`, `onFrameRateChange()`, previously line 669 | INIT 30 FPS, then a head unit request for 3/5/9 FPS. DONE acknowledges the request, but the target rate is forced up to 10. | Confirmed. The native path respects the lower request; the old AA minimum is kept. |
| 8 | `CarLifeSession.kt`, early Mobis return and `onVideoInit()` | Native Mobis asks for a rate below 20. The compatibility maximum acted as a forced 20 FPS. | Confirmed. The native maximum of 20 is kept, and a lower request is applied; legacy AA keeps its old special branch. |
| 2 | `link/car/WirelessSetupActivity.kt:43`, `WirelessPrefs.enabled`, `BridgeService.onSessionClosed()` | Start waiting directly on the Wi-Fi page, then turn its toggle off. The prefs change, but the current listener / BT / P2P and the repeated wait keep running. | Centralized cancellation of only the wireless transport was added; a separate runtime regression checks turning it off while waiting. |
| 2 | `dex/DexSetupActivity.kt`, early wireless branch of `beginConnect()` | Choose Wi-Fi and Shizuku, start Shizuku without HeadSwap permission, tap "Connect". The branch never reaches `beginShizuku()` and the permission request. | Fixed by the activation owner: a shared backend flow before choosing the transport, process-local readiness of the exact verified LEGACY_ADB endpoint. The separate page uses the same check. |

Also found:

- `Tcp6Listener.await/onAccept`: a partial set of channels, including a single DATA, held the `peer` until the overall ten-minute timeout. When the head unit address changed, a new attempt was rejected. Fixed: 15 seconds to assemble after the first channel, atomic closing of the whole unfinished epoch, and waiting again. A ready transport and the overall discovery timeout are unaffected. Three real socket regressions check a repeated full assembly, DATA-only/cancellation, and preservation of a handed-off transport.
- `BridgeService.kt` creation of `desktopVideo` and the `DexConnector.kt` scrcpy command: the LEGACY_ADB Samsung DeX backend still uses a fixed source max_fps=30 and the old AA quality policy. The new native Mbps / dynamic FPS cannot be declared effective in all backends. In the fallback ADB backend UI the setting is unavailable and the limitation is stated plainly; Shizuku is suggested for native DeX. The legacy pipeline itself is not renamed to native.

The main agent also found that desktop recovery was limited to USB only; the input agent found USB-only guards for component launch and panel control. These fixes are checked separately by their owners.

## The native Surface time model

`SurfaceFrameClock` keeps the timestamp of the latest new buffer through the FPS gate. A static repeat gets the current monotonic time. If a new frame arrives later than a synthetic repeat, only its PTS is clamped from below to the previous PTS + 1 µs; no constant offset accumulates. Coalesced callbacks for one buffer keep the pending PTS and the ability to repeat. A buffer with a time going backwards is not re-emitted through an idle tick. A zero or clearly foreign timeline has an explicit arrival-time fallback and a diagnostic counter.

The policy is enabled only for the direct virtual display. The [SurfaceTexture documentation](https://developer.android.com/reference/android/graphics/SurfaceTexture#getTimestamp()) warns that the timeline is vendor-dependent. [AOSP VirtualDisplaySurface](https://android.googlesource.com/platform/frameworks/native/+/refs/heads/main/services/surfaceflinger/DisplayHardware/VirtualDisplaySurface.cpp) uses monotonic time for the virtual display queue. The actual behaviour on each test version is also measured by a runtime probe.

Boundary unit scenarios and `probe=surface-timing` were added: real EGL → production GlRelay → MediaCodec with a source PTS 200 ms earlier than submission; a fresh frame held by the FPS gate; a monotonic idle repeat. A separate private virtual screen checks the producer timestamp timeline through ImageReader. This check does not capture user windows, needs no activation and does not replace a physical check of speaker/screen sync on the head unit.

## Requirement completeness

| Item | Implemented | Confirmed | What remains partial |
|---|---|---|---|
| 2 | UDP discovery, RFCOMM / Wi-Fi Direct, head unit network, TCP6, chosen car, transport recovery | Protocol/queues, resetting an incomplete TCP6, opt-out and separate integration scenarios after the fixes; see the shared matrix | Bluetooth/P2P and automatic connection to a real head unit need physical testing. |
| 8 | Native backends: maximum bitrate choice of 1–20 Mbit/s; input rate control; transport pressure, HU and thermal caps | Unit policies and existing encoder checks; lower requests added to regression | Legacy ADB DeX still uses the old AA quality policy. The resulting FPS on each head unit needs hardware measurements. The declared MediaCodec bitrate is a target, not an absolute size for each frame. |
| 13 | A single internal PCM/video timeline, separate CarLife wire units, PCM capture timestamp, bounded PCM queue, deadline, queue/unfinished video write, session generation | Category capture and the queue; source PTS preserved through real EGL/MediaCodec on API 33–37 | Perfect sync on physical head units is not proven. The receiver may ignore PTS; its decoder and audio buffer, Bluetooth and the internal player are not controlled by HeadSwap. |

## CarLife time unit: checking the primary Baidu APK

Changing native VIDEO to milliseconds turned out to be unfounded. Besides comparing with the original HeadSwap, the mobile `com.baidu.carlife` version 8.8.2 / code 271 from a local APK was checked. APK SHA256: `04d5089ce4954aa6cd1d4cf6c67052ce1ce8c63c5bccd5bf40e16da4c37a8454`. Signature verification passed; certificate CN=Baidu Carlife, SHA256 `509e03e376b676b25adc41c3dbda6dfa5d0ff12dba1c8c0ca32ad110eea78667`.

- `Recorder.sendVideoData` takes wall-clock milliseconds, divides by 1000 and writes the low 32 bits into VIDEO header bytes 4–7. The heartbeat uses the same unit.
- `MusicAudioHelper.sendMusicPCMData` sets type 0x30006, calls `PCMPackageHead.setPCMPackageHeadTimeStamp()` and sends the built packet through `MediaChannelSend.writeAudioData`. The timestamp method writes milliseconds without dividing into bytes 4–7.
- So `DesktopMediaClock` now has separate `wireVideoSeconds` and `wireAudioMillis`. The exact source PTS is kept internally; serialization follows Baidu's observed behaviour. The units in the 12-byte header, capture delay, u32 wrap and the real `CarLifeSession.sendVideoAt/sendAudioAt` calls are tested.

The primary local evidence is kept outside Git in `../artifacts/0.6.0-local/re-audit/carlife882-timing-evidence.json` together with decompilation of the three named classes. The APK itself is not distributed. The signature and content confirm the implementation of a specific Baidu release; this is not replaced by a claim about a public normative specification for all CarLife generations.

The third-party [CarProjection, Utils.exportVideoMsg](https://github.com/aa112901/CarProjection/blob/master/app/src/main/java/com/projection/car/Utils.java#L134-L154) does write VIDEO milliseconds, but that is not normative evidence of Baidu's behaviour. In the Baidu-authored 2018 SDK, [CTranRecvPackageProcess](https://github.com/milesking/apollo-DuerOS/blob/master/CarLife-Vehicle-Lib/LibSource/core/CTranRecvPackageProcess.cpp#L1465-L1498) reads the timestamp, but the video and PCM callbacks receive only data and len. The SDK 2.2.x archive [FrameDecoder](https://github.com/fgrcwp/apollo-DuerOS/blob/fddb0be12a24b501bee435a56be3f564a158fd39/CarLife-Android-Vehicle-V2.0/carlife-sdk/src/main/java/com/baidu/carlife/sdk/receiver/display/FrameDecoder.kt) also does not use the sender's timestamp when feeding the decoder. The V2 archive is kept by a third-party mirror; it is the implementation of that release, not the current normative CarLife+ specification.

This means that a shared internal timeline does not make both wire units milliseconds and does not by itself guarantee sync between the physical speakers and screen. On the sender side, the loss of capture PTS, the invisible backlog and unbounded queues were fixed. If the receiver ignores the timestamps, its own delays need separate measurement; no arbitrary constant audio delay is introduced.

## Remaining limits not hidden by tests

- TCP6 keeps the "first socket wins" policy within a single 15-second assembly attempt. The protocol has no epoch identifier: after all old sockets are closed, a new attempt is identified by a new set of TCP connections and a repeated address check. A real head unit radio channel was not tested separately.
- The 150 ms deadline applies to PCM before the write and to the app queue. It does not cancel a partially written packet and does not remove bytes from the kernel or head unit buffer. A small `SO_SNDBUF` is set for VIDEO; no separate kernel budget is claimed for MEDIA/TTS.
- Dropping expired PCM prevents a multi-second tail from playing out of the app queue, but it is not an automatic calibration of end-to-end A/V delay.

## Checks after the audit

Shared build 26: both APKs, 1217 unit tests (27 skipped, 0 failures/errors), lint 0 errors. Including `SurfaceFrameClockTest` 7/7, `DesktopFrameBudgetTest` 5/5, `TransportTest` 31/31 with real socket connections and actually serialized CarLife packets. After fixing only a TTS literal in the test, `DesktopFrameBudgetTest` was re-run separately: 5/5 PASS.

Build 26 main APK for these transport/media checks: SHA256 `011d4f4782b98e4f214b341653d75f1398f4d7155e4abbcbbdfcc281f9e4b4be`. The later QA 27/28 changed only test fixtures.

| Android / API | Real EGL→GlRelay→MediaCodec | Private VD clock |
|---|---|---|
| 13 / 33 | PASS: capture delay 200 ms, pending FPS gate, monotonic repeat | MONOTONIC, age 2 ms |
| 14 / 34 | PASS | MONOTONIC, age 17 ms |
| 15 / 35 | PASS | MONOTONIC, age 1 ms |
| 16 / 36 | PASS | MONOTONIC, age 18 ms |
| 17 / 37 | PASS | MONOTONIC, age 1 ms |

On API 35 all seven targeted scenarios passed: source timing, MediaSession→JPEG→USB/TCP6 MEDIA_INFO with cover removal, real cancellation of the TCP6 listener/accepted socket without restarting, hardware key routing between two child screens, the semantic knob and selection pixels, RemoteInput/nonce/notification-channel gates, and a real external dashboard provider/Binder. The last scenario used test APK 28; main stayed the same. API 37 input/provider/pairing were re-confirmed by the owner of those checks after fixing the test window readiness.

Unsuccessful initial runs are kept, not overwritten: build 24 wrongly set the test encoder to 320×192; in build 26 the input fixture tapped before the input window appeared, and the image callback raced with ImageReader closing; the channel test reflected the old API 37 signature; in build 27 the provider fixture used `Files.writeString`, which is unavailable on API 35. The corresponding fixtures were fixed, and production guards were not weakened for the sake of the test.

The final read-only re-review covered `BridgeService.cancelWirelessWaiting/onWirelessDisabled/canRecoverDesktop`, the late TCP6 hand-off and the hardware input lifetime. No new blockers were found: cancellation first clears the mode/rearm flags, then closes startup resources and invalidates `linkEpoch`; a late listener result is closed. Turning Wi-Fi off ends an active TCP6 through the shared Stop and does not stop an active USB. Recovery checks the exact session instance and output state, and re-checks the conditions after a delay. Hardware DOWN remembers the Binder lease, and UP is not redirected to the window that replaced it; Home, closing a child and replacing the session reset the target. This is a code review and saved regressions, not a new physical head unit check.

Runtime evidence lives outside Git: `../artifacts/runtime-qa/0.6.0-audit/`. `surface-timing` proves the sender's timestamp chain but does not measure physical sync of the head unit's unknown decoder and speakers. A radio connection to a real head unit and a hardware flash/beep remain a separate manual check.

## Additional acceptance of hardware Back and dialogs

After the input fixes, the final main 33 with SHA256 `e6e5b32dff72354005486f74e995a472502c4d559e14da44e6a627fdb704e021` was checked separately. On API35 and API37 the three affected scenarios passed: `desktop-knob`, `wireless-dashboard`, `hardware-input`. Checked: a single Back in a visible child app without IME, rejection of a stale callback after Home, closing our own dialog, knob/DPAD/OK inside it, rejection of a stale modal callback, and the shared double-Back sequence. The other transport scenarios, whose code did not change, were not re-run just for the new build number.

For API37, provider/hardware used QA33 and `desktop-knob` used QA34; for API35 all three used QA34. QA34 SHA256: `1277e22c45664a42058d33466c8e85915f7cf8362971bf4230fe5467d8cc939f`. Latest result files: `api37-{wireless-dashboard,hardware-input}-build33.txt`, `api37-desktop-knob-build34.txt`, `api35-{desktop-knob,wireless-dashboard,hardware-input}-build34.txt`.

Two additionally diagnosed test errors are kept: API37 QA30 expected a new InputDispatcher name after `setTitle` on an already shown window, although the channel kept its original name; in QA33 the Back marker was written only from `onKeyUp`, while Android 17 actually closed the target task through predictive Back. Live dumpsys/logcat confirmed both causes. QA34 registers the published `OnBackInvokedCallback`; production behaviour was not changed for the marker. These conclusions apply specifically to the API37 observations and do not carry over automatically to other versions.
