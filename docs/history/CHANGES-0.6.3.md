# HeadSwap Desktop 0.6.3

Changes since 0.6.0:

- **Simpler activation and restoration.** Wi-Fi, Shizuku and computer activation are on one screen. Added preparation for restoring the desktop after a USB reconnect without an external Wi-Fi network on Android 17, with separate consent during activation.
- **Better touch response.** Android Desktop and DriveDeck coalesce stale moves so they don't pile up in the queue.
- **Clearer first launch.** Sequential steps: components → permissions → activation. A clean install selects DriveDeck and offers to install the required component.
- **Easier Wi-Fi pairing.** The code can be entered right away in the app or the notification; both belong to the same attempt. Improved port discovery and reactivation with a saved pairing.
- **Updated menus and statuses.** Activation moved to settings; the home screen shows the versions of the app and components. Connection buttons reflect the session state, the false "Desktop not ready" status was fixed, and the extra permanent ADB button was removed.
- **DriveDeck updated to build 334.** Added a separate screen for its permissions, used for the track title and cover art in the music widget.
- **Phone display control is off by default.** Updates keep your previous choice.

**Activate HeadSwap again after updating.** There is no need to uninstall apps or reset settings. For the music widget, grant notification access to DriveDeck · HeadSwap specifically.

The release contains both APKs, instructions for Android 13+, activation commands for Windows and macOS, and the DriveDeck patches. [Installation and activation](https://github.com/SadykovIV/headswap_desk/blob/v0.6.3/INSTALL.md).
