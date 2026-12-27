# NewEra Launcher

NewEra Launcher is a second car screen inside the NewEra app. Choose it on the phone under **Settings → Car screen**. Nothing else needs to be installed, and it is updated together with NewEra.

![Home page with six equal cards](ui/launcher-home.png)

## What it shows

- **Home:** six cards of exactly the same size, one app on each. The map is at the top left with the phone below it, where a driver on the left reaches them first. The other four are for the apps of your choice. A wide screen has three columns, a high one has two.
- **Bar:** a navigation button, the apps open in the car, a Phone shortcut outside Home, and the clock where there is room. This is the only clock.
- **All apps:** every app NewEra can open. The magnifier in the bar replaces the catalog title with a search field.

**The button at the start changes.** On Home it shows a grid and leads to all apps. Everywhere else it shows a house and leads to Home. Held down, it leads to all apps from anywhere, also from an open app.

**While an app is open, a cross stands beside the house.** The house leaves the app open and goes Home. The cross closes the app and goes Home. Closing is what happens when you swipe an app away from the recent apps of the phone: its page ends and it leaves the bar, but its messages and calls still arrive. The other open apps stay open. The cross is not shown on Home or on the page with all apps, where there is nothing to close.

![An open app with the cross beside the house](ui/launcher-app.png)

**The open apps stay in the bar** in the order in which they were opened, and the one in front is marked. Open the phone, then another app, then all apps: a tap on the phone in the bar goes back to it, normally at the page where it was left. The bar holds eight apps; the one not used for the longest time makes room. Hold an icon to take it off the bar without closing the app. A new connection to the car starts with an empty bar.

**To fill or change a card,** tap an empty one, or hold any of them. **Leave empty** is a choice too and is kept. Holding an app on the page with all apps puts it on the first empty card; if there is none, the launcher asks which app it should replace. An app never has two cards.

The map starts with Android's default. The Phone card opens NewEra's projected call controls by default. A different phone app can still be assigned by holding the card. The apps that stood in the dock up to 0.0.42 move to Home.

NewEra's Phone panel dials, answers, and ends Android cellular calls. Enable **Settings → Sound → Phone call permissions** on the phone and pair the car with **Phone calls** enabled in Android Bluetooth settings. This Bluetooth hands-free profile carries the call in both directions. See the [review and hardware checks](PROJECTED_PHONE_UI_REVIEW.md).

The car screen has no page for settings. They are on the phone, under **Settings → Car screen → Arrange this screen**: the six cards, whether the map opens after connecting, the theme (Dark or Night), the 24-hour clock and less motion. The launcher shows no music, no weather and no Android widgets; an app of your choice does that better on a card of its own.

## How it looks

- **Six smoked-glass cards on pure black.** A soft reflection and a fine bevel give each card depth. Map and Phone receive a brighter highlight. The large cards align their icon and title to the leading edge. Short cards put the title beside the icon when there is room.
- **Consistent app icons.** An app that only supplies a bare symbol gets a plate behind it (`UniformIcon`).
- **Cyan identifies selection and focus.** The app in front is marked in the dock, and the keyboard or rotary knob draws a clear outline around its target.
- **A separate glass dock.** The layout reserves space for navigation on narrow displays and includes the clock when it fits.
- **Two themes:** Dark and a dimmer Night setting. Both use Golos Text.

Android Desktop shares the black backdrop, glass panels, typography and search controls. The glass uses static gradients and a translucent tint. Its shaders are rebuilt only when the panel changes size.

The gray design of 0.0.44 and 0.0.45, with lines instead of cards and a light theme, is gone. Who had chosen the light theme gets Dark.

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

The launcher stores which app stands on which card. The open apps are kept in memory only and are forgotten when the car is disconnected or the launcher ends. Nothing is sent: the launcher asks for no permission and makes no connection to the internet. The first start after 0.0.42 deletes what earlier versions stored: the list of the apps opened last, the town for the weather, and the Android widgets.

## English only

The interface is in English. Names of apps are shown in English whatever the language of the phone, as the author of each app wrote them (`EnglishLabels`). An app without an English name keeps the name it has. Android Desktop and the notifications on the car screen use the same names.

## How it is built

- The module `android/launcher`, package `com.newera.launcher`. Names of its resources start with `nl_`.
- It uses the [desktop panel SDK](../sdk/desktop-panel-v1/README.md), like an independent profile. The built-in phone shortcut also sends a private, package-scoped request to the host's Android Desktop activity. `DesktopComponents` names the Activity by its class. It is not exported, so no other app can open it or take its place, and it needs no certificate confirmation.
- Its Activity runs in the process `:launcher`. A fault there does not end the connection to the car. Its settings on the phone (`dex/LauncherSettingsActivity` in the app module) run in that process too, because both write one settings file.
- It has a task of its own, so opening NewEra on the phone does not move the car screen.

## Not included yet

Two apps side by side, the bar on another edge and the app list beside an open app exist in the launcher, but NewEra does not offer the window layouts they need. The launcher hides those controls.

## Origin

The code comes from [DriveBridge Launcher](https://github.com/hp8crn9vmd-code/DriveBridge-Launcher) 0.2.4 by hp8crn9vmd-code and contributors, under the GNU GPL v3.0. It was written against the public HeadSwap Desktop profile API and contains no code or resources of DriveDeck. Its own updater, its settings screen for the phone, the setup checklist and the location permission were removed.
