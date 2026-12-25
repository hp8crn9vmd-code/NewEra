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

**Strengths, kept:** the bar never leaves the screen, dark themes for day and night, one clock, English names for all apps.

| Weakness | Change |
|---|---|
| Cards of different kinds and sizes: map, music, phone, weather, recent apps. The driver had to read the page | Six equal cards, one app on each, always in the same place. The map is first, the phone below it |
| Which cards appear, their order, their width, four layouts and Android widgets had to be arranged | Four cards to fill with a tap. Nothing else to arrange |
| All cards had the same color | Each card takes the color of its icon |
| The dock was a second place for favorite apps | The bar shows the apps that are open. One tap goes from one to another |
| Two buttons, Home and Apps, one of them always without use | One button that changes: all apps on Home, Home everywhere else |
| A page of settings and a music column on the car screen | Removed. The settings are on the phone |
| Apps in the dock were missing from the Apps page | The page shows every app |
| A tap on the page with all apps did nothing, and on its first opening icons could stand in the wrong place | The list receives the tap, and counts its columns before it draws. Tests touch every place through the window |
| Buttons of 48 to 56 dp. At 128 DPI that is 38 to 45 pixels | 72 dp, and the whole launcher is drawn larger on screens with a low density |
| Questions were gray boxes of Android | They look like the rest of the launcher |

## Android Desktop

![App page](ui/android-desktop.png)

**Strengths, kept:** large icons and names, whole rows only, no title above the apps, one clock, music in the dock. Details: [Android Desktop UI / UX review](ANDROID_DESKTOP_UI_UX.md).

| Weakness | Change |
|---|---|
| Suggested apps in the dock repeated apps of the page beside it | They appear only while an app is open, where they save a step |

## Where a rule was not followed to the letter

- The bar of the launcher is 72 dp high, not 76, and 64 dp on screens lower than 440 dp. Every dp of the bar is taken from the map above it.
- The date and the names below small icons are 13 to 19 sp in the launcher, below the 24 dp that Google recommends. The color, the icon and the fixed place of a card do not depend on them.

## Not tested yet

- Nothing here has been seen on a real phone or in a car. The pictures and the tests run on a computer.
- The device tests (`qa/FirstRunProbe`, `qa/DesktopSettingsProbe`) follow the new screens and compile. Their checks of names and layout were run on a computer, but the tests themselves need an emulator or a phone.
- Reach, glare, reading distance and the knob of a real head unit need a test drive.
