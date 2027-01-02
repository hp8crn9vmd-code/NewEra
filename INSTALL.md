# Installing and activating NewEra

Get a signed NewEra APK from this repository's [Releases](https://github.com/hp8crn9vmd-code/NewEra/releases) or the **NewEra-release-apk** artifact of a [CI run](https://github.com/hp8crn9vmd-code/NewEra/actions/workflows/ci.yml).

Builds with Android package `com.newera.app` install alongside 0.0.27 and earlier builds that use `com.headswap.desk`. Complete setup in the new app. Settings and activation state are stored per installation. Activate access again after an update to the same package.

Android 13 or newer is required. **Wi-Fi** activation needs a Wi-Fi network for a short time. **From computer** activation uses USB debugging. To connect to the head unit, use a USB cable, or Wi-Fi if your head unit supports a wireless connection.

## 1. Install the apps

1. Install the NewEra APK on your phone. If Android asks, allow installs from the browser or file manager you opened the file with.
2. On a fresh install, NewEra opens the setup: **Car screen → Activation**. Choose **Android Desktop** or **NewEra Launcher** as the car screen. Both are part of NewEra; nothing else needs to be installed.
3. In the second step, choose **Wi-Fi**, **Shizuku** or **From computer** and follow the instructions for that method. For Wi-Fi, tap **Activate**. NewEra can use notifications to guide you through Android's settings.
4. After a first activation over Wi-Fi, NewEra lists what else it can use and why. **Allow all** grants it with one tap, including USB debugging; with **Not now** everything stays under **Settings → Permissions**. With Shizuku or a computer, tap **Finish setup** once NewEra is active.

**Later** closes the setup; the home screen then offers **Continue setup**. You can run it again from **Settings → Help → Run setup again**. To activate again, use **Settings → Activation**.

Choose where the sound goes under **Settings → Sound**, and whether the phone screen turns off under **Settings → Phone screen**. On a new install, sound goes to the car and the phone screen stays on. Updates keep your previous choice. The **Samsung DeX** car screen is available on compatible Samsung phones and uses Shizuku or a separate built-in ADB pairing.

**If Google Play Protect blocks the installation.** In some regions, Google blocks installs from a browser or file manager when an APK declares a notification listener service. NewEra uses this service for calls and messages on the car screen and for navigation prompts. It also declares an accessibility service, “NewEra automatic pairing”, which reads the pairing code during an activation (see below). It is off until you turn it on, sees only Android's settings, and NewEra works without it. If you see a warning about financial fraud risk, keep Play Protect on and send the developer the APK version and the exact warning text. [Google's explanation](https://developers.google.com/android/play-protect/warning-dev-guidance#app-blocked-to-protect-your-device)



## 2. Activate the app

On first launch, choose **Wi-Fi**, **Shizuku** or **From computer** right on the second page of the setup. Later, activation is available under **Settings → Activation**. While NewEra is not active, the button on the home screen is **Activate** instead of **Connect**.

### Wi-Fi (no computer needed)

NewEra activates itself. Tap **Activate**, read what **NewEra activates itself** says and tap **Allow**. The same answer covers the permissions in the list below. What is left to you:

1. Turn on **NewEra automatic pairing** on Android's Accessibility page; NewEra opens it. If Android answers “Restricted setting”, NewEra leads you through **App info → ⋮ → Allow restricted settings** first. This is needed once, before the first activation.
2. Connect to Wi-Fi. Any network will do, also one without internet.
3. Enter your screen lock if Android asks for it, and allow wireless debugging on this network. Tick **Always allow on this network** so that Android does not ask again.

NewEra does the rest in Android's settings: Developer options, **Wireless debugging**, the window with the code, the code itself and the permissions you agreed to. Leave the phone alone meanwhile. If a page of your phone looks different and NewEra does not get on, its notification tells you the step that is left. After the pairing the accessibility service is off again.

**If your phone does not let you turn the service on,** go back to NewEra and choose **Enter the code by hand**. That holds for this activation:

1. Connect the phone to Wi-Fi, choose **Wi-Fi** in NewEra and tap **Activate**. On Android 17 allow local network access. Allow notifications for guided code entry, or choose **Enter in app** to use split screen.
2. **Developer options** (only if Android still hides them): NewEra opens **About phone**. Tap **Build number** 7 times and enter the screen lock. NewEra comes back by itself and goes on. Some phones keep the row under **Software information** (Samsung) or **Version** (Oppo, Realme, OnePlus), or call it **OS version** (Xiaomi); NewEra names the right one.
3. **Wireless debugging:** NewEra opens the page at this switch. Turn it on and allow the network.
4. **The code:** tap the words **Wireless debugging**, then **Pair device with pairing code**. As soon as the window with the code is open, a notification of NewEra comes up: type the 6 digits there, or in the app itself using split screen. Keep the window open until then.
5. NewEra activates, comes back and has the permissions you agreed to. With a saved pairing, a new code is usually not needed. If Android no longer accepts the key, NewEra asks for a new code within the same attempt. Until the launch is handed to Android, you can stop the attempt with **Cancel activation**, even with notifications turned off.

**How often does it need Wi-Fi?** At the first activation, after a restart of the phone and after an update of NewEra. Not for a drive: with Wi-Fi off, with the cable plugged in and pulled out, and with NewEra swept out of the recent apps, the activation stays.

On Android 17 that needs your consent. There the car screen has to be started again after each drive, and only Android's debugging can do it. NewEra therefore asks once after the activation: **Drive without Wi-Fi**. With **Allow** it turns on network debugging until the phone restarts, and even an update then needs no Wi-Fi. With **Not now** each drive needs Wi-Fi for a moment. You can change your mind under **Settings → Activation → Drive without Wi-Fi**.

If the main debugging port doesn't respond, that doesn't mean the pairing is lost. Keep Wi-Fi and **Wireless debugging** on: NewEra keeps looking for the current address and port using the saved key. A new code is optional; enter one only if you opened a new pairing dialog in Android. Don't remove the saved pairing because of a single connection error.

The Activation page shows when desktop permissions are granted, when NewEra is ready to connect, and when the car is connected. It also shows whether the car screen can be restored for the next connection.

While permissions are valid, a lost display service is restored automatically over an available debugging transport, without granting permissions again. If Android has turned that transport off, make debugging available and use **Check desktop**. NewEra can reuse the saved pairing.

On Android 17, **Drive without Wi-Fi** uses standard network ADB debugging. Access is limited to trusted keys, but the connection is not protected by TLS and the port may be reachable on the connected network. Once setup is confirmed, USB CarLife can restore the display without an external Wi-Fi network while app access and this debugging mode remain active. The mode stays on until normal debugging is restored or the phone reboots. It is not a permanent permission and not a fully offline activation method. The setting is chosen based on Android's capabilities, not the phone brand. It does not disable the phone lock, USB protection or battery saving.

To end access, stop CarLife and use **End access** on the activation screen. NewEra automatically restores normal debugging only for its own confirmed network mode, from the same phone boot and the same debugging process. A mode set up by someone else, or one it can't identify, is never turned off automatically. After the debugging service restarts, ownership confirmation may be lost, so don't assume that closing the app closed the port. Automatic cleanup is not guaranteed if the app is force-stopped.

There is no longer a permanent button for restoring normal ADB. It appears on the activation screen only when setup is unfinished or needs reverting, as **Debugging was not closed properly → Fix it**. Stop CarLife, tap **Fix it** and read the **Restore normal ADB mode?** confirmation. **Restore normal mode** closes the additional network mode and may interrupt debugging from a computer and other apps. Android's own **Wireless debugging** setting, which uses TLS, is kept. This reverts to normal mode; it does not continue activation. Wait for the result, then activate NewEra again if needed.

If debugging is unavailable, use an authorized computer and run `adb -d usb` (PowerShell: `.\adb.exe -d usb`), or restart the phone. If restoring failed, don't assume the additional port is closed.

After a phone reboot, an update or a force stop of NewEra, the app needs a new activation. After a restart or an update it does that itself: it turns on Wireless debugging and uses the saved pairing, without a new code. There is nothing to switch on for it. The phone has to be on Wi-Fi for that. If it is not, a notification asks you to connect, and NewEra goes on by itself as soon as there is a network. If Android has dropped the saved pairing, open NewEra: it gets a new code itself. To add audio or panel permissions that weren't granted before, end the current access and activate again with the options you want. Simply reconnecting USB does not end the app's access.

### Shizuku

Choose **Shizuku**, open it with the button in the instructions and start the service. Allow NewEra to use Shizuku. Access lasts while the service is running; after a reboot, start it again. Restarting the Shizuku process is handled by Shizuku itself, not by NewEra's Wi-Fi activation mode.

### From computer

Choose **From computer**: the app shows commands that match the audio and display options you selected. Wi-Fi and computer activation grant the same type of NewEra permissions, so switching between these two instructions does not end access. Commands for Windows and macOS are listed below.

The `HEADSWAP_READY` response confirms that permissions were granted and that the current desktop service is ready. It does not promise that this service can restore itself after stopping on Android 17. Restoration without a computer requires NewEra's own saved pairing and an available debugging transport. Working without an external Wi-Fi network also requires the prepared network ADB mode. Do the initial setup with the **Wi-Fi** method and allow **Drive without Wi-Fi**. Authorizing ADB for a computer does not replace the app's own pairing, and the computer's key is not copied into it.

## 3. Connect your car

Unlock the phone, open **Baidu CarLife** or **CarLink** on the head unit and connect the cable. NewEra recognises by itself which one it is. On the first connection, confirm NewEra's access to the USB accessory on the phone. A CarLink head unit shows a PIN: enter it on the phone once. Tap **Connect**, or turn on **Settings → Connection → Connect automatically**. When the desktop appears, open an app by tapping it on the head unit.

On **Android Desktop**, the dock is on the left and the desktop is empty. The last button of the dock shows all apps. Press and hold an app there and drag it onto the desktop, which has room for six, or onto the dock. You can also hold it, release it in place and choose **Add to desktop** or **Add to dock**. Apps on the desktop change places the same way. To remove it, hold it in the dock and choose **Remove from dock**. The app itself stays on the phone and returns to the grid. While an app is open, free places in the dock show up to three suggested apps. Your choices are kept when USB disconnects and when NewEra restarts.

**Back** goes one step back in the open app. The **red cross** closes the app. **Home** shows the desktop and leaves the app open; Back then returns to it. [NewEra Launcher](docs/NEWERA_LAUNCHER.md) has the same buttons in a bar at the bottom, with the open apps after them. Its Home page is arranged like the one of your phone: hold an app, there or in the app list, and drag it to the place you want.

**Calls.** Open the phone app of your phone on the car screen; it works there like every other app. CarLife and CarLink carry no calls, so the car needs Bluetooth as well. Where the head unit says who it is, NewEra begins the pairing itself and you compare the number on both screens once; then it connects the car by itself. **Calls in the car** on the home page of NewEra shows how it stands and has a button for the next step. An incoming call appears on a card above the map, with **Answer** and **Decline**, also one from Messenger or WhatsApp. NewEra reads no contacts and no list of calls.

The **microphone** writes what you say into the open app: into its search, or into the message box of a conversation. Say or tap **Send** to send it. It also understands “open Waze”, “open YouTube and play Fairuz”, “next song” or “take me to the airport”. “Call Ahmed” finds Ahmed in your phone app, and you tap to call. Allow it on the phone under **Settings → Sound → Voice search**. See [Voice search](docs/NEWERA_LAUNCHER.md#voice-search).

After a normal cable disconnect, the app keeps its access. On Android 17, NewEra gets the separate display service back by itself, over **Drive without Wi-Fi** or, if you did not allow that, over regular wireless debugging. After a phone reboot, an update or a force stop of NewEra, activate access again. A code is only needed if the previous pairing was lost.

## Activating from a computer over USB

For Android Desktop, you can activate access from a computer. Install the apps from step 1, turn on **USB debugging** on the phone, connect it to the computer and confirm that you trust it. Extract Android SDK Platform-Tools and open a terminal inside the `platform-tools` folder. [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools)

Under **Settings → Activation**, the **From computer** item shows commands that match your selected options. The commands below include audio output and panel control. On Windows, use **PowerShell**. The first command should list the phone with the status `device`.

```powershell
.\adb.exe devices -l
.\adb.exe -d shell 'CLASSPATH=$(pm path com.newera.app | cut -d: -f2 | head -n 1) app_process / com.headswap.desk.dex.ManualAccessLauncher --audio --screen'
```

In a macOS or Linux terminal, keep the single quotes.

```sh
./adb devices -l
./adb -d shell 'CLASSPATH=$(pm path com.newera.app | cut -d: -f2 | head -n 1) app_process / com.headswap.desk.dex.ManualAccessLauncher --audio --screen'
```

`--audio` allows sending playback audio to CarLife. `--screen` allows panel control and reading the screen timeout for the timer. Remove the option for any feature you turned off in the app. Without either option, the command grants basic access to the desktop and player control. On success, the terminal prints `HEADSWAP_READY`.

## Testing with an emulator on a Mac

**HeadSwap Private HU** limits each test session to 180 seconds by default. When the timer fires, the receiver sends `PAUSE_MEDIA` and `VIDEO_PAUSE` and then closes the connection, even if video and touch are working. For a ten-minute test, start Private HU with `--session-seconds 600`. For longer tests, use **CarLife HeadUnit Emulator**.

If the connection drops earlier and the log shows a USB read or write error, check that the cable supports data and try another USB port. The Private HU timer only explains the normal end of its own test session.

## Drive Reserve

A connection needs time in the **Drive Reserve**. The dial on the home page shows how much is left; a tap on it opens the rules. Tap **Recharge Reserve +6H**, allow ads once and watch a video while parked. You can have up to 30 hours. Without the internet or a video, NewEra lends 2 hours when less than 2 are left; the next video then adds 4 hours instead of 6. Before that video there are no more than 2 in 24 hours. Ads can be turned off under **Settings → Drive Reserve**; the hours you have stay.

## Settings and updates

The home screen has two cards: the Drive Reserve with the hours that are left, and the connection with one button. Everything that is chosen once is under the gear, also how to connect (**Settings → Connection**) and the car screen (**Settings → Car screen**). A tap on the state of the connection leads to its settings. A dot on the gear says that something is still missing there. Each row of the settings says how it is set now.

| Page | Settings |
|---|---|
| **Activation** | The steps as they stand, the method, ending the access |
| **Permissions** | What NewEra needs, and what some features need. A green check means that access is granted. **Allow everything** grants what is missing in one go once NewEra is activated over Wi-Fi |
| **Picture** | Resolution, interface size, video quality, a size for each app |
| **Sound** | Playing in the car, resuming music, sound and picture in sync, the equalizer |
| **Calls and Bluetooth** | Who takes the calls of the phone, Bluetooth, the pause of the sound during a call |
| **Phone screen** | What the car screen does when the phone is locked; whether, how and when the phone turns off while connected |
| **Instrument cluster** | What the car shows right now, a sample turn, navigation prompts and street names |
| **Updates** | The installed version, what's new, checking and installing |
| **Help** | A check that finds what is wrong and leads to the fix, common questions, sending the log, running the setup again |

Saved settings are never reset. A choice that depends on a switch appears when the switch is on, and keeps its value while it is off. The button for the next step is bright, and there is only one on a page. **Disconnect** is red.

NewEra installs over the previous version. After an update NewEra activates itself again: it needs Wi-Fi, and asks for it if there is none. If the pairing was kept, you won't need to enter a code again. NewEra checks for its own updates when it opens. **Settings → Updates** shows what a new version brings, how far the download is, and when NewEra last looked for one. Each APK is verified before Android installs it.

- **Phone screen.** Turn on **Turn off while connected**, then choose **How**. **Turn off screen** cuts power to the panel while CarLife is active. **Dim screen** shows a black page at minimum brightness. With the permission to display over other apps it covers every app; without it, keep NewEra open on the phone. It goes away for a call. Double-tap to bring the picture back. **When** offers fixed times, the system timeout and **Only by hand**, which leaves the button on the home screen.
- **If panel control is unavailable.** The desktop keeps working without the timer. When activating from a computer, the line `HEADSWAP_PANEL_UNAVAILABLE` appears before `HEADSWAP_READY`.
- **Sound.** Turn on **Settings → Sound → Play in the car** before activating, and select **CarLife** as the source on the head unit. Music, navigation prompts, videos and games play in the car. Calls use Bluetooth, or stay on the phone.
- **Diagnostics.** To contact support, open **Settings → Help → Send log** and send the ZIP report. New logs are named `HeadSwapDesk-YYYYMMDD-HHMMSS.log` and include the activation result. If an app did not open on the car screen, the log also holds its name and the reason. Older `headswap-*.log` files are also available.
- To migrate from versions before 0.2.10, end access in the old app, install the new package, set it up, and disable the old copy once everything works.

**The car screen and the lock of the phone.** Lock the phone or let its screen time out: the car goes on. On most phones the car screen has a display of its own that knows no lock. Some phones darken both screens together. NewEra sees that in the picture itself, brings it back and keeps the phone awake behind a black page while the car is connected; a double tap or the power button shows the phone again. **Settings → Phone screen** says which kind yours is. On a phone that also covers the car screen with its lock screen, the page of NewEra goes on, but other apps there wait until you unlock a phone that you locked with a PIN yourself. Android's **Extend Unlock** with the Bluetooth of your car avoids that.

**HONOR ABR-LX1.** On this model, cutting panel power may also blank the head unit screen. **Dim screen** is selected by default. If you explicitly choose either method, your choice is kept. On any phone, NewEra changes to **Dim screen** when it sees that switching the screen off took the picture away from the car.

## Map scaling

The selected DPI applies to the head unit's virtual desktop. The phone's main display keeps its system scaling for the whole session.

On first launch, NewEra uses the size the car asks for, the interface size **Automatic** and the video quality **Balanced** (up to 8 Mbps). The frame rate adapts by itself. Updates keep your choices. This applies to Android Desktop, components and DeX via Shizuku. The DeX fallback over built-in ADB keeps the legacy video mode, and its quality setting is unavailable.

**Everything larger or smaller.** Open **Settings → Picture → Interface size** and choose **Smaller**, **Larger** or **Largest**. **Automatic** follows the car screen. The value applies on the next connection and affects the car screen only.

**One app larger or smaller.** Open **Settings → Picture → App scaling**, tap **Add app** and choose a size for it. The cross next to an app takes it off the list. A change reaches a running session the next time the app opens. **Finer symbols** is for maps that draw their signs too large: they become smaller and sharper, while buttons keep their size.

## Keyboard and instrument cluster

**Typing on the head unit.** Tap a search field. The phone's standard keyboard appears in that window, even if NewEra has turned off the phone's panel. Press Back on the head unit once to hide the keyboard and stay in the search field. Typing and the Back button don't need accessibility services. After updating the APK, activate NewEra access again. On the next connection to the head unit, NewEra sends the keyboard to the display where the input field is open. Disconnecting from the computer does not require reactivation.

**Now playing.** Start a player that publishes the title and artist through Android. With Wi-Fi or computer activation, the data and any available cover art come from the active media session. In Shizuku mode, reading the media session may require NewEra's notification access. With Wi-Fi or computer activation, when a working connection is lost, the app pauses the current local player if it is the only playing media session and Android routes media commands to it. Automatic resume once the desktop and audio are ready is controlled by a separate switch in the audio settings.

**Next maneuver.** Turn on **Settings → Instrument cluster → Navigation prompts** and grant notification access. Then connect the car over USB and start guidance in Google Maps, Waze, Yandex Navigator or another app that shows the next turn in its notification. The top of the page says what the car shows right now and what is missing. **Show a sample turn** sends a right turn to the car for a few seconds. If you reconnect the cable during a route, NewEra sends the arrow and distance again. Only cars that ask for directions show them. Yandex has been verified with a Samsung phone and a USB emulator. Reading Google Maps and Waze has been tested only with drawn arrows and example texts, not with the apps themselves, and display in a real car still needs manual testing. On Android 16 and newer, NewEra can read the maneuver directly from the visible navigation window in Android Desktop. For background guidance and on older Android versions, navigation notifications are used. [Yandex Navigator background prompts](https://yandex.ru/support/navigator/ru/route-hints)

**Street name.** Turn on **Settings → Instrument cluster → Street names**. The street of the next maneuver is sent when the source provides it. A missing street name does not turn off the arrow. The car chooses the font and layout.

**If audio is ahead of the video.** Select CarLife as the source on the head unit. By default, NewEra syncs the streams automatically. If, while playing a test clip, you hear a clap before you see it, open **Settings → Sound → Sound and picture in sync**. Enter the measured difference, for example 1000 ms for one second. The offset is saved for the model and connection type shown in the dialog; 0 returns to automatic mode. Bluetooth audio does not pass through this adjustment.

## More about single features

- **Connection type.** **Settings → Connection → Connect with** offers **Automatic**, **USB** and **Wi-Fi**. Automatic, the default, prefers a connected USB cable and otherwise uses the configured wireless head unit. Without one, it uses only the cable. To set up Wi-Fi, choose Wi-Fi and open **Wireless head unit**. If your car appears under **Found nearby**, tap it and enter the PIN shown on the car screen. That is needed once; afterwards NewEra finds this car by itself. On a BYD with DiLink, [choose CarLink in the phone connection of the car](docs/CARLINK.md#byd-dilink). For CarLife, select your car from the paired Bluetooth devices. Grant the permissions Android asks for. A USB-only head unit does not become wireless by changing this setting. Activation over wireless debugging and the wireless connection to the car are separate.
- **Video bitrate.** Under **Settings → Picture → Video quality**, choose **Smooth**, **Balanced** or **Best**. In Android Desktop, components and DeX via Shizuku, the frame rate adapts automatically to the head unit's request, the send queue and device temperature. This setting is unavailable for the DeX fallback over built-in ADB. Resolution and DPI are chosen separately. Each list ends with a choice for your own value, which is checked against the allowed range.
- **Music.** With Wi-Fi or computer activation, a switch automatically resumes the selected paused local media session once the connection is ready. Open the player and start a track first: a player is never cold-started without a session. Auto-resume isn't available with Shizuku activation yet. If the connection of an activated NewEra drops, playback is paused. Available bitmap cover art is sent together with the title; whether it's shown depends on the instrument cluster.
- **Calls and notifications.** They appear at the top of the car screen. A tap on the clock, or a pull from the upper edge, brings them back; swipe up or down for the next one. **Settings → Calls and notifications** has the switches.
- **Head unit buttons.** A single Back closes the keyboard or goes back inside the app. Two quick presses return to the selected desktop. In Android Desktop's own catalog, the rotary knob moves through apps and buttons in order, shows a focus frame and scrolls the list; OK opens the selected item. In third-party apps, standard directions and OK are used, and the app must support DPAD.
- **Voice button.** The voice button of the car starts the same voice search as the microphone on the car screen. It uses the microphone of the phone, or that of the car if the head unit lends it: **Settings → Sound → Microphone**.
- **Lock screen.** After connecting, NewEra shows whether the firmware keeps the head unit display independent from the phone's lock screen. On Android 17, a separate virtual device is created for Android Desktop and components; this has been tested with a PIN lock and on Samsung with the side button. Android 13–16 use an independent display group check. If isolation isn't available, the app does not present a regular panel power-off as an independent lock. The phone's password stays in place. Samsung DeX remains a separate mode.

[What changed in each version](CHANGELOG.md) · [All documents](docs/README.md)
