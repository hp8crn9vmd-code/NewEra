# NewEra Launcher

NewEra Launcher is a second car screen inside the NewEra app. Choose it on the phone under **Profile → NewEra Launcher**. Nothing else needs to be installed, and it is updated together with NewEra.

## What it shows

- **Home:** clock, map, music and favorite apps. Weather, a voice app, a phone app, the state of the connection and up to four Android widgets can be added. Four layouts (Day, Night, Trip, Commute) can be saved.
- **Dock:** Home, Apps, favorite apps, more controls and the clock. It stays visible below the open app.
- **Apps:** every app NewEra can open. The page has no title and no search field, so all of it is for the apps. The magnifier in the dock opens the search. A long press adds an app to the favorites or removes it.
- **Music panel (optional):** a column with cover art beside the open app, on wide screens.

The map and phone apps that Android already uses are taken over the first time. **None** is a choice too and is kept.

**NewEra Launcher settings** on the phone has the same settings as the car screen. Three things can only be done on the phone: adding Android widgets, because Android asks for consent, typing the town for the weather, and editing without confirming that the vehicle is parked.

## English only

The interface is in English. Names of apps are shown in English whatever the language of the phone, as the author of each app wrote them (`EnglishLabels`). An app without an English name keeps the name it has. Android Desktop and the notifications on the car screen use the same names.

## Weather and privacy

Weather is off until the user turns it on and names a town. The name goes to `geocoding-api.open-meteo.com`, the coordinates of the chosen place, rounded to two decimals, go to `api.open-meteo.com`. The location of the phone is never read, and NewEra asks for no location permission for this. Weather data by [Open-Meteo](https://open-meteo.com/), CC BY 4.0.

## How it is built

- The module `android/launcher`, package `com.newera.launcher`. Names of its resources start with `nl_`.
- It talks to NewEra only through the [desktop panel SDK](../sdk/desktop-panel-v1/README.md), like an independent profile. `DesktopComponents` names the Activity by its class. It is not exported, so no other app can open it or take its place, and it needs no certificate confirmation.
- Its Activity runs in the process `:launcher`. A fault there does not end the connection to the car. Both of its screens run in that process, because they share one settings file.
- It has a task of its own, so opening NewEra on the phone does not move the car screen.
- It does not need its own consent for music: the notification access of NewEra decides.

## Not included yet

Two apps side by side, the dock on another edge and the app list beside an open app exist in the launcher, but NewEra does not offer the window layouts they need. The launcher hides those controls.

## Origin

The code comes from [DriveBridge Launcher](https://github.com/hp8crn9vmd-code/DriveBridge-Launcher) 0.2.4 by hp8crn9vmd-code and contributors, under the GNU GPL v3.0. It was written against the public HeadSwap Desktop profile API and contains no code or resources of DriveDeck. Its own updater and the location permission were removed.
