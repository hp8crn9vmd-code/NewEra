# NewEra Launcher

NewEra Launcher is a second car screen inside the NewEra app. Choose it on the phone under **Settings → Car screen**. Nothing else needs to be installed, and it is updated together with NewEra.

![Home page with app cards](ui/launcher-home.png)

## What it shows

- **Home:** nine places of the same size, one app on each. The apps stand side by side, without a hole between them, until the driver arranges them: then each one stays where it was put, also beside a free place. Nothing but the apps is on the page. A small dot marks an app that is open.
- **Bar:** where to go (Home, Back, and the red cross that closes the open app), what to say (the microphone), and the apps (the phone, then all open apps, on every page). At the other end stand the **bell** and the clock where there is room. This is the only clock. The bell shows how many notifications wait and shines while there are new ones. A tap shows them, see [Calls and notifications](#calls-and-notifications).
- **Apps:** every app NewEra can open, on whole rows that fill the page.

Nothing opens by itself when the car connects. The driver sees Home.

**The button at the start changes.** On Home it shows a grid and leads to the apps. Everywhere else it shows a house and leads to Home. Held down, it leads to the apps from anywhere, also from an open app.

**Few buttons that know where they are.**

| Button | On Home | On the page with the apps | In an app |
|---|---|---|---|
| First button | Opens the apps | Goes Home | Goes Home, the app stays open |
| Back | Dim: there is nothing to go back to | Goes Home; ends a search first | One step back in the app. On its first page it goes Home, and never to another app |
| Red cross | Dim | Dim | Closes the app |
| Microphone | Opens an app by its name | The same; held down, the keyboard for the search | Writes into the app's search or conversation. “Open …” changes to another app |
| App in the bar | Opens it | Opens it | Opens it |

A fine line stands between the groups. No button ever moves or vanishes: one that has nothing to do is dim. So the hand finds Home, Back and Close without a look.

**Closing an app** has a button of its own beside Back, on the side of the driver. It is red only while an app is open, and it has a plate of its own, so that it is not taken for Back. It closes the app and goes Home. Closing is what happens when you swipe an app away from the recent apps of the phone: its page ends and it leaves the bar, but its messages and calls still arrive. The other open apps stay open.

![An open app: Home, Back, the red cross, microphone, the open apps, and the bell at the other end](ui/launcher-app.png)

**The open apps stay in the bar** in the order in which they were opened, and the one in front is marked. Open the phone, then another app, then all apps: a tap on the phone in the bar goes back to it, normally at the page where it was left. The bar holds eight apps; the one not used for the longest time makes room. Hold an icon to take it off the bar without closing the app. A new connection to the car starts with an empty bar.

**Nothing is hidden behind a menu.** Up to 0.0.71 three dots led to the notifications and to the sizes. The notifications have the bell now, and sizes are changed on the phone: see [Sizes on the car screen](#sizes-on-the-car-screen).

**To put an app on Home,** hold it on the page with the apps. Then either move the finger: Home comes into sight, the free places show, and the app stays where you let go. Or let go at once and choose **Add to Home**: it takes the first free place. If all nine places are taken, the launcher asks which app it should replace.

**To arrange Home,** hold an app and carry it to another place, as on the home screen of Android. If an app stands there already, the two change places. Whoever lets go beside Home has changed nothing. Held without a movement, an app shows **Move to another place**, which also works with the knob of the car, and **Remove from Home**. An app never has two cards. The rules are in `HomeOrder`, the gesture is in `DragLayer`.

Home starts with the map and the phone app of Android and a few useful apps of the phone. The places can also be filled on the phone under **Settings → Car screen → Arrange this screen**. An app that is removed from the phone gives up its place after half a minute, so an update does not cost it.

The phone app of your phone opens in the car like every other app, and stands in the bar only while it is open. The voice of a call reaches the car over Bluetooth only: tap **Calls in the car** on the home page of NewEra, and NewEra pairs or connects your car. See [Calls since 0.0.67](PROJECTED_PHONE_UI_REVIEW.md#calls-since-0067).

The car screen has no page for settings. They are on the phone, under **Settings → Car screen → Arrange this screen**: the nine places, the theme (Dark or Night), the 24-hour clock and less motion. The launcher shows no music, no weather and no Android widgets; an app of your choice does that better on a card of its own.

## How it looks

- **Smoked-glass cards on pure black.** A soft reflection and a fine bevel give each card depth. The icon of the app lights its card: its strongest color falls from the corner of the icon over the glass and the edge, and its second color comes back from the opposite corner (`IconLight`). The light stays dark enough for white text. Gray icons leave the glass neutral.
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
| Only a search button | NewEra taps it, waits for the field and searches. “Search for a café” looks for the café |
| A conversation | They are added to the message box. Nothing is sent until the driver taps **Send** in the panel |
| Another text field | They are written there. Of several fields, the one that the driver has tapped |
| A password or a code | Never touched, and never reported to NewEra's window. Up to Android 15 it is known only by the name that the author gave to it |

**A tap on a text field listens too,** in place of the keyboard, because nobody can type while they drive (`FieldTap`, `CarKeyboard`). NewEra lays its own panel over the keyboard, and the words go into the tapped field and nowhere else:

| The field | What happens |
|---|---|
| A search | The words are written and the search starts |
| A message | The words are written and wait for **Send**. A tap on the microphone adds one more sentence |
| A telephone number, an amount | The spoken digits are written as digits |
| A password or a code | The keyboard, as ever |

**Keyboard** in the panel is one tap away, and so is the app behind it. NewEra does not listen when the keyboard appears without a tap, when it was open already, or during a call, and after a fault of the speech service it leaves the keyboard alone for some minutes. **Settings → Sound → Speak instead of typing** switches it off.

Navigation apps are asked through Android's own way for places first (`geo:`), and other apps through the search that their author published. If the app shows no place for words, a line says so. If Android did not tell what the app shows, the line says that instead, and a tap on the text field helps.

**What NewEra does itself,** in the languages of its drivers, English and Arabic above all (`SpokenCommand`):

| Words | What happens |
|---|---|
| “Open WhatsApp” | Changes to that app, also while another one is open |
| “Play Fairuz on YouTube”, “open YouTube and play Fairuz”, “search for shoes in Chrome” | Opens the app, waits until it is ready and searches there. The words are never put into a conversation that the app opens with, unless it has no search |
| “Play Fairuz” | The same in the app that plays, otherwise in the music app. With a video or a shop in front, the app in front is searched |
| “Call Ahmed” | Opens the phone app at that name. NewEra calls nobody: the driver sees who was found and taps |
| “Take me to the airport” | Searches for the place in the navigation app |
| “Home screen”, “back”, “close”, “all apps” | The same as the buttons of the bar |
| “Play”, “pause”, “next song”, “previous song” | The music that plays |
| “Send”, after a message | Sends it |

Only a sentence that is exactly one of these counts. In a conversation all words but “Send” are part of the message, unless they begin with “NewEra, …”. “Open” with the name of an app that is there counts in a conversation too.

**Names between two alphabets.** A speech service writes YouTube or Careem in Arabic or in Latin letters, as it likes. `SpokenSound` compares how names sound, across Arabic and Latin letters, and only where no name fits letter by letter. Short names have to fit better than long ones, so that Chrome is not taken for Careem.

**On Home and in the app list,** the words are the name of an app, in English or in the language of the phone: “WhatsApp”, “open maps”. If no app has that name, the list shows what matches. To type instead, hold the microphone in the app list.

**What it needs.** The microphone permission (**Settings → Sound → Voice search** on the phone, where the language can be chosen too; without a choice, the languages of the phone and of its keyboard) and a speech service on the phone, normally Speech Services by Google. Without a speech service, a search button stands in its place in the app list. Normally the microphone is that of the phone. If it hears nothing and the head unit offers its own, NewEra listens through that one and says so; **Settings → Sound → Microphone** can choose one of them for good. Music pauses while NewEra listens, and it does not listen during a call.

**When the speech service is slow.** On a weak connection it may take twenty seconds after the last word. NewEra then takes what it has already heard, after three seconds. Words that were heard to the end stay even if the network breaks away. A service that is busy or does not get the microphone is asked again.

**What it reads.** While the driver speaks and right after, NewEra asks Android what the app in front on its own car display shows, and never at another time. The permission for it is only lent for that moment (`DelegatedDesktopInstrumentation.lending`). Only the kind and place of the fields leave the activated process (`FieldFinder`, `ScreenField`), no text.

Android is asked in up to three ways (`ShellFields`). Each has apps that it does not reach, so the next one follows as long as no place for words is known:

1. **The description for assistants,** from Android 16 on (`ShellAssist`): with the hints, the labels and the kind of keyboard of each field. Some apps hide themselves from it, and Android 13 to 15 leave the views out.
2. **The list of views** that Android writes for `dumpsys activity` (`ShellActivityDump`, `ViewDump`). It has no text, no hint and no kind of keyboard, so a field is known only by the name that the author gave to it. A field with a name that says nothing counts as another text field, and a window that lies above the page is not in the list. Of an app with two panes side by side both are read.
3. **The field that the keyboard writes into** at the moment (`EditorDump`). It also knows a field in a page that is drawn and not built of views, once the driver has tapped it.

The words go through the clipboard, marked as sensitive. It is cleared ten seconds later, because a slow phone may need that long to hand them over; what was in it before is lost. NewEra stores neither sound nor words. What the microphone of the car hears goes to the speech service of the phone and nowhere else. The speech service may use the internet under its own terms.

**Limits.** Apps that protect their picture say nothing about their screen. Some apps built with newer toolkits do not say where their fields are, above all up to Android 15; then the driver has to tap the field first, or the published search is used. Which apps work has to be tested on a phone.

## Calls and notifications

The bell in the bar counts what waits: the same number as the cards behind it. It is bright while something has not been looked at, and it is gone when notifications are switched off. Android Desktop has the same bell below its clock.

![A message as a card with Reply, and the whole list](ui/notifications.png)

One card at the upper edge, above every app, in NewEra Launcher and in Android Desktop alike. No app has to be open for it, not even the phone app.

| What happens | What the car shows |
|---|---|
| The phone rings, or an app for calls over the internet such as Messenger or WhatsApp | Who calls, with **Answer** and **Decline**, until it is over. After a tap the card says “Answering…” until the app has taken it: Android 13 hands it over seconds later when the phone is busy. The microphone of the call can be switched off while it runs |
| A message arrives that Android would show on the phone at once | A card with sender and text for some seconds. It can be answered with the voice, with the answers that the app suggests, read aloud, or opened in the car |
| A tap on the bell, or a pull from the upper edge | The card with the newest one. A second tap closes it |
| There are several | The others lie behind the card like a pile. A swipe up leads to the older one, a swipe down to the newer one, and so does the knob of the car. The dots at the side say where you are |
| A tap on **1 of 3** | The whole list, the newest first and silent ones below. Each has its buttons to answer and to clear, and **Clear all** clears everything that may be cleared |
| A swipe to the side | The notification is gone, also on the phone |
| **Reply** | NewEra listens at once. The words stand in the card, in place of its buttons, and **Send** sends them. A tap on the microphone adds one more sentence. Nothing is sent without that tap |
| The loudspeaker | The voice of the phone reads the message aloud |

**Settings → Calls and notifications** has a switch for calls, one for notifications, and **Show who writes and what**. With that one off, the car shows only which app has something new.

What an app does not tell Android cannot be shown. The voice of a call comes out where Android and the app send it: with the car connected over Bluetooth for calls, normally in the car. The buttons of the head unit's own telephone work for the calls of the phone, and for other apps only if they register their calls with Android.

## Opening apps

A tap opens the app on the car screen, without a question. An app that is open on the phone continues in the car, like in Android Desktop. The launcher stays in front with “Opening …” until the app has really come. If the first way of starting it does not work, NewEra tries a second one, and only then says that the app could not be opened. An app that ends by itself in its first three seconds is reported too, so an empty window never stays. A tap made while the car screen is still being prepared is kept for a few seconds.

**Which apps are listed.** Every icon that Android lists at this moment. The state in an app's manifest is not used: an app that lets people choose its icon ships the other icons switched off there. The name of the entry may hold any letter that Android allows, also a hyphen or a digit at the start of a part (`EmbeddedDisplayPolicy`).

**An icon may only lead on to another app.** A web app opens the browser, an assistant opens the search app. Android then lists that other app on the car screen and not the one that was tapped. NewEra compares what is in front before and after the tap (`AppHandover`), so such an app counts as open, and Back inside it does not lead Home.

**What cannot be opened.** Some apps refuse a second screen or need the phone itself. Films and banking apps often protect their picture, and Android then shows a black page on any screen that is not the phone's. NewEra cannot and does not change that. If an app does not open, the log in **Settings → Help** says why (`APP NOT OPENED`); apps that open are not written down.

When the open app ends by itself, for example with Back on its first page, the launcher is in front again and the app leaves the bar (`CAP_APP_STATUS` of the desktop panel SDK). The host tells only that the app area is empty, not which app is in it. So if Back on the first page of one app uncovers another, the mark stays with the app opened last until the next tap.

The cross uses `CAP_CLOSE_APP`. NewEra ends the task in front on the launcher's own display, together with other tasks of the same app there, with Android's `removeTask`. It never touches the screen of the phone, another display or another user, and it closes nothing if it cannot read every open task (`AppClosePolicy`). The launcher hears the name of the app only if it opened that app itself. If Android refuses, the app stays in the bar and a line says that it could not be closed.

## Sizes on the car screen

All of these are changed on the phone, under **Settings → Picture** and **Settings → Car screen**, and the car screen follows at once:

| Setting | What it does |
|---|---|
| Interface size (DPI) | Text and buttons of everything, apps and bar alike |
| App scaling | One app alone |
| Bar size | The bar with its buttons and symbols, from 80 to 130 %. The app gets or gives the room |
| Resolution | The picture itself. The phone asks whether the car shows it; without an answer the last size comes back after 15 seconds |

Head units often have a low density: at 1280 × 720 and 128 DPI, the default of NewEra, 48 dp are only 38 pixels. The launcher draws itself larger there (`InterfaceScale`). How much larger follows from the pixels of the screen alone, so the chosen DPI changes the bar as much as the apps. A page lower than 380 dp would have no room for its buttons, so there the factor ends. The bar is 72 dp high, 64 dp on screens lower than 440 dp, and never higher than 128 dp of the display or a fifth of it.

## Data on the phone

The launcher stores which app stands on which place. The open apps are kept in memory only and are forgotten when the car is disconnected or the launcher ends. Nothing is sent: the launcher asks for no permission and makes no connection to the internet. The microphone belongs to NewEra, and the launcher never receives sound. The first start after 0.0.42 deletes what earlier versions stored: the list of the apps opened last, the town for the weather, and the Android widgets.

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
