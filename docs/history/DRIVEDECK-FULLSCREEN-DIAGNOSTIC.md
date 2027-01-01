# DriveDeck full-screen window check

Local re-check on 9 November 2026; nothing was published.

## Observations

- After switching from the two Settings + Clock tiles to full-screen Settings, the old QA predicate failed the check on Android 13–16. Images captured before teardown: on API34 a black background with buttons, on API35/36 the Settings background with buttons but no content.
- The API33 and API35 logs contain a single Settings launch on the fullscreen child. There is no later Settings launch from a tile before teardown. The hypothesis of a competing automatic tile restore was not confirmed.
- A live API36 snapshot (`api36-live-07-activity-build38-qa40.txt`) shows Settings on the correct fullscreen display10, with the former display8 empty. Settings is `RESUMED`, `visible=true`, but `reportedDrawn=false`. The matching WindowManager dump shows the starting window, while the Settings surface itself is not yet shown. This proves correct placement and incomplete drawing at that moment.
- The saved main33 + QA34 on the same API36 also fail the old check (`api36-fullscreen-baseline33-qa34.txt`). So the failure cannot be attributed to the introduction of VDM. The Activity, TextureView, app launch and DriveDeck modification code has not changed since main33; the LOCAL wrapper calls the same create/resize/release.
- On API37 a visually complete Settings with both buttons was captured (`api37-vdm-dd-fullscreen-failed40.png`), which the old predicate wrongly rejected. Its sample grid had only 105 dark pixels against a threshold of 250, even though the text spanned 14 vertical bands.

The artifacts live outside Git: `artifacts/runtime-qa/0.6.0-vdm-local/` and `artifacts/runtime-qa/0.6.0-vdm/` in the project working directory.

## Fixing the check

The old test accepted the contents of the `AtomicReference` as soon as the Activity appeared. At that point it could still hold the previous two-tile frame. After a fixed one second it made a single check and stopped the session, even if Settings was still in the middle of a configuration transition.

The test now first verifies the actual fullscreen child, the Settings placement, and Android's confirmation that the visible Activity has drawn. It then requires two fresh parent-display frames with content. For a static UI, QA asks only its own consumer to redraw. The overall timeout stays at 20 seconds. An empty background with only floating buttons is not accepted: text must appear in at least five vertical bands, and light content in the right half is also checked. On failure, activity/window dumps are saved before the displays are released.

This is a QA change. No delays, relaunches or task moves were added to production.

## Re-run result

On API36, main42 + QA43 passed: Settings was fully drawn on the fullscreen child and fresh frames were received; a single real DOWN/UP on the floating "Home" button brought back the two DriveDeck tiles. The Settings screenshot was reviewed; in the post-Home capture, the first "What's new" window and the DriveDeck tutorial remained on top of both visible tiles. This is not passed off as a clean home screen.

Evidence: `api36-fullscreen-build42-qa43.txt`, `build42-qa43-sha.json`, `api36-build42-qa43-qa-drivedeck-fullscreen-proven.png`, `api36-build42-qa43-qa-drivedeck-home-proven.png` in the `0.6.0-vdm-local` directory. A passing API36 run does not replace re-checking API33–35 and VDM on API37.
