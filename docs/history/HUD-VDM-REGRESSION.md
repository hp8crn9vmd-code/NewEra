# HUD after moving to the independent VDM display

A comparison with the working 0.5.1 (`e5c0bd6`) found no change in NAVI serialization over USB CarLife. The regression was found before the transport: the foreground reader still required the app's UID as the display owner, but the Android 17 VDM is created with a real shell owner. In the same reader, the package name for the Assist request was wrongly chosen by the display's UID. In addition, the shared physical-phone lock guard turned reading off even though the independent desktop kept guiding.

The fix separates two responsibilities. The authenticated VdmHostLink grants a process-local capability for the exact live display family; the ID, native Binder, group, current session and the current visible pane lease are checked before the request and after the callback. Android receives the name of the actual calling app, not the native display owner's name. No trust in all UID 2000 displays was added. The old separate shell helper for VDM is no longer selected.

While the physical phone is locked, only the confirmed independent group of the current HeadSwap-owned display is allowed. Display 0, foreign windows, hidden panes and replaced sessions are never read. The extracted data, the Yandex Maps/Navigator whitelist, notification permissions and the user's HUD setting are unchanged.

Checks: a unit regression confirms that closing and reopening a pane invalidates the previous capability before a late result arrives; VdmRuntimeProbe gained five checks for native ownership, retirement and PIN. The ownership checks were completed in the later VDM matrix. Real Assist in Yandex on Samsung is confirmed below; output to a physical Honda remains a required, unfinished check.

## Samsung build 46: actual source and CarLife confirmed

`artifacts/0.6.0-local/samsung-vdm/hud46-logcat.txt`: under a real PIN lock, the foreground reader switched to activation, produced a maneuver and sent NAVI_NEXT_TURN_INFO with action 1/2, nextTurn 3 and a distance of 2000. The receiver visibly showed "right, 2.0 km", matching the current Yandex Navigator. Music metadata was also observed. This is a positive test of the real app and USB CarLife on Samsung, not an artificial navigation fixture.

Output to a physical Honda instrument cluster has not been tested yet. Distance changes while driving are also not claimed from a static route on a stationary phone.
