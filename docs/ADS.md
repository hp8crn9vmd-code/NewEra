# Ads and drive time

Ads are shown by [Unity LevelPlay](https://unity.com/products/mediation) on the phone only. The code is in `android/app/src/main/java/com/headswap/desk/reserve` and `dex/ReservePanel.kt`.

## Rules

| Rule | Value |
| --- | --- |
| Hours at the beginning | 6, once, counted from the first trip |
| A video | adds 6 hours, up to 30 |
| No internet or no video to watch | 2 hours in advance when less than 2 are left. Until a video has paid them back there are no more for 24 hours |
| Hours in advance | come off the next videos: after one advance the next video adds 4 hours instead of 6. A video always adds at least 2; what is still owed comes off the one after it |
| The count | runs on whether or not the phone is in the car |
| A running trip | is never cut off; after a stop of less than an hour it starts again |

- Nothing of the ad packages starts before the user allowed ads. The manifest takes away their automatic start and the permission for interest topics.
- NewEra answers "no" to the use of interests (`setGDPRConsent(false)`, `setCCPA(true)`). The ad networks still receive technical data such as the model of the phone, its advertising ID and its network address.
- Videos and the banner are shown only on the home page, while no car is connected or being connected. No connection starts behind a video.
- The banner stands at the bottom of the screen and the page ends above it. The place opens only when an ad has come. LevelPlay asks for the next banner only while this one can be seen.
- Hours in advance are offered once ads are allowed, when the phone is offline or the service has no video, does not answer or refuses.
- The hours are kept on the phone. A changed date does not change them until the phone restarts.
- Debug builds ask for no ads and count no time.

## Identifiers

| What | Value |
| --- | --- |
| App key | `2afec8cc5` |
| Banner `NewEra_Banner` | `pjfh9aldwym6pvrt` |
| Rewarded video `NewEra_Rewarded` | `iepszj5a0kz9t9n2` |

They are in `PhoneAds.kt`, are part of every APK and are not secret.

## When no ads come

**Settings → Drive time** shows the last answer of the ad service about the video and about the banner, and the log holds all of them in lines that begin with `ads:`.

| Answer | Meaning |
| --- | --- |
| `video · 509`, `1024` or `1058`, `banner · 606` | The networks were asked and have no ad right now |
| `video · 626` | The ad unit is unknown: compare it with the dashboard |
| `start · …` | The service refused the app: compare the app key, and see whether the app and the account are approved |
| `video · no answer`, `banner · no answer` | The service did not answer within 45 seconds, for example behind an ad blocker |
| `520` | The phone has no internet |

Never tap live ads yourself. Register your own phone as a test device in the LevelPlay dashboard first, and leave it there: the list concerns that phone only, everyone else gets live ads.
