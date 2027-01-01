# NewEra Launcher

NewEra Launcher is a second car screen inside the NewEra app. Choose it on the phone under **Settings → Car screen**. Nothing else needs to be installed, and it is updated together with NewEra.

![Home page with app cards](ui/launcher-home.png)

## What it shows

- **Home:** up to six cards, one app on each. The map is at the top left with the phone below it, where a driver on the left reaches them first. Only cards with an app are shown, and they share the whole page: three apps get three large cards. A small dot marks an app that is open.
- **Bar:** where to go (Home, Back), what to say (the microphone), and the apps (the phone, then the open apps that the page does not show). At the other end stand the cross that closes the open app, and the clock where there is room. This is the only clock.
- **Apps:** every app NewEra can open, on whole rows that fill the page.

Nothing opens by itself when the car connects. The driver sees Home.

**The button at the start changes.** On Home it shows a grid and leads to the apps. Everywhere else it shows a house and leads to Home. Held down, it leads to the apps from anywhere, also from an open app.

**Few buttons that know where they are.**

| Button | On Home | On the page with the apps | In an app |
|---|---|---|---|
| First button | Opens the apps | Goes Home | Goes Home, the app stays open |
| Back | Returns to the app that was left open | The same; ends a search first | One step back in the app |
| Microphone | Opens an app by its name | The same; held down, the keyboard for the search | Writes into the app's search or conversation. “Open …” changes to another app |
| Phone | Only without a phone card | NewEra Phone | NewEra Phone |
| Red cross | Not there | Not there | Closes the app |

A fine line stands between the groups. No button moves: where there is nothing to go back to, the first button takes the place of Back too.

**Closing an app** has a button of its own, only while an app is open. It is red and stands at the other end of the bar, so that a finger that looks for Back or Home cannot end the map. It closes the app and goes Home. Closing is what happens when you swipe an app away from the recent apps of the phone: its page ends and it leaves the bar, but its messages and calls still arrive. The other open apps stay open.

![An open app: Home, Back, microphone, phone, the open apps, and the cross at the other end](ui/launcher-app.png)

**The open apps stay in the bar** in the order in which they were opened, and the one in front is marked. Open the phone, then another app, then all apps: a tap on the phone in the bar goes back to it, normally at the page where it was left. The bar holds eight apps; the one not used for the longest time makes room. Hold an icon to take it off the bar without closing the app. A new connection to the car starts with an empty bar.

**To put an app on Home,** hold it on the page with the apps and choose **Add to Home**. If all six cards are taken, the launcher asks which app it should replace. To take it off, hold it on Home or in the list and choose **Remove from Home**. An app never has two cards.

The map starts with Android's default. The Phone card and the phone button open [NewEra Phone](PROJECTED_PHONE_UI_REVIEW.md#newera-phone), or the phone app of your phone if you chose it under **Settings → Phone calls → Phone app in the car**. To put a different app on the card, choose it on the phone under **Settings → Car screen → Arrange this screen**. The apps that stood in the dock up to 0.0.42 move to Home.

NewEra Phone shows favorites, recent calls, contacts, a keypad and the voicemail, and takes and ends calls whichever phone app you chose. The voice of a call reaches the car over Bluetooth only: tap **Calls in the car** on the home page of NewEra, or **Turn on** on the phone page in the car, and pair the car once with **Phone calls** switched on. See the [review and hardware checks](PROJECTED_PHONE_UI_REVIEW.md).

The car screen has no page for settings. They are on the phone, under **Settings → Car screen → Arrange this screen**: the six cards, the theme (Dark or Night), the 24-hour clock and less motion. The launcher shows no music, no weather and no Android widgets; an app of your choice does that better on a card of its own.

## How it looks

- **Smoked-glass cards on pure black.** A soft reflection and a fine bevel give each card depth. The reflection takes a very light tint from the icon of the app (`IconLight`). The large cards align their icon and title to the leading edge. Short cards put the title beside the icon when there is room.
- **Consistent app icons.** An app that only supplies a bare symbol gets a plate behind it (`UniformIcon`).
- **Cyan identifies selection and focus.** The app in front is marked in the dock, and the keyboard or rotary knob draws a clear outline around its target.
- **A separate glass dock.** The layout reserves space for navigation on narrow displays and includes the clock when it fits.
- **Two themes:** Dark and a dimmer Night setting. Both use Golos Text.

Android Desktop shares the black backdrop, glass panels, typography and search controls. The glass uses static gradients and a translucent tint. Its shaders are rebuilt only when the panel changes size.

The gray design of 0.0.44 and 0.0.45, with lines instead of cards and a light theme, is gone. Who had chosen the light theme gets Dark.

## Voice search

The microphone in the bar writes what the driver says into the open app. Android Desktop has the same button, and the voice button of the car does the same.

![Listening while a map is open](ui/voice-search.png)

**With an app open,** NewEra finds out by itself what the app is waiting for:

| On the screen | What happens with the words |
|---|---|
| A search field, or a browser's address bar | They replace what stands there, and the search starts |
| Only a search button | NewEra taps it, waits for the field and searches |
| A conversation | They are added to the message box. Nothing is sent until the driver taps **Send** in the panel |
| Another text field | They are written there. Of several fields, the one that the driver has tapped |
| A password or a code | Never touched, and never reported to NewEra's window. Up to Android 15 it is known only by the name that the author gave to it |

Navigation apps are asked through Android's own way for places first (`geo:`), and other apps through the search that their author published. If the app shows no place for words, a line says so.

**“Open WhatsApp”** changes to that app also while another one is open, if the words are exactly that. In a conversation they are part of the message.

**On Home and in the app list,** the words are the name of an app, in English or in the language of the phone: “WhatsApp”, “open maps”. If no app has that name, the list shows what matches. To type instead, hold the microphone in the app list.

**What it needs.** The microphone permission (**Settings → Sound → Voice search** on the phone, where the language can be chosen too) and a speech service on the phone, normally Speech Services by Google. Without a speech service, a search button stands in its place in the app list. The microphone is that of the phone, not of the car. Music pauses while NewEra listens, and it does not listen during a call.

**What it reads.** While the driver speaks and right after, NewEra asks Android what the app in front on its own car display shows, and never at another time. The permission for it is only lent for that moment (`DelegatedDesktopInstrumentation.lending`). Only the kind and place of the fields leave the activated process (`FieldFinder`, `ScreenField`), no text.

- **Android 16 and later** describe the screen as they do for assistants: with the hints, the labels and the kind of keyboard of each field (`ShellAssist`).
- **Android 13 to 15** leave the views out of that description. There NewEra reads the list of views that Android writes for `dumpsys activity` (`ShellActivityDump`, `ViewDump`). It has no text, no hint and no kind of keyboard, so a field is known only by the name that the author gave to it. A field with a name that says nothing counts as another text field, and a window that lies above the page is not in the list.

The words go through the clipboard, marked as sensitive. It is cleared ten seconds later, because a slow phone may need that long to hand them over; what was in it before is lost. NewEra stores neither sound nor words. The speech service may use the internet under its own terms.

**Limits.** Apps that protect their picture say nothing about their screen. Some apps built with newer toolkits do not say where their fields are, above all up to Android 15; then only the published search works. Which apps work has to be tested on a phone.

## Opening apps

A tap opens the app on the car screen, without a question. An app that is open on the phone continues in the car, like in Android Desktop. The launcher stays in front with “Opening …” until the app has really come. If the first way of starting it does not work, NewEra tries a second one, and only then says that the app could not be opened. An app that ends by itself in its first three seconds is reported too, so an empty window never stays. A tap made while the car screen is still being prepared is kept for a few seconds.

**Which apps are listed.** Every icon that Android lists at this moment. The state in an app's manifest is not used: an app that lets people choose its icon ships the other icons switched off there. The name of the entry may hold any letter that Android allows, also a hyphen or a digit at the start of a part (`EmbeddedDisplayPolicy`).

**An icon may only lead on to another app.** A web app opens the browser, an assistant opens the search app. Android then lists that other app on the car screen and not the one that was tapped. NewEra compares what is in front before and after the tap (`AppHandover`), so such an app counts as open, and Back inside it does not lead Home.

**What cannot be opened.** Some apps refuse a second screen or need the phone itself. Films and banking apps often protect their picture, and Android then shows a black page on any screen that is not the phone's. NewEra cannot and does not change that. If an app does not open, the log in **Settings → Help** says why (`APP NOT OPENED`); apps that open are not written down.

When the open app ends by itself, for example with Back on its first page, the launcher is in front again and the app leaves the bar (`CAP_APP_STATUS` of the desktop panel SDK). The host tells only that the app area is empty, not which app is in it. So if Back on the first page of one app uncovers another, the mark stays with the app opened last until the next tap.

The cross uses `CAP_CLOSE_APP`. NewEra ends the task in front on the launcher's own display, together with other tasks of the same app there, with Android's `removeTask`. It never touches the screen of the phone, another display or another user, and it closes nothing if it cannot read every open task (`AppClosePolicy`). The launcher hears the name of the app only if it opened that app itself. If Android refuses, the app stays in the bar and a line says that it could not be closed.

## Size on the car screen

Head units often have a low density: at 1280 × 720 and 128 DPI, the default of NewEra, 48 dp are only 38 pixels. The launcher draws itself larger there (`InterfaceScale`), up to the limit of 96 dp that the host sets for the dock. The bar is 72 dp high, 64 dp on screens lower than 440 dp. The open app is not affected.

## Data on the phone

The launcher stores which app stands on which card. The open apps are kept in memory only and are forgotten when the car is disconnected or the launcher ends. Nothing is sent: the launcher asks for no permission and makes no connection to the internet. The microphone belongs to NewEra, and the launcher never receives sound. The first start after 0.0.42 deletes what earlier versions stored: the list of the apps opened last, the town for the weather, and the Android widgets.

## English only

The interface is in English. Names of apps are shown in English whatever the language of the phone, as the author of each app wrote them (`EnglishLabels`). An app without an English name keeps the name it has. Android Desktop and the notifications on the car screen use the same names.

## How it is built

- The module `android/launcher`, package `com.newera.launcher`. Names of its resources start with `nl_`.
- It uses the [desktop panel SDK](../sdk/desktop-panel-v1/README.md), like an independent profile. `CAP_VOICE_SEARCH` is announced to it alone. The built-in phone shortcut also sends a private, package-scoped request to the host's Android Desktop activity. `DesktopComponents` names the Activity by its class. It is not exported, so no other app can open it or take its place, and it needs no certificate confirmation.
- Its Activity runs in the process `:launcher`. A fault there does not end the connection to the car. Its settings on the phone (`dex/LauncherSettingsActivity` in the app module) run in that process too, because both write one settings file.
- It has a task of its own, so opening NewEra on the phone does not move the car screen.

## Not included yet

Two apps side by side, the bar on another edge and the app list beside an open app exist in the launcher, but NewEra does not offer the window layouts they need. The launcher hides those controls.

## Origin

The code comes from [DriveBridge Launcher](https://github.com/hp8crn9vmd-code/DriveBridge-Launcher) 0.2.4 by hp8crn9vmd-code and contributors, under the GNU GPL v3.0. It was written against the public HeadSwap Desktop profile API and contains no code or resources of DriveDeck. Its own updater, its settings screen for the phone, the setup checklist and the location permission were removed.
