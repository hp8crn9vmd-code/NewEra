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
| `link` | `LivePicture` hands a new size or quality to the running connection. Transports: USB (`StreamTransport`), Wi-Fi (`MultiSocketTransport`), finding the car (`link/car`), CarLink (`link/carlink`) |
| `aa` | `AaBridge` joins the desktop with the head unit: video, sound, touch, music data, and the peculiarities of head units. `AaTranscoder` encodes the picture. `BitratePolicy` fits it to the connection |
| `dex` | Activation, and the helper processes that own the car's display (`DexUserService`, `DelegatedDexConnector`, `ShizukuDexConnector`) |
| `desktop` | The Android Desktop screen in the car. It is also the page under NewEra Launcher. `FullscreenRoom` decides when the bar makes room, `ScreenSheet` changes the sizes from the car |
| `voice` | Voice search in the open app |
| `phone` | NewEra Phone on the car screen: `CarPhone` puts the pages above the map, `PhonePage` holds the five pages, `CallViews` what is seen of a call, `PhoneData` reads contacts and recent calls, `CallDesk` and `CarCallService` follow and steer the calls |
| `component`, `embed` | Panels of other apps inside the desktop |
| `notify`, `cluster` | Navigation hints, notifications, data for the instrument cluster |
| `diag` | How the last connections went, and what that says about a fault. No car, phone or person is in it |
| `reserve` | The Drive Reserve and the ads on the phone. `WebBanner` shows a page of an ad network and keeps it away from everything else |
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
- An activation says what it waits for, has an end for each wait, and its Cancel works until Android gives NewEra its access (`PhonePairingService.cancellable`). Without Wi-Fi it says so at once: the switch of Wireless debugging may stay on without any.
- The car display always asks Android for a power group of its own and for never being locked (`DesktopModePolicy.isolationAttempts`). What Android says of it is not believed blindly: while the phone is locked, `PhoneSleepKeeper` looks at the picture that goes to the car (`CarPicture`, `GlRelay.look`).
- A dark picture alone wakes no phone for long: the cause is proven only when the picture comes back at once (`PictureTrial`). What was learned holds for one build of Android.
- The activation leaves the running NewEra alone: `am instrument --no-restart`. Without a new start the process has to open the functions it needs itself (`HiddenAccess`). Where that fails NewEra is started anew, as until 0.0.64. Its end goes through `finishAlone`; `Instrumentation.finish` would end the process.
- A page that an open app, the picture of a sleeping phone or an activation depends on names in `configChanges` whatever does not alter it: other system colours (`assetsPaths`, every new wallpaper), a keyboard, a turn. Without that Android starts the page again (`KeepsItsPageTest`; the probes change the colours themselves with `PhoneColors`).
- The size of text and buttons belongs to the running display and can change at any time (`EmbeddedSessionRegistry.changeDensity`). The desktop page starts again with it and opens the same app, and the sheet that changed it (`ScreenSheet`).
- A setting of the picture acts at once while the car is connected: sizes of apps, bar and everything through `EmbeddedSessionRegistry`, resolution and quality through `LivePicture`. Only in CarLink the head unit alone decides about the resolution.
- Another resolution is on trial. A head unit that cannot show it leaves the driver without a picture, so the last one comes back after 15 s unless the person says on the phone that they see the new one. A connection that ends during the trial goes back too (`PictureTrial` in `link`).
- The quality that the person chooses never goes above what the head unit was found to take (`BitratePolicy.choose`).
- The shape of an app never limits it to a strip. While an app is on the car screen, Android is asked to let it fill every window (`AppFill`: the compatibility switches 265451093 and 265464455). They belong to the app and not to the display, so NewEra notes every app it asked for and takes the switch back when the car display ends or, after a crash, at the next start. On the phone the app turns as before.
- An app gets the place of the bar only when it goes to the whole screen itself after it showed the bars of the system (`FullscreenRoom`), or when the person chooses it. A game or a map that never shows those bars keeps the bar. The tab at the left edge always brings it back.
- No button of a bar moves or vanishes. One that has nothing to do is dim.
- What the settings say about the car screen comes from `CarScreen`, which asks the same rules as a connection.
- A new setting that the person can choose goes into `DexPrefs.CHOICES` or `AaPrefs`, so that **Restore default settings** brings it back (`DefaultSettings`). What the person did, such as the activation, the pairing or the car, does not.
- A dimmed row says why (`AccessLockPolicy`). Waiting for a cable dims nothing.
- The shell reads and writes the files of an activation in its own process (`ShellFiles`). Android's `content` command is only the way out where that fails: it starts a runtime for every file.
- Android's own names of permissions and apps are in the language of the phone. The pages of NewEra are English, so they use `PermissionWords` and `EnglishLabels`.
- Codes of the ad service belong in the log, not on a page.
- Passwords, network names, keys and the list of apps never reach the log. Neither do names, numbers and calls: a failure while they are read is logged without its text.
- Contacts and recent calls live in the memory of the phone while the car shows them, and nowhere else (`PhoneData.stop` forgets them). A call is deleted only after a question on the car screen.
- NewEra is never the default phone app. It follows calls as an `InCallService` with the app op `MANAGE_ONGOING_CALLS`, which comes with the activation. Without it calls can still be answered and ended, but not muted, held or joined (`CallBoard.full`).
- Nothing of a call stays on the map when it is over. `CarPhone.render` hides what was made for a call also when there is none any more; the probe `car-phone` looks at the map after every call.
- The call page of the phone's own app belongs on the phone. Android 17 opens it on the display that was touched last, which is the car's. If it covers the car page within 9 s after a call was placed or taken there, NewEra brings its page back once (`CarPhone.coveredByCall`), and the open app stays. An emergency number is left alone: Android wants it confirmed on that page.
- The pages of the phone use the glass, the corners and the theme of the launcher (`PhoneLook`), and only its tab shows the keypad. A key types on the touch itself, not on the click after it, so a broken touch never takes a digit out of a number.
- The name of a car is only shown after the person chose it, and only with the head unit it was chosen for.
- The person's choice comes before the settings known for the head unit, and those before what the head unit asks for. Where it asks for nothing, the size it asked for last time counts (`AaPrefs.screens`), then 1280 × 720. The shape of the screen is kept, also when the phone cannot encode its exact size (`DesktopGeometryPolicy.easier`).
- Nothing about a head unit is guessed. A rule for one head unit needs a log of that head unit: [HEAD-UNITS.md](HEAD-UNITS.md).

## What a lock does to the car display

Measured with `phone-sleep-kinds` by the colours of a test app, on Android 13 to 17, debug and release build. "Page": one that asks to be shown over the lock, as NewEra's does. "App": any other.

| Kind of display | Phone locked without a PIN | Phone locked with a PIN |
|---|---|---|
| Group of its own, never locked: what NewEra asks for, on Android 17 through `VdmHostCore` | page and apps go on | page and apps go on |
| Group of the phone, public: what is left where a firmware refuses the first one. `PhoneSleepKeeper` keeps the phone awake | page and apps go on | apps wait. SystemUI lays its clock over the page: up to Android 15 nothing else is seen, from 16 on the page goes on behind it |
| Group of the phone, private | page and apps go on, also while the phone sleeps | page goes on, apps wait |

- The third kind is not used, although it spares the clock: Android refuses windows of an app that has no page on a private display, and a keyboard is such an app. That comes from the sources of Android 13 (`WindowManagerService.addWindow`, `hasAccess`), not from a test.
- Once the clock lies over the car nothing takes it away but the PIN: not the page opened again, not another size of the display, not sleep and waking up (`phone-sleep-pin`).
- Brightness proves nothing here. The clock is bright too.

## Where to look

| What a person sees | Where |
|---|---|
| Frozen picture, then a new connection | `the head unit stopped reading` in the log, `StreamTransport` |
| Touch answers late, or the picture jerks | `dynamic fps` in the log: `backlog` is the head unit, `encoder` the phone. `videoWaitMs` in `DESKTOP AV` |
| Wrong size of the picture in one car | The line `CAR:` in the log, `CarPreset`, `DesktopVideoSelection.resolve`. **Settings → Your car** shows what the head unit asks for and what it gets |
| An app fills only a strip of the car screen | `AppFill`, the lines `APP SHAPES` in the log. `app-shapes` shows upright and wide apps on every version of Android |
| The bar is gone, or does not go | `FullscreenRoom`. Before Android 15 the system does not tell, and only **Screen and size → Full screen** does it |
| The picture goes back to its last size | `LivePicture`: nobody kept it. `THE PICTURE CHANGES` in the log |
| Text and buttons keep their size after a change | `DESKTOP density` in the log. Samsung DeX keeps the size it started with |
| The open app on the car closes by itself for a moment | The page was started again. `live-density` writes what had changed before each start (`Births`). See `KeepsItsPageTest` |
| NewEra vanishes during the activation | `ACTIVATION without a new start` and `stays=` in the log |
| Blocks or a black screen on one car only | `HeadUnitVideoLimits`, the flags `hu…` in `AaBridge` |
| The car goes dark when the phone is locked | `PhoneSleepKeeper`, the lines `DESKTOP LOCK` and `PHONE SLEEP` in the log. `device_check.py probes --probe car-lock-facts` shows what each version of Android does. On a car display that shares the group of a phone locked with a PIN apps wait until it is unlocked. SystemUI also lays its clock over the page of NewEra (`phone-sleep`, result `pin`; `phone-sleep-kinds` compares kinds of displays) |
| No sound after a call or the radio | `huPausedAa` and `onCarlifeMusicControl` in `AaBridge` |
| Sound before or after the picture | `ReceiverAudioCalibration`, `VideoHold`, the lines `DESKTOP AV` and `the pictures wait` in the log |
| "The display service stopped" | `DexUserService`, `DesktopRecoveryPolicy` |
| Wi-Fi: the phone does not join the car | `CarNetwork`, `CarNetPolicy`, lines `net/car-…` in the log |
| NewEra does not get to the pairing code by itself | The lines `PHONE pairing reader` in the log, `PairingPage` (what it recognises), `PairingPace` (when it gives up) |
| The phone in the car shows no names or calls | **Settings → Phone calls → Contacts and recent calls**; the lines `PHONE contacts` and `PHONE call log`. Mute and hold are missing: `MANAGE_ONGOING_CALLS`. `device_check.py probes --probe car-phone` places, takes and deletes real calls of the emulator. Its modem loses some of them; `modem-alone` counts how many without NewEra |
| The phone's own call page covers the car screen | `PHONE the call page of the phone lay on the car screen` in the log |
| The activation waits, or takes long | The lines `PHONE activation` and `PHONE loopback` in the log, `PhonePairingService`, `ManualAccessLauncher` |
| A cause on the help page | `ConnectionDiagnosis`; the records are in the preferences `connection_log` |
| The car stays on the radio, or leaves it | `DesktopSilenceGate`, the lines `MEDIA INIT` and `MEDIA PAUSE` in the log |
| Which settings the person had | the line `SETTINGS changed` at the start of the connection |
