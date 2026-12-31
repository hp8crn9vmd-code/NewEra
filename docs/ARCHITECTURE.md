# How NewEra works

A map for whoever changes the code: where things are, how picture and sound travel, and what must stay true. Reasons for single decisions stand next to the code and in the documents linked here.

## Modules

| Module | What it is |
|---|---|
| `android/app` | The phone app: activation, the car's desktop, CarLife and CarLink |
| `android/launcher` | NewEra Launcher, the car screen with cards. Its own document: [NEWERA_LAUNCHER.md](NEWERA_LAUNCHER.md) |
| `sdk/desktop-panel-v1` | The interface for panels of other apps: [DESKTOP-COMPONENT-API.md](DESKTOP-COMPONENT-API.md) |
| `emulator` | A head unit on a computer, for work without a car |
| `tools/qa` | The checks that run on emulated phones |

The CarLife protocol itself (messages, frames, handshake) comes from the library `carlife-engine`.

## Packages of the app (`com.headswap.desk`)

| Package | Task |
|---|---|
| root | `BridgeService` owns a connection from start to end. `CarLifeSession` speaks CarLife with one head unit |
| `link` | Transports: USB (`StreamTransport`), Wi-Fi (`MultiSocketTransport`), finding the car (`link/car`), CarLink (`link/carlink`) |
| `aa` | `AaBridge` joins the desktop with the head unit: video, sound, touch, music data, and the peculiarities of head units. `AaTranscoder` encodes the picture. `BitratePolicy` fits it to the connection |
| `dex` | Activation, and the helper processes that own the car's display (`DexUserService`, `DelegatedDexConnector`, `ShizukuDexConnector`) |
| `desktop` | The Android Desktop screen in the car |
| `voice` | Voice search in the open app |
| `component`, `embed` | Panels of other apps inside the desktop |
| `notify`, `cluster` | Navigation hints, notifications, data for the instrument cluster |
| `diag` | How the last connections went, and what that says about a fault. No car, phone or person is in it |
| `reserve` | The Drive Reserve and the ads on the phone |
| `update` | Finding and installing a new version |

## The way of the picture and the sound

1. A helper process with shell rights creates a virtual display. The desktop and the apps draw on it.
2. The display draws into the input surface of one H.264 encoder. There is no second encoding.
3. `AaBridge` waits for a key frame, then hands frames to `CarLifeSession`, which refuses a frame that this head unit cannot take.
4. The transport writes it. The time of each write tells `BitratePolicy` how fast the head unit reads.
5. The sound of the apps is captured, brought to the rate of the head unit and sent with a time limit: sound that is too late is dropped, not played later. On the cable it goes before pictures that wait there.
6. `DesktopAvTimeline` sends the sound as late after its capture as the pictures were in the first second. A head unit that plays sound late needs the opposite: `VideoHold` keeps the pictures back while a video plays and nobody touches the screen.

## What must stay true

- The head unit never gets more than it reads. The bitrate follows the measured speed, frames above 600 KiB are never sent.
- After a frame that was not sent, the next one is a key frame. A dependent frame would show as grey blocks.
- A late input is lost; it never ends the desktop (`DesktopInputTurn`). A display service that has not moved for 20 s does end it.
- A desktop that cannot start is tried twice, not forever. One that worked for a minute has both attempts again (`DesktopRecoveryPolicy`).
- A write that hangs for 15 s ends the connection, and NewEra looks at the cable again (`StreamTransport.checkWriteStall`).
- Silence is not sent. The music channel of the head unit opens with the first sound (`DesktopSilenceGate`): some cars leave the radio for it.
- A still picture is repeated in one place, by `GlRelay`. The repeat of the encoder is only for the way without the relay's own source (`AaTranscoder.format`).
- The threads of the picture and the touch run with the rank of the screen (`rankLikeTheScreen`), sound above them, everything else below.
- The frame rate also follows the phone: an encoder that falls behind gets fewer pictures. A rate that was too much is tried again later and later (`DesktopFrameRatePolicy`).
- The Wi-Fi of the phone is kept awake only while a car is connected over it (`WifiAwake`).
- A timer runs only while it has work (`WhilePending`), and timers with the same period share one wake-up.
- A cause is named on the help page only when several connections show it (`ConnectionDiagnosis`). A single break says nothing.
- An activation says what it waits for, has an end for each wait, and its Cancel works until NewEra restarts for it (`PhonePairingService.cancellable`). Without Wi-Fi it says so at once: the switch of Wireless debugging may stay on without any.
- The car display always asks Android for a power group of its own and for never being locked (`DesktopModePolicy.isolationAttempts`). What Android says of it is not believed blindly: while the phone is locked, `PhoneSleepKeeper` looks at the picture that goes to the car (`CarPicture`, `GlRelay.look`).
- A dark picture alone wakes no phone for long: the cause is proven only when the picture comes back at once (`PictureTrial`). What was learned holds for one build of Android.
- A dimmed row says why (`AccessLockPolicy`). Waiting for a cable dims nothing.
- The shell reads and writes the files of an activation in its own process (`ShellFiles`). Android's `content` command is only the way out where that fails: it starts a runtime for every file.
- Android's own names of permissions and apps are in the language of the phone. The pages of NewEra are English, so they use `PermissionWords` and `EnglishLabels`.
- Codes of the ad service belong in the log, not on a page.
- Passwords, network names, keys and the list of apps never reach the log.
- The name of a car is only shown after the person chose it, and only with the head unit it was chosen for.
- The person's choice comes before the settings known for the head unit, and those before what the head unit asks for.
- Nothing about a head unit is guessed. A rule for one head unit needs a log of that head unit: [HEAD-UNITS.md](HEAD-UNITS.md).

## Where to look

| What a person sees | Where |
|---|---|
| Frozen picture, then a new connection | `the head unit stopped reading` in the log, `StreamTransport` |
| Touch answers late, or the picture jerks | `dynamic fps` in the log: `backlog` is the head unit, `encoder` the phone. `videoWaitMs` in `DESKTOP AV` |
| Wrong size of the picture in one car | The line `CAR:` in the log, `CarPreset`, `DesktopVideoSelection.resolve` |
| Blocks or a black screen on one car only | `HeadUnitVideoLimits`, the flags `hu…` in `AaBridge` |
| The car goes dark when the phone is locked | `PhoneSleepKeeper`, the lines `DESKTOP LOCK` and `PHONE SLEEP` in the log. `device_check.py probes --probe car-lock-facts` shows what each version of Android does. On Android 15 a car display that shares the group of the phone also gets the lock screen over the page of NewEra when the phone is locked with a PIN; nothing but unlocking helps there (`phone-sleep`, result `pin`) |
| No sound after a call or the radio | `huPausedAa` and `onCarlifeMusicControl` in `AaBridge` |
| Sound before or after the picture | `ReceiverAudioCalibration`, `VideoHold`, the lines `DESKTOP AV` and `the pictures wait` in the log |
| "The display service stopped" | `DexUserService`, `DesktopRecoveryPolicy` |
| Wi-Fi: the phone does not join the car | `CarNetwork`, `CarNetPolicy`, lines `net/car-…` in the log |
| NewEra does not get to the pairing code by itself | The lines `PHONE pairing reader` in the log, `PairingPage` (what it recognises), `PairingPace` (when it gives up) |
| The activation waits, or takes long | The lines `PHONE activation` and `PHONE loopback` in the log, `PhonePairingService`, `ManualAccessLauncher` |
| A cause on the help page | `ConnectionDiagnosis`; the records are in the preferences `connection_log` |
| The car stays on the radio, or leaves it | `DesktopSilenceGate`, the lines `MEDIA INIT` and `MEDIA PAUSE` in the log |
| Which settings the person had | the line `SETTINGS changed` at the start of the connection |
