# Android Desktop UI / UX review — 0.0.23

## Findings and decisions

| Earlier behavior | Improvement |
|---|---|
| Fixed 156 dp columns, 144 dp tile height and fixed margins | Calculate from the actual available launcher viewport, font scale and minimum touch target; cap column count and preserve scroll on compact screens |
| Pinned apps repeated in the visible grid | Partition by launcher component key while dock is visible; all admitted apps return in dashboard mode |
| Reordering after pinning depended on a duplicate grid item | Dock long-press exposes unpin and move up/down; grid drag still supported |
| High-contrast but inconsistent green full-row selection and fixed surfaces | Restrained night-friendly gradient, native icons, matching press/hardware-focus states; no wallpaper, animated distractions or ads on the car UI |
| Catalog reset to top on Home | Retain scroll position; provide opening feedback for dock app switches |
| App package changes primarily updated selected panel | Debounced catalog updates when apps are installed, changed, or removed |

## Boundaries
This is NewEra's owned Android Desktop launcher, not the external panel provider's UI or the underlying Android applications. The embedded display engine, launch permission checks, Android Desktop ownership, CarLife transport, Reserve session admission, and Start.io controller remain unchanged. No attempt is made to force Honda OEM full-screen or hide OEM safety overlays. Long press customization should only be used when parked; the app has no verified motion/park sensor.

## Verification
Unit tests validate viewport geometry and icon fit over compact, portrait, landscape and split sizes, text scales through 200%, contrast and catalog partition. CI compiles device tests and builds one signed production APK. Actual rendered UI and touch performance must still be validated on a real phone/head unit.

### Field checklist
- Honda e:NS1: portrait, OEM CarLife window, reverse camera overlay and return.
- Landscape and small split window: scroll to all apps, no horizontal clipping.
- Reserve zero: only supported Maps and Phone in catalog; no Pro pins/panels.
- Reserve positive: dock and catalog partition; pin/unpin/reorder, reopen app and Home; reload after uninstall.
- Head-unit rotary input: select offscreen row, navigate by direction, activate, Back and Home.
- Large font, display cutouts, system bar reveal, app launch failures and reconnection.
- Compare launch latency, responsiveness and actual display ratios on hardware; no field measurements claimed.

## Head-unit review based on NewEra 0.0.29

The review followed Android Desktop from display ownership through the catalog, pinned apps, panel selection, app launch, and the return from a child window. It covered touch and rotary input, the Basic catalog, split windows, and empty and failed catalog states. The repository's historical CarLife captures establish the layout context. Current layout measurements come from the launcher policy and its tests.

| Finding | Correction |
|---|---|
| A selected panel or a retry added a fixed row above the app grid. A short viewport could lose most of its scroll area. | Put panel and retry actions in the same scrollable catalog as apps. Short layouts place app labels beside their icons. The heading and clock yield to the controls as the viewport shrinks. |
| Dock icons gave little context, and Back was available on Home. | Show dock labels when they fit, keep native accessibility labels on small receivers, and identify the open app with a distinct state. Back is available while opening or using an app. Home keeps its position. |
| Dock controls were in a touch popup outside the rotary modal path. | Use the desktop's hardware-aware dialog for pinning, unpinning, and reordering. The dialog owns Back while it is open. |
| The same text field carried loading, empty, and launch messages. Returning Home or refreshing could overwrite feedback. | Track catalog results separately from temporary launch feedback. Show reload for an empty or failed catalog, and make the app's opening or failure visible over either the catalog or the child window. |
| A failed new launch could discard a visible app. A queued Back could outlive its target. | Keep the foreground app when the new launch fails before dispatch and the previous task is still confirmed in front. Discard Back if the task request or surface changed before the command ran. |
| A batch of rotary detents rebuilt the catalog targets and moved the viewport for each detent. | Resolve the group against one set of targets and scroll only once to reveal the final selection. |

The viewport tests cover narrow, portrait, wide and split dimensions, including 200% font scaling. The Android `desktop-catalog` probe draws the native catalog, checks the focus stroke, and verifies that the dock dialog captures hardware Back. Its two screenshots are saved in the test device's NewEra cache. The `desktop-knob` probe also checks the projected frames and input to the separate app window. Physical validation still needs a parked head unit to verify daylight readability, touch calibration, OEM overlays and the receiver's rotary mapping.

## Closing car apps

Once an Android Desktop app opens, the dock offers **Close all** on both the app screen and Home. The confirmation explains that the shared car window can hold multiple apps. Android closes those tasks when NewEra releases its child display. The CarLife desktop stays connected, and the next launch creates a fresh app window. Use Home for a quick return to the catalog while keeping the apps open. A rotary controller can reach Close all from the catalog and cancel the confirmation with Back.

## Phone and car workflow refinements

- The phone home page places connection settings before the compact reserve card. The card presents time and access level, and optional notification guidance is available under App permissions.
- A failed reward request offers Ad help. The user can copy the redacted report or copy it and open the Start.io support form. The action opens the form for the user to review and submit.
- On short car displays with sufficient width, Back, Home and Close all move to a bottom row. Tall narrow catalogs can show a third line of an app name. Launcher entries that use a qualified identifier as their label show its final segment and retain the full accessibility label.
- App launch errors are available in the catalog until dismissed or an app opens successfully. If a different app remains visible, the temporary banner clears after five seconds and Home exposes the saved error.
- NewEra displays its phone and Android Desktop controls in English. The earlier [Arabic localization draft](localization/arabic/README.md) is available for future work.

## Follow-up review of the car screen

| Workflow | Strength | Problem observed | Improvement |
|---|---|---|---|
| Back, Home, Close all | Home preserves the child window. Closing requires confirmation and returns to the catalog. | On short receivers, the new Close all button moved Back and Home from the side to the bottom. The glyph and label in each bottom control also appeared far apart. | Pick navigation placement from the viewport before any app opens. Reserve the third slot on the bottom bar and align icons above labels. The bottom order is Back, Home, Close all. Give Close all a distinct foreground and disable the controls while closing. |
| App catalog and errors | App labels adapt to the viewport, and the catalog keeps a record of the last error for recovery. | Inserting an error as the first tile changed the position of every app. An error shown while browsing also forced the scroll back to the first row. | Use the same header space as the clock for a recovery button when the header has room. In a compact catalog, append the error after the apps. Keep stable app IDs and leave the scroll position alone. |
| Reload and empty state | Reload gives the driver a way to recover from an empty or failed catalog. | Reload moved ahead of cached apps and disappeared while retrying. Compact layouts could show Reload without a visible reason. | Keep Reload after the apps. Leave it in place as a disabled Loading apps tile while retrying and show the reason on compact screens. |
| Pins and the rotary controller | Pins give one-tap access and the rotary controller can reach offscreen apps and dialog controls. | Touch could begin a drag when the empty dock was hidden on a compact receiver. | A long press on an app opens Pin to dock directly when the dock is hidden. Keep drag and scroll for the visible dock, and retain hardware Back in the pin dialog. |

The compact bottom bar fits at least three 76 dp targets on supported short viewports and gives the remaining height to the app catalog or window. Extremely narrow receivers use the side controls and their available target size. Test coverage checks control positions before opening, during use, and after closing. It also checks error recovery without a scroll reset, the loading state of Reload, and pinning with the dock hidden.

A parked physical receiver remains necessary to measure daylight readability, verify touch calibration, and see how the interface behaves with the car's controls and overlays.
