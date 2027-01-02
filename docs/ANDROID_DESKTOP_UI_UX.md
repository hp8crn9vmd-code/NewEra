# Android Desktop UI / UX review

Begun with 0.0.23. What is written here without a version holds for the current one.

[Current review of both projected screens and call controls](PROJECTED_PHONE_UI_REVIEW.md).

## The desktop

Since 0.0.68 the car shows an empty desktop first: a black ground with white dots, and the dock. The list of apps comes with the last button of the dock, by voice, or with the knob.

**The dots** have no order. Each has a place, a size, a light and a way of its own, and wanders slowly and never the same way twice (`DotDrift`). The glass of the dock and the plates of the apps show them again as soft lights that move along (`DotField.mirror`): in the dock the other way round, as in a mirror beside the desktop, in a plate closer together, as in convex glass. The lights stay weak enough for the white names on them. Behind the list of apps the dots are quieter. They rest, and the car gets no new picture, when an app is in front, when Android's animations are off, in battery saver, when the phone is hot, and with **Settings → Car screen → Moving background** off.

**Six apps** can stand on the desktop (`DesktopSpots`, `DesktopBoard`). Each has a plate of glass. Hold an app in the list and carry it there, or let go and choose **Add to desktop**. On the desktop, hold an app and carry it to any of the six places; two apps change places. They stand side by side until somebody puts one beside a free place. The same gesture still pins an app to the dock. Nothing else is on the desktop, and it is empty until the person fills it.

## Catalog and search

The catalog shares NewEra Launcher’s black backdrop, smoked-glass tiles and cyan focus color. Each tile reflects a very light tint of its icon. The side dock, search field and projected dialogs use the same glass finish. The search field takes no space until it is used: the driver says the name of an app, or holds the microphone on the app page to type. Results include pinned apps and appear in the same order as the full catalog. Closing the search returns to the previous part of the app grid.

## Order of the dock

Groups from below, where the hand rests, with a fine line between them:

1. **Where to go: Home, Back and Close.** Back goes one step back in the open app, and from its first page to the list of apps, never to another app. Close is red while an app is open and has a plate of its own.
2. **What to say: the microphone.** See [Voice search](NEWERA_LAUNCHER.md#voice-search).
3. **The music** while something plays.
4. **The apps:** the pinned ones, then the open ones, on the app page too, then suggestions. The app in front is always among those that are seen.
5. **What has come: the bell,** below the clock. It counts the notifications and opens them, see [Calls and notifications](NEWERA_LAUNCHER.md#calls-and-notifications). On a low screen the buttons become a little lower for it, never below 48 dp, and one place for an app always stays.

No button moves or vanishes: one that has nothing to do is dim. Up to 0.0.66 Close stood at the far end, where drivers did not find it, and Back was there only now and then, so the hand had to look for both.

Sizes are changed on the phone, and the car screen follows at once. See [Sizes on the car screen](NEWERA_LAUNCHER.md#sizes-on-the-car-screen).

Considered and rejected:

| Order | Why not |
|---|---|
| Home, microphone, close, Back | The one button that ends something stands between two that are used all the time |
| Home, microphone, Back, close | Home and Back belong together, but a place lies between them |
| Close at the far end, only while an app is open (until 0.0.66) | Safe from a wrong touch, but far from the driver and hard to find |
| Back that closes the app when held | Back is pressed all the time. Two meanings on one button confuse, and a finger that rests too long would end the navigation |

## Findings and decisions

| Earlier behavior | Improvement |
|---|---|
| Fixed 156 dp columns, 144 dp tile height and fixed margins | Calculate from the actual available launcher viewport, font scale and minimum touch target; cap column count and preserve scroll on compact screens |
| Pinned apps repeated in the visible grid | Partition by launcher component key while dock is visible; all admitted apps return in dashboard mode |
| Reordering after pinning depended on a duplicate grid item | Dock long-press exposes **Remove from dock** and move up/down; grid drag still supported |
| High-contrast but inconsistent green full-row selection and fixed surfaces | Restrained night-friendly gradient, native icons, matching press/hardware-focus states; no wallpaper or animated distractions on the car UI |
| Catalog reset to top on Home | Retain scroll position; provide opening feedback for dock app switches |
| The "Apps" title, clock and pinning hint took the top of the page (changed after 0.0.40) | The app grid starts at the top. The clock sits above the dock when there is room, always with English digits. The status line appears only for loading, errors and an empty list |
| App package changes primarily updated selected panel | Debounced catalog updates when apps are installed, changed, or removed |

## Second review — after 0.0.40

What the review was measured against:

- Google's [visual principles](https://developers.google.com/cars/design/design-foundations/visual-principles?hl=en) and [sizing](https://developers.google.com/cars/design/automotive-os/design-system/sizing?hl=en) for cars: touch targets of at least 76 dp, 24 dp for secondary text, contrast of 4.5:1, no moving text.
- The [U.S. DOT guidelines](https://www.transportation.gov/briefing-room/us-dot-releases-guidelines-minimize-vehicle-distractions): no more than two seconds of looking away at a time and twelve in total for one task.
- How CarPlay and Android Auto keep recently used apps in a dock that is always visible.

| Finding | Change |
|---|---|
| Names were 16 sp in boxes with outlines, icons came in every shape and size | No boxes. Icons share one outline and size; a bare symbol gets a plate. Names are 18 to 22 sp and icons up to 96 dp, as far as the page allows |
| The last row was cut off and the space below it wasted | The page always holds whole rows. When all apps fit, they grow to fill it. Scrolling settles on a whole row, and a thin bar shows that there are more |
| Alphabetical order put the calculator before the map | Navigation, phone, music and messages come first, by what Android and the apps declare. Everything keeps a fixed place, so the hand learns it |
| Free places in the dock were empty | While an app is open, up to three suggested apps below a thin line: the last one used, then those usually opened at this time of day. An app that stays keeps its place |
| Pausing music meant leaving the map | A music button in the dock with the album cover: one tap pauses or plays. It appears only while a player is active and there is room |
| Nothing showed which app is open, or whether a tap was received | A bar marks the open app, or Home on the app page. The tapped app stays lit while it opens |
| An app could be left, but not closed (changed after 0.0.44) | A red cross in the dock closes the app in front, like swiping it away from the recent apps of the phone, and shows the app page. The other open apps stay open. If Android does not close it, a line says so |
| An app that did not come left a black window without a word (changed after 0.0.45) | The app page stays with “Opening …” until the app is there. If the first way of starting it fails, NewEra tries a second one, and only then says so. The rules are the same as in NewEra Launcher, see [Opening apps](NEWERA_LAUNCHER.md#opening-apps) |
| Back stood dimmed on the app page, where it has nothing to do (changed back after 0.0.66) | Back was there only while it had something to do. A bar whose buttons come and go has to be read each time, so it is dim again and keeps its place |
| Errors and "Opening" moved the page or covered the map's instructions at the top | One message at the bottom, over the page |
| The dock menu had small rows and could not be used with the head unit's knob | A sheet with 72 dp rows that the knob can operate |

The suggested apps first stood in the dock on the app page too, where the same apps were already in the grid. They now appear only while an app is open, which is when they save a step. No app is shown twice.

Names stay below Google's 24 dp on most screens. At 24 dp, a 1280x720 screen would lose a row or most names would take two lines.

**What the dock learns.** The app keeps the last 200 openings on the car screen: the app's component name and the minute. They stay in the app's private storage, are excluded from backup and device transfer, and are never sent. Hold a suggested app and choose "Don't suggest" to keep it out.

Not included: reading notifications for badges, and a light theme for the day.

## Boundaries
This is NewEra's owned Android Desktop launcher, not the external panel provider's UI or the underlying Android applications. The embedded display engine, launch permission checks, Android Desktop ownership, and CarLife transport remain unchanged. No attempt is made to force Honda OEM full-screen or hide OEM safety overlays. Long press customization should only be used when parked; the app has no verified motion/park sensor.

## Verification
Unit tests validate viewport geometry and icon fit over compact, portrait, landscape and split sizes, text scales through 200%, contrast and catalog partition. CI compiles device tests and builds one signed production APK. Actual rendered UI and touch performance must still be validated on a real phone/head unit.

### Field checklist
- Honda e:NS1: portrait, OEM CarLife window, reverse camera overlay and return.
- Landscape and small split window: scroll to all apps, no horizontal clipping.
- Dock and catalog partition; pin/unpin/reorder, reopen app and Home; reload after uninstall.
- Head-unit rotary input: select offscreen row, navigate by direction, activate, Back and Home.
- Voice search in a map, a music app, a browser and a conversation, in the languages of the phone; no microphone permission; no internet; during a call.
- Large font, display cutouts, system bar reveal, app launch failures and reconnection.
- Compare launch latency, responsiveness and actual display ratios on hardware; no field measurements claimed.
