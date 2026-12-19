# Installing and activating NewEra

The current NewEra release is **0.0.3 (code 59)**, based on HeadSwap Desktop 0.6.13. Get `NewEra-0.0.3.apk` from this repository's [Releases](https://github.com/hp8crn9vmd-code/NewEra/releases) or from the **NewEra-apk** artifact of the latest [CI run](https://github.com/hp8crn9vmd-code/NewEra/actions/workflows/ci.yml). The adapted DriveDeck, `DriveDeck-HeadSwap-0.6.9-code334.apk`, is published in the same NewEra release, signed with the NewEra key. DriveDeck only works with a host app that has the same signature, so the copy from the HeadSwap Desktop release does not work with NewEra: uninstall it first, then install the NewEra copy from the release or from **NewEra components**. Installing over a previous version keeps your settings. Activate access again after every update. [What changed since 0.6.3](docs/CHANGES-0.6.13.md).

Android 13 or newer is required. **Wi-Fi** activation needs a Wi-Fi network for a short time. **From computer** activation uses USB debugging. To connect to the head unit, use USB CarLife, or wireless CarLife if your head unit supports it.

## 1. Install the apps

1. Install the NewEra APK on your phone. If Android asks, allow installs from the browser or file manager you opened the file with.
2. On a fresh install, NewEra opens the setup wizard: **Components → Permissions → Activation**. The default desktop is **DriveDeck**. In the first step, open **NewEra components** and install the adapted `DriveDeck-HeadSwap-0.6.9-code334.apk` using **Install from file…** on the DriveDeck card. The regular DriveDeck does not replace this build. If you don't need an extra APK, tap **Choose desktop → Android Desktop**, which is built in. Updates keep your previously selected profile.
3. In the second step, the permissions of both apps are listed separately. **NewEra notifications** let you enter the pairing code right from the phone's notification shade. To show the track title and cover art, tap **DriveDeck access to music data** and grant notification access to DriveDeck specifically. Location, contacts and Bluetooth are only needed for the matching features. USB and Wi-Fi debugging are listed here too, with explanations.
4. In the third step, choose **Wi-Fi**, **Shizuku** or **From computer** and follow the instructions for that method. For Wi-Fi, tap **Activate** (or **Reactivate** if access is already granted). When the desktop is ready, tap **Finish setup** on the same screen.

You can run the wizard again from **Settings → Maintenance → Run initial setup again**. For a regular reactivation, use **Settings → Activation**. DriveDeck permissions are also available under **Settings → NewEra components → Install and update components → DriveDeck permissions**.

DriveDeck gets the title, artist and cover art from the player's media session. Android grants access to it through DriveDeck's notification service, and the player itself must publish this data. Access to photos, files or accessibility is not needed for the cover art. Showing cover art in DriveDeck and sending it from NewEra to the instrument cluster are separate features.

Choose audio output and panel control under **Settings → Audio** and **Settings → Phone screen control**. On a new install, audio is on and display control is off. Updates keep your previous choice. The **Samsung DeX** profile is available on compatible Samsung phones and uses Shizuku or a separate built-in ADB pairing. CarBridge is installed separately, signed by its author, and selected as a profile on the home screen.

**If Google Play Protect blocks the installation.** In some regions, Google blocks installs from a browser or file manager when an APK declares a notification listener service. NewEra uses this service for navigation prompts. The accessibility service was removed in 0.3.4. If you see a warning about financial fraud risk, keep Play Protect on and send the developer the APK version and the exact warning text. [Google's explanation](https://developers.google.com/android/play-protect/warning-dev-guidance#app-blocked-to-protect-your-device)

If you build DriveDeck yourself, use the exact original APK named in the patch kit's README. The build commands are listed there as well. NewEra and the adapted DriveDeck must be signed with the same key. The adapted **DriveDeck 0.6.9 code334** is based on the [official 0.6.9 code331](https://github.com/RotkivKiv/DriveDeck-Updates/releases/tag/stable-code331). CarBridge keeps its author's own signature.

The current adapted DriveDeck **0.6.9 code334** is available in the release above and in **NewEra components**. The original DriveDeck's built-in updater is not used.

## 2. Activate the app

On first launch, choose **Wi-Fi**, **Shizuku** or **From computer** right on the third page of the wizard. Once access is granted, tap **Finish setup**. Later, activation is available under **Settings → Activation**. Until access is granted, an **Activate** button also appears on the home screen.

### Wi-Fi (no computer needed)

1. Connect the phone to Wi-Fi. In Android settings, turn on **Developer options → Wireless debugging**.
2. In NewEra, choose **Wi-Fi** and tap **Activate**. If permissions were already granted, the button is called **Reactivate**. On Android 17, allow local network access if Android asks.
3. On Android 17, the first time you enable automatic restoration, a separate explanation of network debugging appears. Tap **Allow and activate** to prepare restoration together with activation. **Cancel** neither enables this mode nor starts activation. Once you have agreed, the dialog is not shown again.
4. For the first pairing, open **Pair device with pairing code** in wireless debugging. Keep that dialog open and enter the six digits **in the NewEra notification** or **in the app itself** using split screen. The input field is available right away, without waiting for port discovery. It's a single attempt, so one entry is enough. If notifications are blocked, you can continue with entry in the app.
5. Wait for the ready confirmation. On first launch, return to the wizard and tap **Finish setup**. When reactivating, tap **To home screen**. With a saved pairing, a new code is usually not needed. If Android no longer accepts the key, NewEra asks for a new code within the same attempt. Until the launch is handed to Android, you can stop the attempt with **Cancel activation**, even with notifications turned off.

If the main debugging port doesn't respond, that doesn't mean the pairing is lost. Keep Wi-Fi and **Wireless debugging** on: NewEra keeps looking for the current address and port using the saved key. A new code is optional; enter one only if you opened a new pairing dialog in Android. Don't remove the saved pairing because of a single connection error.

The app shows the state of the running desktop and the readiness of restoration for the next connection separately. When the service is restored successfully, the access confirmation is refreshed. To prepare the next connection, the app may suggest reactivating.

While permissions are valid, a lost display service is restored automatically over an available debugging transport, without granting permissions again. If Android has turned that transport off, restoration needs debugging to be available and a new check. Fully ready access does not require new pairing when you tap **Reactivate**.

On Android 17, restoration uses standard network ADB debugging. Access is limited to trusted keys, but the connection is not protected by TLS and the port may be reachable on the connected network. Once setup is confirmed, USB CarLife can restore the display without an external Wi-Fi network while app access and this debugging mode remain active. The mode stays on until normal debugging is restored or the phone reboots. It is not a permanent permission and not a fully offline activation method. The setting is chosen based on Android's capabilities, not the phone brand. It does not disable the phone lock, USB protection or battery saving.

To end access, stop CarLife and use **End access and close NewEra** on the activation screen. NewEra automatically restores normal debugging only for its own confirmed network mode, from the same phone boot and the same debugging process. A mode set up by someone else, or one it can't identify, is never turned off automatically. After the debugging service restarts, ownership confirmation may be lost, so don't assume that closing the app closed the port. Automatic cleanup is not guaranteed if the app is force-stopped.

There is no longer a permanent button for restoring normal ADB. It appears only when setup is unfinished or needs reverting, as **Activation setup not finished → Fix activation setup**. Stop CarLife, open this item and read the **Restore normal ADB mode?** confirmation. **Restore normal mode** closes the additional network mode and may interrupt debugging from a computer and other apps. Android's own **Wireless debugging** setting, which uses TLS, is kept. This reverts to normal mode; it does not continue activation. Wait for the result, then activate NewEra again if needed.

If debugging is unavailable, use an authorized computer and run `adb -d usb` (PowerShell: `.\adb.exe -d usb`), or restart the phone. If restoring failed, don't assume the additional port is closed.

After a phone reboot, an update or a force stop of NewEra, activate the app again. To add audio or panel permissions that weren't granted before, end the current access and activate again with the options you want. Simply reconnecting USB does not end the app's access.

### Shizuku

Choose **Shizuku**, open it with the button in the instructions and start the service. Allow NewEra to use Shizuku. Access lasts while the service is running; after a reboot, start it again. Restarting the Shizuku process is handled by Shizuku itself, not by NewEra's Wi-Fi activation mode.

### From computer

Choose **From computer**: the app shows commands that match the audio and display options you selected. Wi-Fi and computer activation grant the same type of NewEra permissions, so switching between these two instructions does not end access. Commands for Windows and macOS are listed below.

The `HEADSWAP_READY` response confirms that permissions were granted and that the current desktop service is ready. It does not promise that this service can restore itself after stopping on Android 17. Restoration without a computer requires NewEra's own saved pairing and an available debugging transport. Working without an external Wi-Fi network also requires the prepared network ADB mode. Do the initial setup with the **Wi-Fi** method and explicitly confirm automatic restoration. Authorizing ADB for a computer does not replace the app's own pairing, and the computer's key is not copied into it.

## 3. Connect your car

Under the home screen title, NewEra shows its own version and the versions of installed components, for example **Version 0.0.3 · DriveDeck 0.6.9 (334)**. The number in parentheses is the component's build number. The line updates after a component is installed or updated.

Unlock the phone, open **Baidu CarLife** on the head unit and connect the cable. On the first connection, confirm NewEra's access to the USB accessory on the phone. If the session is stopped, tap **Connect**. When the desktop appears, open an app by tapping it on the head unit.

In the **Android Desktop** profile, your app sidebar is on the left. To add an app, press and hold it in the catalog, drag it onto the sidebar and release. You can also hold the card, release it in place and choose **Pin to panel**. To remove a shortcut, hold it on the sidebar and tap the trash can. The app itself stays in the catalog and on the phone. Your choices are kept when USB disconnects and when NewEra restarts.

**Back** returns to the previous screen of the open app, and **Home** opens the head unit's app catalog. The sidebar is only available in the Android Desktop profile.

After a normal cable disconnect, the app keeps its access. On Android 17, restoring the separate display service needs ADB to be available: either regular wireless debugging or the restoration-without-Wi-Fi option described above. After a phone reboot, an update or a force stop of NewEra, activate access again. A code is only needed if the previous pairing was lost.

## Activating from a computer over USB

For Android Desktop and DriveDeck, you can activate access from a computer. Install the apps from step 1, turn on **USB debugging** on the phone, connect it to the computer and confirm that you trust it. Extract Android SDK Platform-Tools and open a terminal inside the `platform-tools` folder. [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools)

Under **Settings → Activation**, the **From computer** item shows commands that match your selected options. The commands below include audio output and panel control. On Windows, use **PowerShell**. The first command should list the phone with the status `device`.

```powershell
.\adb.exe devices -l
.\adb.exe -d shell 'CLASSPATH=$(pm path com.headswap.desk | cut -d: -f2 | head -n 1) app_process / com.headswap.desk.dex.ManualAccessLauncher --audio --screen'
```

In a macOS or Linux terminal, keep the single quotes.

```sh
./adb devices -l
./adb -d shell 'CLASSPATH=$(pm path com.headswap.desk | cut -d: -f2 | head -n 1) app_process / com.headswap.desk.dex.ManualAccessLauncher --audio --screen'
```

`--audio` allows sending playback audio to CarLife. `--screen` allows panel control and reading the screen timeout for the timer. Remove the option for any feature you turned off in the app. Without either option, the command grants basic access to the desktop and player control. On success, the terminal prints `HEADSWAP_READY`.

## Testing with an emulator on a Mac

**HeadSwap Private HU** limits each test session to 180 seconds by default. When the timer fires, the receiver sends `PAUSE_MEDIA` and `VIDEO_PAUSE` and then closes the connection, even if video and touch are working. For a ten-minute test, start Private HU with `--session-seconds 600`. For longer tests, use **CarLife HeadUnit Emulator**.

If the connection drops earlier and the log shows a USB read or write error, check that the cable supports data and try another USB port. The Private HU timer only explains the normal end of its own test session.

## Settings and updates

Settings are grouped into sections on a single scrolling screen. **Activation** and **App permissions** open as separate pages. On the permissions page, a green check means access is granted and a red cross means it isn't. **Back** returns from permissions to the sections, and then to the home screen.

| Section | Settings |
|---|---|
| **Video settings** | Resolution and custom size, DPI, video bitrate and custom bitrate, DPI correction |
| **Phone screen control** | Who controls the screen while connected, screen-off method and timer |
| **Audio** | Audio output to CarLife and automatic music resume |
| **Notifications on the head unit screen** | The notification shade is temporarily disabled while it is redesigned |
| **Instrument cluster and HUD** | Navigation prompts, app notification settings, music data |
| **App permissions** | Status of Android permissions, USB and Wi-Fi debugging, background operation and component installation |
| **NewEra components** | Install and update: the DriveDeck and CarBridge cards are listed one after another |
| **Maintenance** | Run the initial setup again and send the log |

Saved settings are never reset. Options that are unavailable for the current connection stay visible with an explanation. The profile and connection type stay on the home screen. Activation is under **Settings → Activation** and opens separately from the wizard. The **Activate** button appears on the home screen only when there is no access. **Connect** is green; **Disconnect** while the desktop is running and **Stop waiting** before it connects are red.

NewEra installs over the previous version. After updating, open **Settings → Activation → Wi-Fi → Activate**. If the pairing was kept, you won't need to enter a code again. NewEra checks for its own updates under **Settings → NewEra components → Install and update components → Check for NewEra updates**.

**DriveDeck is updated separately.** Stop the DriveDeck session, open **Settings → NewEra components → Install and update components**, tap **Check component versions** on the DriveDeck card and choose the offered version. If Android asks, allow installs from the NewEra source and return to the installer. Installing a file you already downloaded doesn't need internet access. NewEra verifies the package, signature and build number, and for downloads from the catalog, the size and SHA-256 as well. The regular DriveDeck APK from its author's channel won't work here. Don't uninstall the previous version: updating over it lets Android keep its data and settings.

- **Phone screen.** Turn on **Phone screen control**, then open **Screen-off method**. **Turn off screen** cuts power to the panel while CarLife is active. **Dim screen** shows a black NewEra window at minimum brightness; keep NewEra open on the phone for this. Double-tap to bring the picture back. **Turn off after** offers 10 seconds, the system timeout and **No timer**. With the timer off, the manual button still applies the selected method.
- **If panel control is unavailable.** The desktop keeps working without the timer. When activating from a computer, the line `HEADSWAP_PANEL_UNAVAILABLE` appears before `HEADSWAP_READY`.
- **Audio.** Turn on **Send audio over USB (CarLife)** before activating, and select **CarLife** as the source on the head unit. NewEra sends music and navigation prompts. You can keep calls on Bluetooth.
- **Diagnostics.** To contact support, open **Settings → Maintenance → Send log** and send the ZIP report. New logs are named `HeadSwapDesk-YYYYMMDD-HHMMSS.log` and include the activation result. Older `headswap-*.log` files are also available.
- To migrate from versions before 0.2.10, end access in the old app, install the new package, set it up, and disable the old copy once everything works.

**HONOR ABR-LX1.** On this model, cutting panel power may also blank the head unit screen. **Dim screen** is selected by default. If you explicitly choose either method, your choice is kept.

The screen-off method and timer are always visible in the **Phone screen control** section. When control is off, these options can't be changed, and a hint explains how to turn it on. Your selected values are kept.

## Map scaling and DriveDeck buttons

The selected DPI applies to the head unit's virtual desktop. The phone's main display keeps its system scaling for the whole session.

On first launch, the defaults are **1280 × 720, 128 DPI and a maximum bitrate of 8 Mbps**. The frame rate is now dynamic. Updates keep your selected resolution and DPI. The old fixed FPS setting has been replaced by automatic adjustment. This applies to Android Desktop, components and DeX via Shizuku. The DeX fallback over built-in ADB keeps the legacy video mode, and its bitrate setting is unavailable.

To adjust scaling, stop the session and open **Settings → Video settings → Interface size on the head unit** in NewEra. Choose a specific DPI or Auto. The value applies on the next connection and affects the head unit display only. Auto takes the picture height into account.

Open **Settings → Video settings → Fix app DPI**. Yandex Maps and Yandex Navigator are already in the list. Tap **Add app**, find it by name or package and select it. The remove button next to a row takes the app off the list. The switch on this screen pauses correction while keeping the list. Changes apply the next time Android Desktop or DriveDeck connects.

For the selected apps, NewEra increases the resolution and DPI of the internal buffer by the same factor, then renders the image at the window's original size. Elements drawn in fixed pixels become smaller, while buttons sized in dp keep their size. These modifications are included in the bundled DriveDeck. If Maps opened a route in a separate Navigator in the same window, NewEra keeps Navigator when the panel is restored.

To open Android's system Settings on the head unit, choose its icon in DriveDeck's app menu, or the System settings command in the adapted DriveDeck. The Settings screen of the NewEra app on the phone is for NewEra's own options.

To open a single dock shortcut full screen, turn on **Settings → Home screen → Advanced → Single dock apps full screen** in DriveDeck. When a pair of apps is opened, you still get two embedded windows and the regular dock.

Under **DriveDeck → Settings → Dock → Dock behavior**, you can turn on **Back in full-screen apps** and **Home in full-screen apps** separately. Open an app in full-screen mode from DriveDeck. The app fills the screen. A round Home button appears over it in the bottom-left corner and returns to DriveDeck on the head unit. If both buttons are enabled, Back sits above Home and returns to the app's previous screen. Both switches are off by default.

These buttons apply when an app is launched normally from DriveDeck. Links that open a route or a file directly, and system dialogs, are handled by Android as usual. In **Samsung DeX**, the selected DPI applies to the external desktop. The buffer of individual native windows belongs to DeX. Glyph reduction is available in Android Desktop and DriveDeck.

## Keyboard and instrument cluster

**Typing on the head unit.** Tap a search field. The phone's standard keyboard appears in that window, even if NewEra has turned off the phone's panel. Press Back on the head unit once to hide the keyboard and stay in the search field. Typing and the Back button don't need accessibility services. After updating the APK, activate NewEra access again. On the next connection to the head unit, NewEra sends the keyboard to the display where the input field is open. Disconnecting from the computer does not require reactivation.

**Now playing.** Start a player that publishes the title and artist through Android. With Wi-Fi or computer activation, the data and any available cover art come from the active media session. In Shizuku mode, reading the media session may require NewEra's notification access. With Wi-Fi or computer activation, when a working connection is lost, the app pauses the current local player if it is the only playing media session and Android routes media commands to it. Automatic resume once the desktop and audio are ready is controlled by a separate switch in the audio settings.

**Next maneuver.** Before activating NewEra, turn on **Settings → Instrument cluster and HUD → Navigation prompts on the instrument cluster and HUD** and grant notification access. Then activate NewEra, connect a Honda over USB and start guidance in Yandex Navigator or Maps. If you reconnect the cable during a route, NewEra sends the arrow and distance again. The fixed path has been verified with a Samsung phone and a USB emulator; display on a physical Honda still needs manual testing. On Android 16 and newer, NewEra can read the maneuver directly from the visible navigation window in Android Desktop or DriveDeck. For background guidance and on older Android versions, navigation notifications are used. [Yandex Navigator background prompts](https://yandex.ru/support/navigator/ru/route-hints)

**Street name.** Turn on **Settings → Instrument cluster and HUD → Show street name prompts**. The street of the next maneuver is sent when the source provides it. A missing street name does not turn off the arrow. The car chooses the font and layout.

**If audio is ahead of the video.** Select CarLife as the source on the head unit. By default, NewEra syncs the streams automatically. If, while playing a test clip, you hear a clap before you see it, open **Settings → Audio → Audio sync**. Enter the measured difference, for example 1000 ms for one second. The offset is saved for the model and connection type shown in the dialog; 0 returns to automatic mode. Bluetooth audio does not pass through this adjustment.

## Features in 0.6.13

- **Connection type.** On the home screen, the sections are ordered **Connection → Profile → Connection type**. The options are **USB**, **Wi-Fi** and **Automatic**. Automatic prefers a connected USB cable and otherwise uses the configured wireless head unit. To set up Wi-Fi, choose Wi-Fi and open the wireless head unit setup. Select your car from the paired Bluetooth devices and grant the permissions Android asks for. Follow the hint for the matching CarLife mode. A USB-only head unit does not become wireless by changing this setting. Activation over wireless debugging and wireless CarLife are separate connections.
- **Video bitrate.** In settings, choose the maximum bitrate in Mbps. In Android Desktop, components and DeX via Shizuku, the frame rate adapts automatically to the head unit's request, the send queue and device temperature. This setting is unavailable for the DeX fallback over built-in ADB. Resolution and DPI are chosen separately. Bitrate has a **Custom bitrate…** option, and resolution has **Custom resolution** with validation of allowed values.
- **Music.** With Wi-Fi or computer activation, a switch automatically resumes the selected paused local media session once the connection is ready. Open the player and start a track first: a player is never cold-started without a session. Auto-resume isn't available with Shizuku activation yet. If the connection of an activated NewEra drops, playback is paused. Available bitmap cover art is sent together with the title; whether it's shown depends on the instrument cluster.
- **Notification shade.** Temporarily disabled while its interface is redesigned. This does not affect pairing-code entry in the phone notification or navigation prompts on the instrument cluster.
- **Head unit buttons.** A single Back closes the keyboard or goes back inside the app. Two quick presses return to the selected desktop. In Android Desktop's own catalog, the rotary knob moves through apps and buttons in order, shows a focus frame and scrolls the list; OK opens the selected item. In third-party apps, standard directions and OK are used, and the app must support DPAD.
- **Voice button.** NewEra looks for the standard voice entry point of the installed Navigator, Maps or "Yandex with Alice" app. If the app doesn't declare one, use the Alice button inside the app. The car's microphone is not passed to third-party apps this way.
- **Lock screen.** After connecting, NewEra shows whether the firmware keeps the head unit display independent from the phone's lock screen. On Android 17, a separate virtual device is created for Android Desktop and components; this has been tested with a PIN lock and on Samsung with the side button. Android 13–16 use an independent display group check. If isolation isn't available, the app does not present a regular panel power-off as an independent lock. The phone's password stays in place. Samsung DeX remains a separate mode.
- **CarBridge.** The component catalog offers a profile from the [author's repository](https://github.com/kukulkanod-source/CarBridge-0.52-HeadSwap-profile/releases/tag/v0.52-headswap.2). Its APK keeps the author's signature. Updates are verified by source, package, version, checksum and certificate.

[Changes in 0.6.13](docs/CHANGES-0.6.13.md) · [0.6.13 test results and sync measurements](docs/TESTING-0.6.13.md)
