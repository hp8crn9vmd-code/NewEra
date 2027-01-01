# Settings in sections (0.6.0)

The user's latest decision from November 9 replaces the previously chosen nested sections. Settings are on a single scrolling screen. Keys and saved values don't change; the only availability exception is the temporarily disabled notification shade on the head unit.

| Section | Contents |
|---|---|
| Video settings | Resolution and custom size, DPI and custom DPI, bitrate and custom bitrate, per-app DPI fix; phone display control, screen-off method and timer |
| Audio | Audio output to CarLife, automatic music resume, access status |
| Notifications on the head unit | An inactive switch and a message about the temporary shutdown |
| Instrument cluster and HUD | Prompts, navigator notification settings, link to HeadSwap access, music explanations |
| App permissions | A button that opens the only nested page, permissions, and an overall status |
| HeadSwap Desktop components | Installing and updating components; DriveDeck and CarBridge are listed one after another, without a component switcher |
| Maintenance | Run the initial setup again and send the log |

On the permissions page, a green check means access is granted and a red cross means it isn't. Icons are accompanied by text and an accessible description of the state. Tapping a row opens the real system request or activation; the icon itself never toggles a permission. The state refreshes when you return. The display-over-other-apps permission stays in the list but isn't required while the shade is disabled.

After the initial setup is complete, "Grant app permissions" opens activation only: Wi-Fi with code entry in the app or notification, computer commands, or whichever method is available for the selected profile. Initial setup and component installation buttons no longer appear in this section. Running the wizard again is available as a separate button in settings.

The screen-off method and timer remain visible with their saved values even when display control is off. The home screen keeps the connection, profile and connection type. Back from permissions returns to the previous position in the sections, and the next Back returns to the home screen. Recreating the Activity keeps the page and scroll position.

The shade is disabled at the model, overlay, gateway and component capability levels; an old saved `true` does not open it. Activation notifications on the phone, the HUD prompt listener and music info keep working. DriveDeck 333 receives no capability and does not intercept the tap for the shade.

Checks of the updated behavior are recorded in [TESTING-0.6.0.md](TESTING-0.6.0.md) with the actual build. The previous sections matrix remains history, not a check of the new screen.
