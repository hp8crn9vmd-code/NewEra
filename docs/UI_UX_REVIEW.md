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

The launcher, the phone app and Android Desktop share one look, onyx and platinum: rounded cards on a nearly black ground without a tint, and a bright platinum for what is active or comes next. The project owner chose it from three drawn directions after 0.0.46. The shapes and the arrangement of 0.0.43 stayed; the deep blue ground and the light blue accent did not. The gray design with lines and capitals of 0.0.44 and 0.0.45 had been given up earlier.

| Rule | Where it is kept |
|---|---|
| One palette for all three. The ground, two steps of surface, one outline | `Palette.DARK` in the launcher; `InterfaceDesign` and `NewEraPalette` take their colors from it; `PaletteTest` compares it with `colors.xml` |
| Every word has a contrast of at least 4.5:1 on every surface, and at least 7:1 for names on the cards of the launcher | `PaletteTest`, `IconTintTest`, `InterfaceDesignTest` |
| Platinum marks what is active or comes next, and is the only filled button of a page. Green, yellow and red only say how something stands: done, needed, failed or ending | `InterfaceDesign`, `DesktopSetupViews.Tone` |
| Cards in the colors of the apps are equally dark, so that all six weigh the same | `IconTint.tone` works in OKLab, where equal lightness looks equal; `IconTintTest` |
| Nothing is brown. A dark orange or yellow is brown to the eye, so the card of such an app takes the plain surface, and the plate behind a sign is always neutral | `IconTint.tone`, `IconTintTest.noCardIsBrown`, `DesktopSetupViews` |
| Every list and question is drawn by NewEra: a sheet from the lower edge on a phone, a card in the middle on a wide screen. The dialogs of Android take the colors of the phone maker and of the wallpaper | `Sheet` in the launcher module, `SheetTest` |
| One corner for cards (26 dp), another for buttons and messages (18 dp). No shadows, no lines around cards | `Ui`, `InterfaceDesign` |
| App icons have the same outline and size everywhere | `UniformIcon` |
| One font in two weights, Golos Text | `nl_text`, `Ui.font` |

## Phone app

![Home, settings and permissions](ui/phone.png)

![Picture, calls and Bluetooth, and the instrument cluster](ui/phone-pages.png)

**Strengths, kept and extended:** one main button per screen, a calm palette with checked contrast, targets of at least 48 dp, and a setup in three clear steps.

| Weakness | Change |
|---|---|
| The home screen said three different things at once: "Activation needed", "Stopped" and "Tap Connect to start", above a button that said "Activate NewEra" | One state, one sentence, one button. The rules are in `PhoneHomeStatusPolicy` and tested |
| A technical line ("USB CarLife · …") and a list of what remained repeated the button | Removed |
| A second large button for restricted settings competed with the first | A small dot on the gear until the settings were opened once; there the row says what is missing |
| The car screen was hidden behind a plain list of names | It has a page of its own with a large picture, **Settings → Car screen**. “Change” opens a list with a picture and one line for each choice. Until 0.0.48 the picture stood on the home page; it is chosen once and took the room of what is needed every day |
| The drive time was a line of text with a bar. The gauge that followed shared its card with the connection, so two questions stood in one place: may I drive, and is the car connected | Two cards. The Drive Reserve carries the mark and the name of NewEra, so the page needs no title. Its arc has one platinum part for each video that fits, and the hours, minutes and seconds stand large in the middle with what they mean. A share in percent and a count of the parts would say the same again, so they are left out. Below an hour it turns amber (`ReserveGauge`) |
| Without drive time the button of the connection turned into a button for a video | The connection says that it waits, without a button. The Drive Reserve has a button of its own, in platinum when it adds hours now and quiet otherwise |
| Flat gray cards on black looked like a list | Panes of glass on a ground with two faint lights: the light falls on them from above and runs along the edge. The text on them keeps the contrast of WCAG AA, measured at the brightest place (`Glass`, `InterfaceDesignTest`) |
| "Connect with", "Wireless head unit", "Connect automatically" and "Forget the paired head unit" took a third of the home page and are chosen once | A page of their own, **Settings → Connection**. A tap on the state of the connection leads there |
| Up to four notices could stand below each other | One at a time, the most important first: a setup step, an update, more permissions (`PhoneHomeNoticePolicy`, tested) |
| Eight equal boxes in the settings. Their names were long and two had the same icon | Three groups (Setup, In the car, App) with short names. Each row says how it is set now |
| Help stood behind small ⓘ buttons | The row or the choice explains itself. The ⓘ buttons are gone |
| "Optional ·" on every line of the permissions | Two groups: Needed, and For more features |
| The activation was one block of text | Three numbered steps |
| "Forget", "Remove" and "Allow connection" without anything to act on | Shown only when they do something |
| After two refusals Android no longer asks for a permission, and "Allow" did nothing | It leads to the app settings of Android, and the page for wireless head units says what to allow there |
| The settings of the launcher looked like another app, and a checklist repeated them | The same rows as everywhere else, under **Settings → Car screen → Arrange this screen** |
| A screen reader heard the name of a switch, but not the line below it | It hears both |
| Icons before the rows of the settings floated without a common edge | Each stands on a plate of the same size, so the names start on one line |
| "Allow" and "Check" were words at the end of a row and did not look like something to tap | They look like small buttons. Yellow is needed, platinum is a choice, a tick is done |
| Headings of groups had the color of links and buttons | They are quiet. Platinum is only what can be tapped or is active |
| The dialogs for the PIN, the Wi-Fi network and the custom values each had their own fields and margins | One field with a frame, one margin, large enough for a finger |
| Lists looked brown on some phones. Dark orange was used in the picture of the launcher and behind warning signs, and the dialogs of Android have colors of their own | Clear colors, neutral plates and sheets of our own. What a phone maker had done to the old dialogs could not be checked here |
| A switch looked different on each phone | NewEra draws it: green is on |
| Resolution, scaling and quality were numbers: 128 DPI, 8 Mbps | Names that say what happens: Automatic, Smaller, Larger; Smooth, Balanced, Best. A value of one's own is still possible |
| The page of the instrument cluster had two switches and did not say whether anything reaches the car | Its first card says what the car shows now or what is missing, and one button leads on. The rules are in `ClusterStatusPolicy` and tested |
| Updates were one line that asked for a download without saying what for | The installed version, the time of the last check, what is new, and the progress of the download on one page |
| Help was a button for the log | A quick check lists faults first and suggestions after them, each with a way to the fix (`HealthCheckPolicy`, tested). Eight answers to common questions follow |
| The phone went dark only while NewEra was open | With the permission to display over other apps, the black page covers every app. It goes away for a call |

### The whole phone app once more (0.0.64)

All 19 pages were drawn at two sizes, an ordinary phone and a small one (320 dp wide) with text at 130 %, and every setting was followed from its row to the place in the code where it has its effect.

| Strength | Made stronger |
|---|---|
| One state, one sentence, one button on the home page | "Activate" on the home page now begins the activation. Before, it opened a page with another button |
| Each row of the settings says how it is set now | "Phone calls" and "Your car" say it too, and Resolution shows the size the car gets while it is connected |
| The search finds a page while a word is typed | It names the settings it found on that page, and knows every setting by its name |
| The steps of the activation as they stand | They come first on the page. "Method", which few people change, stands below the button |
| A quick check in Help that leads to the fix | One sign for Help in both places |

| Weakness | Change |
|---|---|
| On a small phone with large text, words broke in the middle ("auto-matically") | The signs before the rows get smaller there and leave the room to the words (`RowSpace`) |
| Nobody could see what the car screen does when the phone is locked | It is the first thing on the page **Phone screen**, in the words of what this phone did at the last connection |
| "Check automatically" stood below the news of a version, which can be long | It stands above them |
| "24-hour clock" and "Less motion" did not say where they work | They do |
| Two switches for something nobody wants to switch off: staying activated and reading the code | Gone. NewEra always does both |
| Nothing on the phone said why no banner came | **Drive Reserve** shows the state of the video and of the banner |
| "Run setup again" named a page that no longer exists | Corrected |

### The phone app in 0.0.65

Every page was drawn again at the usual size and on a small phone with large text, and looked at one by one.

**Strengths, and what was added to them**

| Strength | Added |
|---|---|
| Each row says how it is set | Resolution and interface size say it in numbers: “Automatic · 1920 × 720”, “Automatic · 128 DPI”. Every choice of the interface size shows its DPI before it is chosen |
| The car is recognised | Also when it is not on the list: **Your car** says what the head unit asks for, which picture it gets, and how large text and buttons are |
| A search names the setting it found | It finds “dpi” and “default”, and rows that do something as well as pages |
| One button for the next step, and an activation without settings | NewEra stays on the screen while it is activated. Until 0.0.64 Android ended it for a moment, and on some phones it did not come back |

**Weaknesses, and what changed**

| Weakness | Change |
|---|---|
| The interface size could only be changed without the car, so finding the right one took a new connection for every try | It changes at once while the car is connected, and the open app comes back |
| After many changes nobody knew what NewEra recommends | **Settings → App → Restore default settings**. It says before what goes back and what stays |
| No ad came, and the page showed a code at best | A row that says why in words, the choice of personal ads, and the test page of the ad service |
| Phone calls, answering them and the microphone were allowed one by one | They are in the one list that is agreed to before the activation, and come with it |
| “End access” closed NewEra | The page stays and says that the access has ended |
| On phones that darken both screens together, apps waited behind a lock with a PIN, and the page only said so | A row that leads to the one switch of Android that changes it, with what it costs |
| On a small phone with large text a long explanation pushed the buttons of its sheet off the screen | The text scrolls, the buttons stay |

## NewEra Launcher

![Home page](ui/launcher-home.png)

**Strengths, kept:** the bar never leaves the screen, a theme for the day and one for the night, one clock, English names for all apps.

| Weakness | Change |
|---|---|
| Cards of different kinds and sizes: map, music, phone, weather, recent apps. The driver had to read the page | Up to six equal cards, one app on each, which fill the page. The map is first, the phone below it |
| Which cards appear, their order, their width, four layouts and Android widgets had to be arranged | Holding an app in the list puts it on Home. Nothing else to arrange |
| The dock was a second place for favorite apps | The bar shows the apps that are open. One tap goes from one to another |
| Two buttons, Home and Apps, one of them always without use | One button that changes: the apps on Home, Home everywhere else |
| An app could be left, but not closed | A red cross at the other end of the bar, only while an app is open |
| A page of settings and a music column on the car screen | Removed. The settings are on the phone |
| Apps in the dock were missing from the Apps page | The page shows every app |
| A tap on the page with all apps did nothing, and on its first opening icons could stand in the wrong place | The list receives the tap, and counts its columns before it draws. Tests touch every place through the window |
| Buttons of 48 to 56 dp. At 128 DPI that is 38 to 45 pixels | 72 dp, and the whole launcher is drawn larger on screens with a low density |
| Questions were gray boxes of Android | The same sheets as in the phone app |

Changed in 0.0.67, after drivers said that the cards jump, that Close is far away and hard to see, and that apps vanish from the bar:

| Weakness | Change |
|---|---|
| Cards grew and moved whenever an app came or went, so the hand learned no place | Nine places of one size that never move. A free one is an outline with a plus that chooses an app |
| Close stood at the far end and only now and then; Back came and went | Home, Back and Close together on the side of the driver, always there, dim without a task. Close is red on a plate of its own |
| The bar on Home left out the apps that had a card | It shows every open app on every page |
| Back on the first page of an app could uncover another app | It leads Home |
| The light of an app on its card was hardly seen | Two colors of the icon light the card, dark enough for white text |
| Sizes could be changed only on the phone, without seeing the car | **Sizes** in the car, and every change is seen at once, the bar included |
| Upright apps stood as a strip in the middle of a wide screen | They fill their window while they are on the car screen |
| Cards in the colors of the apps were of different brightness, and yellow or orange ones looked muddy | Every card is equally dark, and the color is quieter |
| The bar was a box with its own gradient and corners at the edge of the screen | It stands on the ground of the page and ends where the cards end |
| Searching in an app meant typing on its small keyboard | A microphone in the bar that writes into the search or the message box of the open app |
| Icons had the shape that each app gave them | One outline and size, as in Android Desktop |

## Android Desktop

![The desktop with six apps](ui/android-desktop.png)

**Strengths, kept:** large icons and names, whole rows only, no title above the apps, one clock, music in the dock. Details: [Android Desktop UI / UX review](ANDROID_DESKTOP_UI_UX.md).

| Weakness | Change |
|---|---|
| Suggested apps in the dock repeated apps of the page beside it | They appear only while an app is open, where they save a step |
| An app could be left, but not closed | A red cross above the other buttons, only while an app is open, as in the launcher |
| Gradients and blue tones of its own | The flat surfaces, colors, font and symbols of the launcher. The menu of the dock is a sheet that the knob can operate |

Changed in 0.0.68, on both pages of the car screen:

| Strength | Made stronger |
|---|---|
| Home, Back and Close never move | The whole dock stays, whatever an app shows |
| The open apps stand in the dock | Their buttons are kept when an app comes or goes. Before, all of them were built anew and blinked |
| The microphone writes into the open app | It finds the field in three ways, in both panes of an app, and knows sentences such as “play … on …”, “take me to …” and “send” |
| One look for everything | The glass of the dock and of the six places reflects what moves behind it. Names keep a contrast of more than 7:1 above the lights (`DotDriftTest`) |
| Nine places of one size on Home | Unchanged, but any app can be carried to any of them, from Home or from the list |

| Weakness | Change |
|---|---|
| Outlines with a plus for free places, buttons for lists, and holes between the apps | Home shows apps only. They close up until the person puts one beside a free place, as on a phone (`HomeOrder`) |
| Android Desktop opened with the list of all apps, so there was no calm page to come back to | An empty desktop with white dots that drift in no order. Apps come by voice, from the list, or from up to six places |
| To move an app, a menu had “Move up” and “Move down” | Hold it and carry it |
| “This app has no text field” was also said when Android had told nothing about the app | Two sentences for two things: it has none, or it could not be read |
| With a busy keyboard the words could come twice | Each key waits until the app has dealt with the one before, and the length of a search is checked |
| A film took the dock away | It stays. Since 0.0.69 nothing can send it away |
| After a drive the phone said “Activate”, although on Android 17 only the car screen was missing | NewEra gets it back by itself and says “Ready to connect”. If it cannot, it names what is missing, and asks once for **Drive without Wi-Fi** |
| The message about a failed activation stayed after it had worked | It goes away, and NewEra tries again by itself before it says anything |

Changed in 0.0.69, after all pages of the phone, the launcher and the desktop were drawn once more in ordinary, low, narrow and upright sizes:

| Strength | Made stronger |
|---|---|
| One state, one sentence, one button on a page of the phone | The page for calls has that button too: **Turn on Bluetooth**, **Pair my car**, **Choose my car** or **Connect my car**, whichever is the next step |
| The dock is always there | The button and the setting that could send it away are gone |
| Every change of a size is seen at once in the car | The knob and Back of the car work in that sheet as well. Before, they moved what lay behind it |
| The microphone writes into the open app | Cancel can be tapped at any time, also while an app is opening. When the words did not arrive, the line says so |

| Weakness | Change |
|---|---|
| On a low screen the third row of **Sizes** was below the edge; on a narrow one the numbers lay over the words | Two buttons stand beside each other, and on a narrow screen the buttons stand below the words |
| Long names of apps on the desktop were cut in the middle of a word | All names become a little smaller together, until the longest word fits |
| “My car” in the page for calls and “Your car” in the settings meant different things | The row is called **Car for calls** |
| With Bluetooth off the page said so, and the way to change it was Android's settings | A button turns it on |
| A car that was paired with music only looked connected, and calls stayed on the phone | The page says that calls are missing, and NewEra asks the car for them |

Changed in 0.0.70, after the phone app, the launcher and the desktop were drawn once more at real sizes (1024 × 600, 600 × 1024, and a small phone with large text):

| Strength | Made stronger |
|---|---|
| Nine places of one size on Home, the same every day | The phone shows them as they stand in the car, three by three. Before, a list said “Top left”, “Top center” and so on |
| One state, one sentence, one button on the page for calls | It knows three more states with a way out: calls are switched off in Android, the car takes only the music, the car has forgotten the phone |
| Names of apps in full | On Home of the launcher too, letters become a little smaller before a word is broken |
| The microphone knows sentences | It finds an app by the sound of its name in Arabic and in English, finds a person in the phone app, and opens an app and searches in it with one sentence |

| Weakness | Change |
|---|---|
| While Bluetooth was off, the page for calls said so three times | One message with its button. What needs Bluetooth appears when it is on |
| The text about the phone screen was the longest of its page | Half as long, and it still says what a lock with a PIN does |
| With black bars around the picture nobody knew whose they were | **Settings → Help** answers it, and says what to do |
| Black icons, as many apps have them, lost their edge on the black dock and looked smaller than the others | A quiet line around them, in the dock, on Home and in the lists (`UniformIcon.darkRim`) |
| Automatic language meant the language of the phone only. Somebody with an English phone who speaks Arabic had to find the setting | The languages of the keyboard count too |

Changed in 0.0.71, drawn at 1280 × 720, 1024 × 600, 640 × 360 and 480 × 800:

| Weakness | Change |
|---|---|
| A call or a message was only seen on the phone. The old shade with a handle had been switched off | One card at the upper edge, above every app. Several lie behind each other like a pile, and a swipe or the knob of the car leads through them |
| On a narrow screen a card had six lines of text and buttons with cut words | At most three lines and two buttons, and no age of the message |
| Some phone apps give their calls plain buttons with text | Every call of the phone has the same red and green button |
| “I didn't hear anything” was said for three different causes | Each has its own sentence, and NewEra tries a second way by itself |

Changed in 0.0.72, drawn at 1280 × 720, 1280 × 480, 1000 × 600, 640 × 360, 480 × 800 and 400 × 720, also with large letters:

| Strength | Made stronger |
|---|---|
| One card above every app, and a pile of them behind it | Dots at its side say where you are, new ones shine, and the newest is always the first. It can be read aloud |
| The microphone is where the hand finds it | A tap on any text field is enough. The keyboard comes only when it is wanted |
| Every button of the bar has one meaning | The clock only tells the time now. Notifications have a button of their own, the bell |

| Weakness | Change |
|---|---|
| The launcher hid its notifications behind three dots, and the desktop behind the clock. Who did not know found neither | A bell in both bars with the number of what waits |
| **Reply** on a card opened a panel at the lower edge. On a low screen it lay over the very buttons of the card, on an upright one its words had room for two letters | The answer stands inside the card, in place of its buttons |
| The end of a long message was cut off in the panel, so a driver could send words that they had not seen | The card grows, and if something has to go it is the beginning |
| A card was made anew whenever any notification changed, even below a finger, and the tap was lost | It changes only when its own content does, and never below a finger |
| With large letters “Reply” became “Re…” | The word becomes a little smaller and stays whole. On an upright screen it has the row for itself |
| Clearing one notification needed a swipe that nothing showed, and clearing all stood below the last one | Each has a cross, and **Clear all** stands at the top |
| “No notifications” passed by as a small line | A card that says it, and what to do when Android has not given the access |
| Sizes could be changed in two places, and the sheet in the car covered a part of what it changed | Only on the phone, and the car follows at once |

Left as it is: on a screen lower than about 460 dp, which only a size chosen by hand makes, the dock of the desktop shows no clock. Its buttons keep their size instead.

What the moving dots cost: at most 15 pictures in a second, each with few changes. None while an app covers the desktop, while the phone is hot or saves power, or with **Moving background** off.

## Where a rule was not followed to the letter

- The bar of the launcher is 72 dp high, not 76, and 64 dp on screens lower than 440 dp. Every dp of the bar is taken from the map above it.
- The date and the names below small icons are 13 to 19 sp in the launcher, below the 24 dp that Google recommends. The icon and the fixed place of an app do not depend on them.

## Not tested yet

- Nothing here has been checked by us on a real phone or in a car. The pictures are drawn on a computer, and the tests run on emulators of Android 13 to 17 before each release.
- Turns of Google Maps and Waze on a real instrument cluster.
- Bluetooth with a real head unit: what it answers to a pairing or to the request for calls.
- Reach, glare, reading distance and the knob of a real head unit need a test drive.
