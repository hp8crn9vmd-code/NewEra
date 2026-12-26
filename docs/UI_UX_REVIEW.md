# UI and UX review: phone app, Android Desktop, NewEra Launcher

Made after 0.0.40 and continued with each redesign. It says what was good, what was weak, what changed, and what still has to be tested.

The pictures are drawn from the code of the app with example apps. They are not photos of a car.

## How it was judged

| Question | Measure |
|---|---|
| Can a driver hit it? | Google's [sizing for cars](https://developers.google.com/cars/design/automotive-os/design-system/sizing?hl=en): targets of 76 × 76 dp, icons of 44, 36 and 24 dp |
| Can a driver read it at a glance? | Google's [visual principles](https://developers.google.com/cars/design/design-foundations/visual-principles): contrast of at least 4.5:1, little text |
| Can a person find a setting on the phone? | Android's [settings guidelines](https://source.android.com/devices/tech/settings/settings-guidelines): the present value below each title, short names, groups with headings, few rows on a page |
| Does each thing appear once? | One clock, one state, one button for the next step. No app twice on the same screen |

## One design language

The launcher, the phone app and Android Desktop speak the same language since the redesign after 0.0.43. Its model is a printed list: large headings, short lines, boxes to tick.

| Rule | Where it is kept |
|---|---|
| Two themes, charcoal and light gray, with the same drawing. The phone app follows Android, the launcher has its own choice, Android Desktop is always dark | `Palette` in the launcher; `DesktopSetupViews.look`; `InterfaceDesign` |
| Every word has a contrast of at least 4.5:1 on its ground, in both themes | `PaletteTest`, `DesktopLayoutPolicyTest` |
| Orange is the only color. It marks the next step or a tick, one thing at a time, and never carries a word | `PaletteTest` checks that all other colors are gray |
| A fine line from edge to edge separates two sections. No cards, no shadows, no gradients | `DesktopSetupViews.section` and `card`, `HomePage`, `RuledGrid` |
| Headings are bold capitals, everything else is regular. One font, Barlow | `nl_barlow` |
| One small square means yes everywhere: a switch that is on, a chosen value, a permission that is given, a step that is done | `TickBox` |

## Phone app

![Home, settings and permissions](ui/phone.png)

**Strengths, kept and extended:** one main button per screen, a calm palette with checked contrast, targets of at least 48 dp, and a setup in three clear steps.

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
| After two refusals Android no longer asks for a permission, and "Allow" did nothing | It leads to the app settings of Android, and the page for wireless head units says what to allow there |
| The settings of the launcher looked like another app, and a checklist repeated them | The same rows as everywhere else, under **Car screen → Arrange this screen** |
| A screen reader heard the name of a switch, but not the line below it | It hears both |
| Every page was a stack of rounded boxes in a slightly different dark blue, also on a phone with a light theme | Sections with a line between them, light or dark as the phone is |
| The state of the connection was a small line beside a round icon | It is the headline of the first page. "Connected" is ticked |
| Four colors for states: green, yellow, red and blue | The headline says it. Connect is orange, Disconnect is not |
| An icon before every row of the settings | The names are enough, and they start on one line |

## NewEra Launcher

![Home page](ui/launcher-home.png)

**Strengths, kept:** the bar never leaves the screen, a theme for the day and one for the night, one clock, English names for all apps.

| Weakness | Change |
|---|---|
| Cards of different kinds and sizes: map, music, phone, weather, recent apps. The driver had to read the page | Six equal places, one app in each. The map is first, the phone below it |
| Which cards appear, their order, their width, four layouts and Android widgets had to be arranged | Four places to fill with a tap. Nothing else to arrange |
| The dock was a second place for favorite apps | The bar shows the apps that are open. One tap goes from one to another |
| Two buttons, Home and Apps, one of them always without use | One button that changes: all apps on Home, Home everywhere else |
| An app could be left, but not closed | A cross beside the button, only while an app is open |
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
| An app could be left, but not closed | A cross above Home, only while an app is open, as in the launcher |
| Blue gradients and rounded plates of its own | The colors, the font and the lines of the launcher. App icons keep their colors here |

## Where a rule was not followed to the letter

- The bar of the launcher is 72 dp high, not 76, and 64 dp on screens lower than 440 dp. Every dp of the bar is taken from the map above it.
- The date and the names below small icons are 13 to 19 sp in the launcher, below the 24 dp that Google recommends. The icon and the fixed place of an app do not depend on them.

## Not tested yet

- Nothing here has been seen on a real phone or in a car. The pictures and the tests run on a computer.
- The device tests (`qa/FirstRunProbe`, `qa/DesktopSettingsProbe`) follow the new screens and compile. Their checks of names and layout were run on a computer, but the tests themselves need an emulator or a phone.
- Closing an app with the cross: the rules are tested, and the call and its permission were checked in the code of Android 15, but no app has been closed on a phone yet.
- Reach, glare, reading distance and the knob of a real head unit need a test drive.
