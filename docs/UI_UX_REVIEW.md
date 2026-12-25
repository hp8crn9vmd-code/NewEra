# UI and UX review: phone app, Android Desktop, NewEra Launcher

Made after 0.0.40. It says what was good, what was weak, what changed, and what still has to be tested.

The pictures are drawn from the code of the app with example apps. They are not photos of a car.

## How it was judged

| Question | Measure |
|---|---|
| Can a driver hit it? | Google's [sizing for cars](https://developers.google.com/cars/design/automotive-os/design-system/sizing?hl=en): targets of 76 × 76 dp, icons of 44, 36 and 24 dp |
| Can a driver read it at a glance? | Google's [visual principles](https://developers.google.com/cars/design/design-foundations/visual-principles): contrast of at least 4.5:1, little text |
| Can a person find a setting on the phone? | Android's [settings guidelines](https://source.android.com/devices/tech/settings/settings-guidelines): the present value below each title, short names, groups with headings, few rows on a page |
| Does each thing appear once? | One clock, one state, one button for the next step. No app twice on the same screen |

## Phone app

![Home, settings and permissions](ui/phone.png)

**Strengths, kept and extended:** one main button per screen, a calm dark palette with checked contrast, targets of at least 48 dp, and a setup in three clear steps.

| Weakness | Change |
|---|---|
| The home screen said three different things at once: "Activation needed", "Stopped" and "Tap Connect to start", above a button that said "Activate NewEra" | One state, one sentence, one button. The rules are in `PhoneHomeStatusPolicy` and tested |
| A technical line ("USB CarLife · …") and a list of what remained repeated the button | Removed |
| A second large button for restricted settings competed with the first | A quiet notice that can be closed |
| The car screen was hidden behind a plain list of names | A row with a small picture. The list shows a picture and one line for each choice |
| Eight equal boxes in the settings. Their names were long and two had the same icon | Three groups (Setup, In the car, App) with short names. Each row says how it is set now |
| Help stood behind small ⓘ buttons | The row or the choice explains itself. The ⓘ buttons are gone |
| "Optional ·" on every line of the permissions | Two groups: Needed, and For more features |
| The activation was one block of text | Three numbered steps |
| "Forget", "Remove" and "Allow connection" without anything to act on | Shown only when they do something |
| The settings of the launcher looked like another app, and a checklist repeated them | The same rows as everywhere else, under **Car screen → Arrange this screen** |
| A screen reader heard the name of a switch, but not the line below it | It hears both |

## NewEra Launcher

![Home page](ui/launcher-home.png)

**Strengths, kept:** the dock never leaves the screen, dark themes for day and night, cards that can be arranged, English names for all apps.

| Weakness | Change |
|---|---|
| A clock card repeated the clock of the dock. The side panel had a third one | One clock, in the dock |
| The favorite apps stood on the Home page and in the dock | The Home page shows the apps used last, without those that already have a place |
| Apps in the dock were repeated on the Apps page | Only the search finds them there. Hold an app in the dock to remove it |
| Two rows of cards at the top, an empty half below | The cards fill the page on every screen. No row is lower than its content needs |
| Buttons of 48 to 56 dp. At 128 DPI that is 38 to 45 pixels | 72 dp, and the whole launcher is drawn larger on screens with a low density |
| Music had no cover, and appeared twice with the side panel open | A card with cover and large controls. It leaves the Home page while the column beside the app shows it |
| Back was hidden in a menu with up to eleven small rows | Back is a button while an app is open. The menu appears only if the host offers something for it |
| Entries for window layouts that NewEra does not offer | Not shown |
| Nothing marked the open app | A bar below its icon |

## Android Desktop

![App page](ui/android-desktop.png)

**Strengths, kept:** large icons and names, whole rows only, no title above the apps, one clock, music in the dock. Details: [Android Desktop UI / UX review](ANDROID_DESKTOP_UI_UX.md).

| Weakness | Change |
|---|---|
| Suggested apps in the dock repeated apps of the page beside it | They appear only while an app is open, where they save a step |

## Where a rule was not followed to the letter

- The dock of the launcher is 72 dp high, not 76, and 64 dp on screens lower than 440 dp. Every dp of the dock is taken from the map above it.
- Secondary lines are 15 sp in the launcher, below the 24 dp that Google recommends. None of them is needed while driving.

## Not tested yet

- Nothing here has been seen on a real phone or in a car. The pictures and the tests run on a computer.
- The device tests (`qa/FirstRunProbe`, `qa/DesktopSettingsProbe`) follow the new screens and compile. Their checks of names and layout were run on a computer, but the tests themselves need an emulator or a phone.
- Reach, glare, reading distance and the knob of a real head unit need a test drive.
