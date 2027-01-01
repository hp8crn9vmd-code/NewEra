# HeadSwap Desktop 0.6.13

Changes since 0.6.3:

- **CarLife audio and video are synchronized by capture and send time.** When the connection slows down, HeadSwap skips stale video and returns to a fresh keyframe. If the head unit itself delays the picture, you can set a separate offset for its model.
- **First launch takes three steps:** components, permissions and activation. HeadSwap and DriveDeck permissions are shown separately. In the last step you can activate the app over Wi-Fi, via Shizuku or from a computer, and finish setup right away.
- **More reliable activation and desktop restoration.** Fixed code entry in the app, replies from the notification, and the access re-check after reconnecting.
- **Street names on the instrument cluster and HUD** can be turned on separately. Long names are shortened for compatible head units, and cover art thumbnail delivery has been updated.
- **Phone screen control** is now a separate settings item. Duplicate navigation was removed from settings, and help opens from a small ⓘ icon.

Install HeadSwap over the existing version and activate access again. If DriveDeck **0.6.9 (334)** is already installed, there is no need to update it. [Installation and activation](https://github.com/SadykovIV/headswap_desk/blob/v0.6.13/INSTALL.md) · [Tests and measurements](https://github.com/SadykovIV/headswap_desk/blob/v0.6.13/docs/TESTING-0.6.13.md).
