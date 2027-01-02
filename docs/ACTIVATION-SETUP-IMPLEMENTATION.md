# Activation and initial setup

The implementation is based on the current HeadSwap Desktop 0.5.1. It was compared against the original HeadSwap `8ab72c8846e7777ac355ae6260ab1ce78cba0af4`, files `dex/PhoneActivationService.kt`, `dex/PhoneAdb.kt`, `ui/Readiness.kt`.

## Changes

- In the wireless debugging list, the new pairing is named `NewEra` (`headswap-desk` before NewEra 0.0.2). The key stays in the private data of `com.headswap.desk`, encrypted with an Android Keystore key. The original app's key is not accessible and is not used. An already saved pairing is not removed on update. To change the old record's label, Android requires an explicit "Pair again".
- Pairing and activation run in a separate foreground service, `PhonePairingService`. The system window with the code stays open. A high-priority notification contains three short steps and an "Enter 6 digits" button. Spaces are allowed when pasting; the code is checked as six ASCII digits. Android replies do not let the app universally request a numeric keyboard, so the format is validated after input.
- A reply applies only to the current attempt. It uses an explicit mutable PendingIntent to a non-exported service and a random attempt ID. Old replies and repeats during verification do not start a new operation. The code itself is never written to a file, the Activity state or the log, and the notification does not echo the entered digits.
- Separate notifications for waiting and for the code. After the code is sent, the SystemUI reply indicator is cleared immediately. An error can be corrected in a new reply. Input is limited to five minutes; port discovery and network connections have their own timeouts. Cancel closes discovery and stops waiting. After the launch is handed to Android, the result is checked by the existing `PhoneActivationStatus` protocol.
- The activation mechanism is unchanged. The service uses `DexAccess`, checks its own address and the existing local installation with a nonce, and starts the same launcher. The notification does not accept commands, addresses or a privilege set.
- If notifications are denied, manual input in split screen remains. The local network permission is requested only when needed on Android 17+.
- Initial setup has three screens. Notifications and battery optimization exemption are requested with separate buttons, followed by components and the activation instructions. Steps can be skipped or reopened in settings. An existing pairing does not force setup to run again.
- The home screen gets a USB / Wi-Fi CarLife choice and a link to wireless head unit setup. ADB activation and the CarLife transport remain separate actions.
- Speed settings show Mbit/s instead of a fixed frame rate. Independent toggles for automatic music resume and the notification shade were added. The shade is off by default.

## Checks

The `PairingReplyPolicyTest` unit tests check the code format, rejection of an old reply, the one-time input window and the public identity. `DesktopPrefsTest` checks migration and persistence of the new settings.

Testing on a real phone requires a new pairing with system settings open, a wrong code and re-entry, cancellation, denied notification permission, and completion after the activated process restarts. Bluetooth/Wi-Fi Direct availability and OEM battery-saving behaviour are checked separately from the emulator build.

## Head unit notification shade

- Shown as a bounded `TYPE_APPLICATION_OVERLAY` window on the current parent virtual display. It is not created on display 0, does not follow a foreign monitor, and is removed when the live session or the permission is lost.
- The standard Android "Display over other apps" permission is turned on by the user after an explanation. No spoofing of system trusted flags, accessibility services or interception of other Activities is used. The permission is granted over ADB only if the user chooses "Allow everything".
- The shade works independently of the profile Activity, including on top of DriveDeck and an external component. The collapsed handle takes up only its own area. It opens with a tap or a downward swipe. The expanded shade shows up to 50 current notifications and lets you dismiss an entry or clear the list.
- The filtering from the original `launcher/NotificationsLogic.kt` (GPL-3.0, `8ab72c8`) is kept. Our own, ongoing and non-dismissible entries, group summaries, calls and players are skipped. Only notifications of the current Android user are accepted. Text is size-limited and kept only in the memory of the active session. The model is cleared after disconnecting.
- If the phone is locked, the text of all cards is hidden, even if the head unit screen is independent of the lock. Tapping a card does not fire an opaque PendingIntent on the phone. Special content, keys, senders and texts are never written to logs.
- Since 0.0.71 this shade is gone. Calls and notifications are shown in the window of the car page: [NEWERA_LAUNCHER.md](NEWERA_LAUNCHER.md#calls-and-notifications). The tests named here went with it.
- `HuShadePolicyTest` covers permissions, display ownership, text hiding when locked and the bounded list. `NotificationShadeProbe` is meant only for a disposable emulator; it uses a real system test notification and checks the window's actual displayId, NLS delivery and removal of the window/model after the session ends.

## 0.6.0 checks performed

- A full `testDebugUnitTest`, `assembleDebug`, `assembleDebugAndroidTest` build passed on the current code (build9). Later changes to the shade and its test were also built (build10–12).
- Android 17 / API 37, disposable AVD: `PhonePairingUiProbe` confirmed the real RemoteInput button, hiding the code on the lock screen, retry after a wrong format, cancellation with notification removal, and rejection of an old reply.
- On the same AVD a real first pairing was performed. In the regular HeadSwap UI "Activate from phone" was tapped, the six-digit code was opened in the system wireless debugging window, then sent through the notification with Settings open. `PhoneActivationStatus.phase=READY`, `computer-access.ready=true`, and audio and panel access were verified. In the system list the new device is named `headswap-desk`. The computer activation command was not used for this test.
- `NotificationShadeProbe` on API 37: a real test notification was delivered through NotificationListenerService; a regular tap on the collapsed handle on the virtual display opened the cards; after the session ended, the window and model were removed. The check uses a real underlying Activity and a continuous frame consumer. The screenshot was updated after the fonts were enlarged.
- Local images are in `../artifacts/0.6.0-local/qa-ui/`: `onboarding-api37.png`, `notification-shade-api37.png`, `adb-headswap-desk-api37.png`. This is a disposable emulator check, not confirmation of a specific car head unit or OEM battery restrictions.

For final acceptance on a real phone, the manufacturer's notification behaviour and re-activation after a reboot remain. For CarLife: a stock wireless head unit, real shade touches and notification compatibility with the selected profile active.

### Final re-check

The final build19 passed unit tests, the APK/test APK build and lint with no errors. On API 37 the shade opened twice in a row with a single real touch after InputDispatcher confirmed the visible window; after the session ended, the window and model were removed.

The check found a system limitation of regular overlays: a protected Android screen (in particular an open wireless debugging page) can set `HIDE_NON_SYSTEM_OVERLAY_WINDOWS` and hide such a shade even on a secondary display. After leaving that page for the regular home screen, the shade works. The app respects this Android limitation and does not spoof the window with system flags. For a repeatable check, the regular phone screen is used, and for `cmd notification post` the ADB shell uid 2000: a test root adbd attributes the notification to a non-existent `root` package.

Android 13 / API 33, build19: the shade also passed the single-real-touch check with a delivered NLS notification and cleanup after disconnecting. `PhoneCurtainProbe` confirmed the black phone window, recovery, and independent continued drawing on the virtual screen. Clean capture: `../artifacts/0.6.0-local/qa-ui/notification-shade-api33.png`.

A full first pairing on API 33 is not confirmed yet: on the prepared AVD, the system developer options action opened `DevelopmentSettingsDisabledActivity`; when developer mode was enabled the normal way, the emulator's debug transport disconnected. This is a limitation of the current AVD check. The real first pairing and activation chain was confirmed on API 37 with a regular `adbd` uid 2000, without root; the shade and dimming checks on API 33 were done before that and saved separately.

### Switching between access methods

An active HeadSwap activation owns its service even when the CarLife session is stopped. When Shizuku or the fallback ADB is chosen, the app first offers to explicitly end the activation and close HeadSwap; the new method and profile are not saved until then. The user opens the app and repeats the choice after it has ended. The same gate applies when switching to a profile with a different saved access method, but does not prevent switching to a profile with the same backend.

The end of `requestStop` is not treated as confirmation that resources were released: the lease keeps its owner until `end`, after the native host shuts down. Automatic connection does not start another backend in this gap. This uses the existing access shutdown and does not introduce a parallel host or move its native ownership between processes.

### Manual picture settings

The speed choice gained a "Custom speed…" item: an integer value of 1–20 Mbit/s. It is saved with the other settings and shown in the list, while the frame rate stays dynamic. The existing "Custom resolution" is kept: even horizontal sizes of 640–1920 × 480–1080; invalid values are not saved. The encoder additionally checks the actual combination of settings when connecting. The defaults of 1280×720 and 128 DPI and previously saved settings are unchanged.

## Lasting activation, permissions and restricted settings (after 0.0.46)

Android ends an activation with every restart of the phone and with every update of NewEra. Nothing can change that, but bringing it back no longer needs a hand:

- **Stay activated** is a switch of its own on the Activation page, separate from "Connect automatically". It uses `WRITE_SECURE_SETTINGS`, which Android gives to nobody by itself: the paired debugging connection grants it with `pm grant` after the user has read what it does. With it NewEra writes one setting, `adb_wifi_enabled`, and only while the phone is on a Wi-Fi network. It never turns Wireless debugging off. Android may ask once about each new Wi-Fi network; NewEra waits for the answer and writes the setting only once.
- Android forgets a pairing that was not used for 7 days (`adb_allowed_connection_time`), which would bring the code back for everybody who seldom restarts. While "Stay activated" is on, this limit is off. That holds for every paired computer, so it is part of the question. Switching it off gives the earlier value back.
- After a restart (`BOOT_COMPLETED`), after an update (`MY_PACKAGE_REPLACED`) or as soon as Wi-Fi is there, `ReactivationReceiver` starts the same `PhonePairingService` in an unattended mode: no question, no page over what the user does, short waits. What fails then is tried again by itself after 45 seconds, 4 and 15 minutes (since 0.0.68): a phone that has just started is busy, and its Wi-Fi comes and goes. One notification comes with the second failure, and goes away when it works. A new try also comes at the end of a drive and when the car's cable is plugged in. The receiver is disabled in the manifest and is enabled only together with the switch. A car session always comes first.
- When NewEra is opened, it activates itself once per restart, version or loss, if nothing has to be turned on by hand. "End access" counts as the wish not to.

The first activation still needs the 6-digit code. The Activation page shows the four steps (Developer options, Wi-Fi, Wireless debugging, code) as they stand, and the large button always does the next one. After a failure there are "Use a new code" and "Send log". When everything is on, "Activate" on the home page is enough.

**Allow everything** (`PhoneGrants`) lists what is missing with its reason, and after "Allow all" runs fixed commands for this package over the paired connection. Before that it proves with a file of this installation that the connection leads to this phone. Only what Android reports afterwards counts. Some manufacturers block such commands until "USB debugging (Security settings)" is on; the answer then names what is left.

**Restricted settings.** Android 13+ holds back notification access, and Android 15+ also display over other apps, for an app installed from a file. On most phones the menu item "Allow restricted settings" appears in App info only after Android has refused the access once. So `RestrictedSettings` opens the access page first, looks at the result on the way back, and only then shows the way through App info; after that it opens the access page again. There is no separate notice for restricted settings any more, only for the access that is really wanted.

**Display over other apps** is used to darken the phone over any app. A window for the pairing code over Android's own dialog was considered and left out: since Android 12 the Settings app hides such windows, so a code that is typed goes through the notification or the field on the Activation page.

Covered by `WirelessDebuggingPolicyTest`, `RestrictedSettingsPolicyTest` and `InitialSetupStatusPolicyTest`. The restart itself, Android's question about a network and the manufacturers' limits have to be tried on a real phone.

## The first activation, from a phone where nothing is on (after 0.0.50)

The first run has two pages: the car screen, then the activation. The page with permissions between them is gone: the activation asks only for what it needs itself (notifications, and the local network on Android 17), and the rest follows afterwards with one tap.

- **Coming back by itself** (`SettingsTrip`). About phone is opened at the build number inside NewEra's own task. While the person is there, NewEra looks at the setting every 400 ms, for 10 minutes at most. When Developer options are on, it closes that page, brings itself to the front and goes on with the next step. Up to Android 14, the settings switch their developer page on only when they show themselves the next time; NewEra waits for that page to answer, 3 seconds at most, because it would only say "enable developer options first". If Android froze NewEra in the meantime, or the person came back by hand, the way goes on when NewEra is opened. The same holds for Wi-Fi.
- **A notification that follows the person** (`PairingStageTracker`): turn on Wireless debugging, get the pairing code, enter the 6 digits. It comes to the front once per stage, once per new window with a code (Android announces it on the network) and after a wrong code, never while the digits are being typed. The code can be typed at any time except while Wireless debugging is off, because neither the switch nor the window is certain to be reported.
- **A folded notification.** Below other notifications Android 13 shows this one without its place to type. A tap on it brings it up again over the window; it opens no page, because any other page would close Android's window and its code.
- **A key that is not stored yet.** Right after the code, Android may refuse the new key for some seconds. NewEra tries again for 15 seconds before it asks for another code.
- **The code was typed by a person** until 0.0.62. Reading it from the screen needs an accessibility service, which had been left out on purpose. The owner asked for it afterwards; see the next section. Typing stays as the other choice.
- **The rest with one tap.** After the first pairing, "Allow everything?" is shown once. It now holds USB debugging too (`settings put global adb_enabled 1`), last in the list, because some phones restart their debugging with it. On Android 17 the activation itself needs USB debugging, so it turns it on at the start and says so on the page before. NewEra never turns it off, and never touches it without a person or during a connection.
- **Restoration on Android 17.** If the phone's network debugging already belongs to something else, NewEra changes nothing there and finishes the activation without the restoration after a USB disconnect; the activation page says what that means. Before, the whole activation failed. The emulator is such a device: its debugging always listens on port 5555, so the restoration itself can only be tried on a phone.
- **A failure stays in view.** The reason stands on the home page until the next attempt, for 10 minutes at most.

Covered by `PairingStageTrackerTest` and `WirelessDebuggingPolicyTest`, and on real Android 13, 15 and 17 by `device_check.py activation` (see [BUILDING.md](../BUILDING.md)). The pages of Samsung, Xiaomi, Oppo and the others have to be tried on their phones.

## NewEra reads the code itself (after 0.0.62)

The person joins a Wi-Fi network and agrees to what is asked. Everything else is NewEra's.

- **One question first** (`GrantSheet.askForAutomatic`): before the first page of Android, NewEra says what it would do, what Android will ask, and which permissions it then allows itself. "Allow" covers the permissions too (`DexPrefs.agreedGrants`), so "Allow everything?" does not come afterwards. "Type the code myself" leaves everything as it was.
- **An accessibility service** (`PairingCodeReader`) is the only way Android offers to read another app's window. Its declaration limits it to `com.android.settings`. It looks at a page only while an activation waits there (`PhonePairingService.readerNeed`) or while About phone is open for the build number. Only the person can switch it on, once. Afterwards NewEra holds `WRITE_SECURE_SETTINGS` and turns it on for the moment a new code is needed. It switches itself off as soon as the pairing is done: some banking apps refuse to run beside any accessibility service.
- **What it does** (`PairingPage`, without Android and therefore tested): the build number, the switch of Wireless debugging, its page, "Pair device with pairing code", the code and the port in that window, and the button that closes "Pairing unsuccessful". The rows are found by the names that the settings app itself has for them in the language of the phone, the code by the id of its line. Where a manufacturer renamed the line, the only six digits beside an address count, and never those on the page with the paired devices.
- **What it never does:** the screen lock (a page with a password field is left alone) and Android's question about the network. That question belongs to SystemUI, which the service cannot see. It comes a moment after the switch, and a page that opens over the question leaves it without an answer. Up to Android 16 the switch goes back off until the network is allowed, so NewEra sees that it has to wait. Android 17 keeps its switch on and only turns off the rows for the pairing. There NewEra opens the page of Wireless debugging first and uses the switch on it, so nothing has to open afterwards, however late the question comes. A fixed pause of 2.5 seconds was not enough on a slow phone; it remains as a second guard. When the rows stay off for 6 seconds after the last switch, NewEra turns the switch off and on, twice at most, and Android asks again. The code is not logged and not stored.
- **When it does not get on** (`PairingPace`): each step has a pause and a largest number of tries. After 15 seconds without a step the usual notifications come up and say what is left to do; the reader goes on when a page lets it.
- **Wi-Fi after a restart or an update** (`WifiReminder`): with "Stay activated", the receiver waits 25 seconds for a known network. After that one notification asks for Wi-Fi, once per restart or version, and opens Android's Wi-Fi list. The network starts the activation, and the notification goes away.
- **A pairing that Android dropped** is not renewed in the background: Android's pages would open over whatever the person does at that moment. The notification leads to NewEra, and opening it is enough.

Android 13+ holds an accessibility service of an app from a file back as well, so `RestrictedSettings` leads through "Allow restricted settings" for it too. Google Play Protect may judge an installation more strictly because of the declaration.

Covered by `PairingPageTest` and `InitialSetupStatusPolicyTest`, and by `device_check.py activation --automatic`. The names of the rows were read from Google's own systems of Android 13, 15 and 17; the pages of Samsung, Honor, Xiaomi, Oppo and the others have to be tried on their phones.

## Always automatic (after 0.0.63)

The two switches of the sections above, "Stay activated" and "Read the pairing code automatically", are gone. The owner decided that the automatic activation needs no setting: it is what NewEra does.

- **One agreement.** The first activation shows "NewEra activates itself" with what will happen, the accessibility service that Android asks for, and the permissions. "Allow" is remembered (`DexPrefs.readerAgreed`); a person who chose the automatic way in 0.0.63 is not asked again.
- **The way out** is not a setting but a situation: when the service is still off on the way back from Android's page, the sheet offers "Enter the code by hand". It holds for that activation only (`AutomaticPairing.byHand`, never stored).
- **Permissions with the same connection.** `PhoneGrants.withActivation` runs right after the proof that the connection leads to this phone and before NewEra restarts for the activation. "Automatic activation" (`WRITE_SECURE_SETTINGS`) is always among them, the others only after the agreement. It has 6 seconds and never fails an activation; what is left is offered afterwards. The switch for USB debugging is left out, because some phones end the connection with it.
- **The key does not expire.** `WirelessDebugging.stayActivated` takes away the limit of 7 days and enables the receiver after every activation. It replaces the switch, so there is no way back to the old limit inside NewEra: Developer options → "Disable adb authorization timeout" is Android's own place for it.
- **Wireless debugging that says it is on but does not answer** (seen after a change of the network) is switched off and on once, after 12 seconds without an answer. An unattended attempt may take 60 seconds because of that.
- **Sooner after a restart or an update.** The request for Wi-Fi waits 20 seconds for a known network after a restart and 6 seconds after an update (25 before), with an exact alarm where Android allows it.
- **One more try.** An attempt in the background that failed is made once more when NewEra is opened, and only then is a tap needed.

Covered by `InitialSetupStatusPolicyTest`, `PhonePairingPromptPolicyTest` and `WirelessDebuggingPolicyTest`, and by both ways of `device_check.py activation`.

## Wi-Fi only for an activation (0.0.68)

The owner's rule: the first activation, a restart of the phone and an update of NewEra may ask for Wi-Fi. A drive never does.

What an activation needs to stay alive was read from the sources of Android and then tried on emulators (`without_wifi` in `device_check.py`): it is an instrumentation of NewEra's own process with the rights of the shell. It stays when Wi-Fi goes, when debugging ends and starts anew, and when NewEra is swept out of the recent apps.

- **Android 13 to 16** need nothing more.
- **Android 17** draws the car screen with a display host, a process of debugging itself. Every change of the cable starts debugging anew and ends the host; the activation stays. `VdmHostKeeper` gets the host back after 3, 15 and 60 seconds and after 5 minutes, and waits while a car or an activation is busy. It turns nothing on for that: it uses the local port that the person allowed, or wireless debugging that is on anyway.
- **One question** (`DriveWithoutWifi`), once after an activation on Android 17: may debugging be reached without a network, until the phone restarts? It says what that means for the security of the phone. "Not now" is respected; the row **Settings → Activation → Drive without Wi-Fi** stays. Before, this choice was there, but hidden, and a phone without it said "isn't activated" after each drive.
- **A switch that is not in view.** NewEra asks Android to open Developer options at "Wireless debugging", and a busy Android may open the page somewhere else. In one check on Android 14 it was the very end, where the reader looked further down until it gave up. `RowSearch` now turns round where the page ends, in the list itself and not in the frame that folds the title. The `pairing-search` probe looks for the switch on the real page, from its beginning and from its end.
- **A key that always arrives.** Android answers a code before it has read the public key that is sent with it, and the pairing library ends the connection with that answer. `PairingTunnel` then closed at once, and on a busy phone the key was lost on the way: the code looked accepted, Android had stored nothing and refused every connection. It happened in 2 of some 60 checks (Android 15 and 16), and Android's log showed a key file without NewEra's key. `PairingTunnel.delivered` now waits until Android has read everything and ends its side; `PairingTunnelTest` fails with the old way.
- **A key that Android stores late.** Should it still be refused, NewEra tries for 15 seconds without a word, then asks for a new code, and tries the key of the last one again beside that question: after 20, 30, 45, 65, 90 and 120 seconds.
- **A phone that does not allow it** keeps its network debugging for something else, or listens at a port that it names nowhere, as an emulator does. NewEra changes nothing there and says so once: "Each drive needs Wi-Fi on this phone". From then on no page promises it. Before, the choice went off without a word.
- **The state of the phone** tells the two apart (`PhoneHomeStatusPolicy`). A host that is about to return leaves the page at "Ready to connect". Without a way to debugging it says that the car screen needs Wi-Fi, and not that NewEra has to be activated.
- **An activation that failed** is tried again after 45 seconds, 4 and 15 minutes, at the end of a drive and when the cable of the car is plugged in. The person is told with the second failure, and the message goes away when it works.

Covered by `VdmHostKeeperPolicyTest`, `DesktopActivationSetupPolicyTest`, `HealthCheckPolicyTest` and both ways of `device_check.py activation`. On an emulator the check names the port beforehand, because there is no cable and debugging would otherwise listen unnamed: so it shows that NewEra uses a port and gets the car screen back over it. That NewEra opens its own port (`tcpip:38555`) needs a phone, and a real cable with a real car on Android 17 has not been tried.

## Compiled with the activation (0.0.69)

Android runs an app from a file uncompiled until a night in which the phone charges and nobody uses it, and every update begins that anew. When an activation has succeeded, the launcher in the shell asks Android for this work at once: it puts the list of the code that is used often in its place (`baseline-prof.txt`, by AndroidX ProfileInstaller, which has to be 1.4.1 or newer: 1.3.0, the one that the ad libraries bring, does nothing from Android 14 on) and calls `cmd package compile -r bg-dexopt` for NewEra alone. Android does it with low rank, skips it where it is done already, and the running NewEra is not touched; the next start uses it. Nobody waits for it, and no activation fails because of it. `device_check.py activation --automatic` looks at the result after an update and after a restart.

## A search that knows its way (0.0.70)

From the switch of the service to an activated NewEra took 19 seconds in most checks and 44 in one on Android 15. 23 of them passed on Developer options: Android had opened the page just below "Wireless debugging", and the reader looked down to the end first and then came back.

`PairingPage.past` now knows the rows and headings that stand below it, by the names that the settings app itself has for them in the language of the phone. Where one of them is in view and the row is not, `RowSearch` goes back at once. That is believed until the page ends, as a manufacturer may have put the rows in another order; then it looks the whole way both ways, as before. The `pairing-search` probe starts on the real page at its beginning, at its end and just below the row.
