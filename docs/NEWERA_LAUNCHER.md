# NewEra Launcher

NewEra Launcher is a second car screen inside the NewEra app. Choose it on the phone under **Car screen**. Nothing else needs to be installed, and it is updated together with NewEra.

![Home page with map, music, phone, weather and apps](ui/launcher-home.png)

## What it shows

- **Home:** cards for the map, the music with its cover and controls, the phone app, the weather if it is on, and the apps used last. The cards fill the page on every screen. Which cards appear, their order and their width (a third, two thirds or a whole row) can be changed, and four layouts (Day, Night, Trip, Commute) can be kept. A voice assistant, the state of the connection and up to four Android widgets can be added.
- **Dock:** Home, Apps, up to six apps of your choice, and the time with the date. This is the only clock. At its right end the dock shows only what helps now: the settings on the pages of the launcher, the search on the app list, and the map, the music and Back while an app is open.
- **Apps:** every app NewEra can open. The page has no title and no search field, so all of it is for the apps. Hold an app to add it to the dock, and hold it in the dock to remove it.
- **Music beside the open app (optional):** a column with the cover on wide screens. The music card then leaves the Home page.

Nothing is shown twice: apps in the dock are not repeated on the Apps page, where only the search finds them; apps with a card or a place in the dock do not appear among the apps used last; the map button is missing from the dock when the map is open or already in it.

The map and phone apps that Android already uses are taken over the first time. **None** is a choice too and is kept.

**Arrange this screen** on the phone has the same settings as the car screen. Two things can only be done on the phone: adding Android widgets, because Android asks for consent, and typing the town for the weather.

## Opening apps

A tap opens the app on the car screen, without a question. An app that is open on the phone continues in the car, like in Android Desktop. The launcher stays in front with “Opening …” until the app has really come. If the first way of starting it does not work, NewEra tries a second one, and only then says that the app could not be opened. A tap made while the car screen is still being prepared is kept for a few seconds.

When the open app closes, for example with Back on its first page, the launcher is in front again and its dock follows (`CAP_APP_STATUS` of the desktop panel SDK).

## Size on the car screen

Head units often have a low density: at 1280 × 720 and 128 DPI, the default of NewEra, 48 dp are only 38 pixels. The launcher draws itself larger there (`InterfaceScale`), up to the limit of 96 dp that the host sets for the dock. A dock button is 72 dp high, 64 dp on screens lower than 440 dp. The open app is not affected.

## Data on the phone

The launcher remembers the last 16 apps opened from it, by component name and without the time. The list stays in the private storage of NewEra, is excluded from backup and device transfer, and is never sent.

## English only

The interface is in English. Names of apps are shown in English whatever the language of the phone, as the author of each app wrote them (`EnglishLabels`). An app without an English name keeps the name it has. Android Desktop and the notifications on the car screen use the same names.

## Weather and privacy

Weather is off until the user turns it on and names a town. The name goes to `geocoding-api.open-meteo.com`, the coordinates of the chosen place, rounded to two decimals, go to `api.open-meteo.com`. The location of the phone is never read, and NewEra asks for no location permission for this. Weather data by [Open-Meteo](https://open-meteo.com/), CC BY 4.0.

## How it is built

- The module `android/launcher`, package `com.newera.launcher`. Names of its resources start with `nl_`.
- It talks to NewEra only through the [desktop panel SDK](../sdk/desktop-panel-v1/README.md), like an independent profile. `DesktopComponents` names the Activity by its class. It is not exported, so no other app can open it or take its place, and it needs no certificate confirmation.
- Its Activity runs in the process `:launcher`. A fault there does not end the connection to the car. Its settings on the phone (`dex/LauncherSettingsActivity` in the app module) run in that process too, because both write one settings file.
- It has a task of its own, so opening NewEra on the phone does not move the car screen.
- It does not need its own consent for music: the notification access of NewEra decides.

## Not included yet

Two apps side by side, the dock on another edge and the app list beside an open app exist in the launcher, but NewEra does not offer the window layouts they need. The launcher hides those controls.

## Origin

The code comes from [DriveBridge Launcher](https://github.com/hp8crn9vmd-code/DriveBridge-Launcher) 0.2.4 by hp8crn9vmd-code and contributors, under the GNU GPL v3.0. It was written against the public HeadSwap Desktop profile API and contains no code or resources of DriveDeck. Its own updater, its settings screen for the phone, the setup checklist and the location permission were removed.
