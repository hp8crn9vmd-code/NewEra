# NewEra Launcher

NewEra Launcher is a second car screen inside the NewEra app. Choose it on the phone under **Car screen**. Nothing else needs to be installed, and it is updated together with NewEra.

![Home page with six equal cards](ui/launcher-home.png)

## What it shows

- **Home:** six cards of exactly the same size, one app on each. The map is at the top left with the phone below it, where a driver on the left reaches them first. The other four are for the apps of your choice. A wide screen has three columns, a high one has two. Each card takes the color of its icon, so an app is found before its name is read.
- **Bar:** one button at the start, then the apps that are open in the car, and the time with the date. This is the only clock.
- **All apps:** every app NewEra can open. The page has no title and no search field, so all of it is for the apps. The search is in the bar.

**The button at the start changes.** On Home it shows a grid and leads to all apps. Everywhere else it shows a house and leads to Home. Held down, it leads to all apps from anywhere, also from an open app.

**The open apps stay in the bar** in the order in which they were opened, and the one in front is marked. Open the phone, then another app, then all apps: a tap on the phone in the bar goes back to it, normally at the page where it was left. The bar holds eight apps; the one not used for the longest time makes room. Hold an icon to take it off the bar. That does not stop the app: only Android, or the app itself, does that. A new connection to the car starts with an empty bar.

**To fill or change a card,** tap an empty card, or hold any card. **Leave empty** is a choice too and is kept. Holding an app on the page with all apps puts it on the first empty card; if there is none, the launcher asks which app it should replace. An app never has two cards.

The map and phone apps that Android already uses are taken over the first time. The apps that stood in the dock up to 0.0.42 become cards.

The car screen has no page for settings. They are on the phone, under **Arrange this screen**: the six cards, whether the map opens after connecting, the theme, the 24-hour clock and less motion. The launcher shows no music, no weather and no Android widgets; an app of your choice does that better on a card of its own.

## Opening apps

A tap opens the app on the car screen, without a question. An app that is open on the phone continues in the car, like in Android Desktop. The launcher stays in front with “Opening …” until the app has really come. If the first way of starting it does not work, NewEra tries a second one, and only then says that the app could not be opened. A tap made while the car screen is still being prepared is kept for a few seconds.

When the open app closes, for example with Back on its first page, the launcher is in front again and the app leaves the bar (`CAP_APP_STATUS` of the desktop panel SDK). The host tells only that the app area is empty, not which app is in it. So if Back on the first page of one app uncovers another, the mark stays with the app opened last until the next tap.

## Size on the car screen

Head units often have a low density: at 1280 × 720 and 128 DPI, the default of NewEra, 48 dp are only 38 pixels. The launcher draws itself larger there (`InterfaceScale`), up to the limit of 96 dp that the host sets for the dock. A dock button is 72 dp high, 64 dp on screens lower than 440 dp. The open app is not affected.

## Data on the phone

The launcher stores which app stands on which card. The open apps are kept in memory only and are forgotten when the car is disconnected or the launcher ends. Nothing is sent: the launcher asks for no permission and makes no connection to the internet. The first start after 0.0.42 deletes what earlier versions stored: the list of the apps opened last, the town for the weather, and the Android widgets.

## English only

The interface is in English. Names of apps are shown in English whatever the language of the phone, as the author of each app wrote them (`EnglishLabels`). An app without an English name keeps the name it has. Android Desktop and the notifications on the car screen use the same names.

## How it is built

- The module `android/launcher`, package `com.newera.launcher`. Names of its resources start with `nl_`.
- It talks to NewEra only through the [desktop panel SDK](../sdk/desktop-panel-v1/README.md), like an independent profile. `DesktopComponents` names the Activity by its class. It is not exported, so no other app can open it or take its place, and it needs no certificate confirmation.
- Its Activity runs in the process `:launcher`. A fault there does not end the connection to the car. Its settings on the phone (`dex/LauncherSettingsActivity` in the app module) run in that process too, because both write one settings file.
- It has a task of its own, so opening NewEra on the phone does not move the car screen.

## Not included yet

Two apps side by side, the bar on another edge and the app list beside an open app exist in the launcher, but NewEra does not offer the window layouts they need. The launcher hides those controls.

## Origin

The code comes from [DriveBridge Launcher](https://github.com/hp8crn9vmd-code/DriveBridge-Launcher) 0.2.4 by hp8crn9vmd-code and contributors, under the GNU GPL v3.0. It was written against the public HeadSwap Desktop profile API and contains no code or resources of DriveDeck. Its own updater, its settings screen for the phone, the setup checklist and the location permission were removed.
