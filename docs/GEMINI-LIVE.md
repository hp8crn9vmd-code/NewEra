# Gemini Live on the car screen

NewEra hosts Google's own Gemini home-screen widget on the Android Desktop (car screen). Its **Live** button starts Gemini Live directly; Android has no public intent for that.

## How it works

1. **Setup (phone, once).** Settings → Options → *Gemini widget on car screen*. Android asks once to allow NewEra to create widgets. If Gemini offers several widgets, pick one with a Live button. The car card can also open this setup on the phone.
2. **Tap on the car screen.** Widget taps are redirected to the phone display (`GeminiWidget.PhoneLaunchContext`), so the car keeps its map and Live's audio goes through the car.
3. **Live detection.** The existing notification listener (`ClusterNavigationListener`) passes Gemini notifications to `GeminiLive`. Live's ongoing call-style notification marks the session (`GeminiLivePolicy.isLiveNotification`). Its own Hold/Resume/End actions appear as large buttons under the widget.
4. **Dim phone.** When a new Live session starts during a car session and *Dim phone during Gemini Live* is on (default), NewEra returns to the front after 1.8 s and shows its existing black curtain (`PhoneScreenIdleController.showNow`). The phone stays unlocked and awake; double-tap wakes it as before. The user's dim/panel settings still decide what happens.

Requirements: notification access for NewEra (already used for navigation hints), and *Phone screen control* enabled for the curtain.

## Manual test

1. Grant notification access, enable phone screen control, connect to the car.
2. Bind the widget from Settings. The car desktop shows it above the app grid.
3. Tap Live on the car screen. Gemini Live opens on the phone, not on the car.
4. After about 2 s the phone shows the black curtain; Live keeps listening and answering. Log: `GEMINI LIVE: session=true`, `returning phone to dimmed screen`, `phone curtain=true`.
5. Use Hold/End on the car screen. End removes the controls.
6. Double-tap the phone: the curtain lifts.

**Known risk:** if a Gemini version stops Live when it leaves the foreground, turn off *Dim phone during Gemini Live*; the widget and car controls still work.
