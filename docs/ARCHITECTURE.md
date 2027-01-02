# How NewEra works

A map for whoever changes the code: where things are, how picture and sound travel, and what must stay true. Reasons for single decisions stand next to the code and in the documents linked here.

## Modules

| Module | What it is |
|---|---|
| `android/app` | The phone app: activation, the car's desktop, CarLife and CarLink |
| `android/carlink` | The CarLink protocol, phone side: [CARLINK.md](CARLINK.md) |
| `android/launcher` | NewEra Launcher, the car screen with cards. Its own document: [NEWERA_LAUNCHER.md](NEWERA_LAUNCHER.md) |
| `sdk/desktop-panel-v1` | The interface for panels of other apps: [DESKTOP-COMPONENT-API.md](DESKTOP-COMPONENT-API.md) |
| `emulator` | A head unit for CarLife and CarLink on a second Android device, for work without a car: [its guide](../emulator/README.md). The CarLink part also takes part in the tests of the app |
| `tools/qa` | The checks that run on emulated phones |

The CarLife protocol itself (messages, frames, handshake) comes from the library `carlife-engine`.

## Packages of the app (`com.headswap.desk`)

| Package | Task |
|---|---|
| root | `BridgeService` owns a connection from start to end. `CarLifeSession` speaks CarLife with one head unit |
| `link` | `LivePicture` hands a new size or quality to the running connection. Transports: USB (`StreamTransport`), Wi-Fi (`MultiSocketTransport`), finding the car (`link/car`), Bluetooth (`link/bt`: `CarlifeBtProbe` waits for the head unit, `CarReach` connects the paired car, `CarCalls` knows who takes the calls), CarLink (`link/carlink`) |
| `aa` | `AaBridge` joins the desktop with the head unit: video, sound, touch, music data, and the peculiarities of head units. `AaTranscoder` encodes the picture. `BitratePolicy` fits it to the connection |
| `dex` | Activation, and the helper processes that own the car's display (`DexUserService`, `DelegatedDexConnector`, `ShizukuDexConnector`) |
| `desktop` | The Android Desktop screen in the car. It is also the page under NewEra Launcher. The bar stays. `FullscreenRoom` lets it make room only where the driver asked for it. `DotField` draws the empty desktop, `DesktopSpots` knows the six apps on it. `NoticeBoard` shows calls and notifications above every app and every launcher, `BellButton` of the launcher module counts them in both bars. `DesktopVoice` listens; its words stand in one `VoiceLine` above the bar or inside the card that is answered, or in the `VoiceSheet` over the keyboard |
| `voice` | Voice search in the open app, and what the driver asks of NewEra itself (`SpokenCommand`). `VoiceEar` listens through the phone or through the car (`CarMicrophone`) |
| `component`, `embed` | Panels of other apps inside the desktop |
| `notify`, `cluster` | Calls and notifications of the phone for the car screen (`CarNotices`, `CallControl`), navigation hints, data for the instrument cluster |
| `diag` | How the last connections went, and what that says about a fault. No car, phone or person is in it |
| `reserve` | The Drive Reserve and the ads on the phone. `WebBanner` shows a page of an ad network and keeps it away from everything else, `TripAd` is the ad after a drive |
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
- The Wi-Fi of the phone is kept awake only while a car is connected over it (`WifiAwake`). The phone itself stays awake for one round of waiting for a wireless head unit and for an activation, not for longer.
- Ports that another app still holds are asked for again; the wait does not end with them.
- A timer runs only while it has work (`WhilePending`), and timers with the same period share one wake-up.
- A cause is named on the help page only when several connections show it (`ConnectionDiagnosis`). A single break says nothing.
- An activation says what it waits for, has an end for each wait, and its Cancel works until Android gives NewEra its access (`PhonePairingService.cancellable`). Without Wi-Fi it says so at once: the switch of Wireless debugging may stay on without any.
- The car display always asks Android for a power group of its own and for never being locked (`DesktopModePolicy.isolationAttempts`). What Android says of it is not believed blindly: while the phone is locked, `PhoneSleepKeeper` looks at the picture that goes to the car (`CarPicture`, `GlRelay.look`).
- A dark picture alone wakes no phone for long: the cause is proven only when the picture comes back at once (`PictureTrial`). What was learned holds for one build of Android.
- The activation leaves the running NewEra alone: `am instrument --no-restart`. Without a new start the process has to open the functions it needs itself (`HiddenAccess`). Where that fails NewEra is started anew, as until 0.0.64. Its end goes through `finishAlone`; `Instrumentation.finish` would end the process.
- A page that an open app, the picture of a sleeping phone or an activation depends on names in `configChanges` whatever does not alter it: other system colours (`assetsPaths`, every new wallpaper), a keyboard, a turn. Without that Android starts the page again (`KeepsItsPageTest`; the probes change the colours themselves with `PhoneColors`).
- The size of text and buttons belongs to the running display and can change at any time (`EmbeddedSessionRegistry.changeDensity`). The desktop page starts again with it and opens the same app. Sizes are changed on the phone only.
- A setting of the picture acts at once while the car is connected: sizes of apps, bar and everything through `EmbeddedSessionRegistry`, resolution and quality through `LivePicture`. Only over CarLink a new resolution counts from the next connection on.
- Another resolution is on trial. A head unit that cannot show it leaves the driver without a picture, so the last one comes back after 15 s unless the person says on the phone that they see the new one. A connection that ends during the trial goes back too (`SizeTrial`).
- The quality that the person chooses never goes above what the head unit was found to take (`BitratePolicy.choose`).
- The shape of an app never limits it to a strip. While an app is on the car screen, Android is asked to let it fill every window (`AppFill`: the compatibility switches 265451093 and 265464455). They belong to the app and not to the display, so NewEra notes every app it asked for and takes the switch back when the car display ends or, after a crash, at the next start. The note alone does not say that Android took the switch: what it refused is asked for again when the app is opened the next time. On the phone the app turns as before.
- The bar never goes away. No app, film or setting takes its place, and nobody can send it away: the way home and out of an app is always in sight. Full screen existed in 0.0.67 and 0.0.68 and was taken out on purpose.
- No button of a bar moves or vanishes. One that has nothing to do is dim.
- While somebody speaks an answer, its card stays and nothing lies over it. A card or a row of the list is never replaced below a finger: the button would lose its tap (`NoticeBoard.draw`, `NoticeShade.refresh`).
- Words that wait for **Send** are seen to their end. Where there is no room, the message above them gives up its lines first (`GivingColumn`), and then the beginning of the words goes (`NewestWords`).
- What the settings say about the car screen comes from `CarScreen`, which asks the same rules as a connection.
- A new setting that the person can choose goes into `DexPrefs.CHOICES` or `AaPrefs`, so that **Restore default settings** brings it back (`DefaultSettings`). What the person did, such as the activation, the pairing or the car, does not.
- Wi-Fi is for an activation: the first one, and after a restart or an update. While the activation lives nobody is asked for a network, whatever happens to Wi-Fi, debugging, the cable or the list of recent apps (`without_wifi` in `device_check.py`).
- A dimmed row says why (`AccessLockPolicy`). Waiting for a cable dims nothing.
- The shell reads and writes the files of an activation in its own process (`ShellFiles`). Android's `content` command is only the way out where that fails: it starts a runtime for every file.
- Android's own names of permissions and apps are in the language of the phone. The pages of NewEra are English, so they use `PermissionWords` and `EnglishLabels`.
- Codes of the ad service belong in the log, not on a page.
- Passwords, network names, keys and the list of apps never reach the log. Neither do names, numbers, calls, spoken words and what notifications say: the name of a Bluetooth device is the only one, and its address is cut.
- NewEra has no phone app of its own. The phone app of Android opens in the car like every other app, and stands in a bar only while it is open. NewEra reads no contacts and no list of calls. It learns whether a call goes on (`PhoneCalls`), so that the sound of the apps pauses and the head unit knows, and for the card of a call what Android's notification says about it.
- Calls and notifications come through Android's own door for them (`ClusterNavigationListener`), so no app has to be open. They are read only while a car page watches (`CarNotices.watch`), stay in memory, and are gone when the page ends.
- The cards lie in the window of the car page (`NoticeBoard`). They need no right to draw over other apps, and nothing of them can be left behind on the phone. A card never takes the keyboard from the app below it.
- A call is answered and ended as in Android's own shade: with the button that its app offers. Only for a call of the phone there is a second way, Android's telephone service with the rights of the activation (`CallControl`): at once if the app offers no button, and after two seconds if the tap has changed nothing. Otherwise the page of the app opens. Which device the voice comes out of is decided by Android and the app that calls, not by NewEra.
- A card slides in only where Android would let one slide in on the phone: importance, Do not disturb, and no second time for the same words (`NoticeRules.peeks`).
- The voice of a call goes over Bluetooth, straight between the car and Android. NewEra only makes that connection where the car does not (`CarReach`), with the rights of its activation, and never hears what goes over it. It calls only paired devices: the one that the head unit named, the chosen one, the last one, or one that says of itself that it is a car. It takes nobody's headphones away, and a link that somebody ends by hand stays ended (`CarReachPolicy`).
- NewEra begins a pairing only with the head unit that told its address over the connection, or when the person taps **Pair my car**. The number is compared by the person, in Android and in the car. After an answer, also a “no”, nobody is asked again; a head unit that was out of reach has not been asked.
- Words that were spoken are written once. Where it cannot be seen that they arrived, NewEra says so and does not write them a second time (`VoiceDelivery`). A search alone follows the app, once: if the field is gone and the app shows another place for words before they were seen, they go there.
- The buttons and the knob of the car belong to the sheet that is open, whichever it is (`ownedHardwareDialog`). Back closes it and nothing behind it.
- A sentence is a command only if it is one word for word (`SpokenCommand`). In a conversation it belongs to the message. “The app has no text field” is said only when the app was read; otherwise the line says that it was not.
- Nobody moves the apps on Home or on the desktop but the person. They close up until the person puts one beside a free place (`HomeOrder`).
- The page of a call never takes the car page away. Android shows it on the display that was touched last, and that can be the one under the apps of the car. While a call rings or is held, NewEra brings its page back (`CallCover`), and the open app stays. After four times in a minute the phone wins, so that two pages do not fight.
- While NewEra waits for a wireless head unit it listens as long as Bluetooth is on, and again at once when it comes back (`CarlifeBtProbe.listen`). A listener that Android ends comes back after a pause that grows. The newest connection of a head unit counts; only the chosen car gives way to nobody (`BtListenPolicy`).
- A CarLink head unit that is known is connected without a code and without a tap. One that has just ended the connection is left alone until it was silent for a while (`CarLinkAtHand`).
- Headphones, a speaker or a watch are never called the car. The car is the chosen one, or what says of itself that it is one (`BtKind`). The wait for a car ends only when it is not connected any more, not when one of its links goes (`BridgeService.checkAutoOff`).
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
| Black bars around the whole picture, the dock included | The line `HU REQUESTS RESOLUTION` in the log: the head unit asked for the size of a small window and shows CarLife on its whole screen. NewEra follows a head unit that asks again (`DesktopVideoSelection.follow`); for one that does not, the person chooses a size under **Resolution** |
| An app fills only a strip of the car screen | `AppFill`, the lines `APP SHAPES` in the log. `app-shapes` shows upright and wide apps on every version of Android |
| The bar is gone | That must not happen: nothing in the code hides it. `app-shapes` watches it while an app hides the bars of Android. Look whether the page itself is in front (`DESKTOP` in the log) |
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
| NewEra does not get to the pairing code by itself | The lines `PHONE pairing reader` in the log, `PairingPage` (what it recognises), `RowSearch` (how it looks for a row), `PairingPace` (when it gives up) |
| The car does not find the phone over Bluetooth | The lines `listen`, `listen-dead`, `wait`, `refuse` and `adapter` of `bt` in the log. `device_check.py probes --probe bluetooth` switches Bluetooth off and on during the wait |
| The car is paired, but Bluetooth does not connect | The lines `reach`, `reach-why` (the reason), `reach-policy` (the switch “Phone calls” in Android), `pair-invite` and `pair-anew` of `bt` in the log, `CarReachPolicy`. What a CarLife head unit says about its Bluetooth, and the answer: `CarReachPolicy.Talk` |
| “didn't say where it takes words”, or the words land in the wrong field, twice or not at all | The lines `VOICE` in the log, `ShellFields`, `FieldFinder`. `KeySeries` sends one key after the other, each when the app has dealt with the one before, and `VoiceDelivery` looks at the length of a search before it presses Enter, and at the length of a message after it was written. Up to Android 15 the list of views has no text, and the cursor that the field tells the keyboard counts the letters (`EditorDump.letters`). `device_check.py probes --probe voice` shows pages of every kind |
| A spoken name does not find its app | `SpokenApp` (words, purposes), `SpokenSound` (the same name in Arabic and Latin letters). The log never has the words |
| A call is not heard in the car | **Settings → Calls and Bluetooth** says who takes the calls (`CarCallPolicy`). `CALLS the voices go to` in the log names the kind of device some seconds after the call began: 7 is Bluetooth, 1 and 2 are the phone itself |
| A call or a message does not appear on the car screen | The lines `NOTICES` and `CALLS` in the log: whether Android gave NewEra the notifications. `NoticeRules` and `CallRules` say what is shown. `device_check.py probes --probe notices` plays a messenger with messages and calls |
| “I didn't hear anything” although the driver spoke | The lines `VOICE` in the log tell silence, words that were not understood, and a microphone that Android has silenced apart. **Settings → Sound → Microphone** chooses between phone and car |
| CarLink over Wi-Fi does not connect | The lines `CARLINK` in the log name the step: Bluetooth, Wi-Fi, pairing, picture. [CARLINK.md](CARLINK.md) |
| The page of a call covers the car screen | `a call of the phone app lay on the car page` in the log. `device_check.py probes --probe phone-app` opens the phone app in the car and takes real calls of the emulator. `modem-alone` shows what its modem does without NewEra |
| Android 17: the car screen is not ready after a drive, or wants Wi-Fi | The lines `VDM` in the log. Debugging starts anew with every change of the cable and ends the display host; `VdmHostKeeper` gets it back. Without a network it needs the port that the person allows (`DriveWithoutWifi`, `IndependentRecoveryAccess`) |
| The activation waits, or takes long | The lines `PHONE activation` and `PHONE loopback` in the log, `PhonePairingService`, `ManualAccessLauncher` |
| A cause on the help page | `ConnectionDiagnosis`; the records are in the preferences `connection_log` |
| The car stays on the radio, or leaves it | `DesktopSilenceGate`, the lines `MEDIA INIT` and `MEDIA PAUSE` in the log |
| Which settings the person had | the line `SETTINGS changed` at the start of the connection |
