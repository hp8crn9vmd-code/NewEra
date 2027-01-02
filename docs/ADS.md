# Ads and the Drive Reserve

Ads are shown by [Unity LevelPlay](https://unity.com/products/mediation) on the phone only. While it has no banner, one of Adsterra can take the place, see [The banner of Adsterra](#the-banner-of-adsterra). The code is in `android/app/src/main/java/com/headswap/desk/reserve` and `dex/ReservePanel.kt`.

## Rules

| Rule | Value |
| --- | --- |
| Hours at the beginning | 6, once, counted from the first trip |
| A video | adds 6 hours, up to 30 |
| No internet or no video to watch | 2 hours in advance when less than 2 are left. Until a video has paid them back there are no more for 24 hours |
| Hours in advance | come off the next videos: after one advance the next video adds 4 hours instead of 6. A video always adds at least 2; what is still owed comes off the one after it |
| The count | runs on whether or not the phone is in the car |
| A running trip | is never cut off; after a stop of less than an hour it starts again. Once 3 hours have gone by without any time left only a stop of less than 10 minutes, such as a loose cable, still counts as the same trip |

- Nothing of the ad packages starts before the user allowed ads. The manifest takes away their automatic start and the permission for interest topics.
- Personal ads are a question of their own, asked after ads were allowed, and a switch under **Settings → Drive Reserve**. Until the person says yes, NewEra answers "no" to every network (`setGDPRConsent(false)`, `setCCPA(true)`). That is allowed and costs ads: several networks do not answer then. In both cases the networks receive technical data such as the model of the phone, its advertising ID and its network address.
- Videos and the banner are shown only on the home page, while no car is connected or being connected. No connection starts behind a video.
- The banner stands at the bottom of the screen and the page ends above it. The place opens only when an ad has come. LevelPlay asks for the next banner only while this one can be seen. It stays while the page is left for up to ten minutes and is gone as soon as the car is involved. When none comes, NewEra asks again after 30 seconds, and after four attempts every two minutes.
- After a drive one ad may fill the screen of the phone, see [The ad after a drive](#the-ad-after-a-drive).
- Hours in advance are offered once ads are allowed, when the phone is offline or the service has no video, does not answer or refuses.
- Debug builds ask for no ads and count no time.

## What keeps the count honest

There is no server and no account, so the phone itself has to keep the count. The rules are in `ReservePolicy.kt`, and `ReservePolicyTest` tries each of these ways around them.

| Attempt | What happens |
| --- | --- |
| Remove NewEra or clear its data | The count goes on. The same numbers stand in Android's settings (`newera_drive_time`), which outlive the app |
| Copy the record of another phone, or change it | It carries a seal that fits one phone only. A record that does not fit proves that the first hours were used: 0 hours |
| Change the date | Nothing changes until the phone restarts. After that the date counts as well, but it can only take hours away |
| Set the date back and restart | The time the phone ran is written down every 5 minutes while NewEra is open or active, and is taken off all the same. When the network tells the date, the time in between is too |
| Set the date ahead to get the next hours in advance | The wait goes by the time the phone ran and by the date of the network only |
| Go offline or block the ads | 2 hours in 24 hours, and the next video pays them back |
| Stop NewEra during a trip, or drive only short trips | The last sign of a trip is at most 5 minutes old, and the time gone by without hours adds up |
| Copy the app's data to another phone | It is left out of backups and transfers |

- The record is written as soon as NewEra may stay activated; without that permission the running activation writes it while no car is connected. It holds numbers only: the hours, two moments and the seal. It is never sent. `adb shell settings delete global newera_drive_time` removes it.
- `device_check.py` removes and installs NewEra on real Android 13, 15 and 17 and compares the count.
- Not prevented, because only a server could: a factory reset, a rooted phone, deleting the record from a computer, a changed build of this open source code, and older versions, which count by their own rules.

## Identifiers

| What | Value |
| --- | --- |
| App key | `2afec8cc5` |
| Banner `NewEra_Banner` | `pjfh9aldwym6pvrt` |
| Rewarded video `NewEra_Rewarded` | `iepszj5a0kz9t9n2` |
| Ad after a drive `NewEra_Interstitial` | `9psavsay4fkrcz43` |

They are in `PhoneAds.kt` and `TripAd.kt`, are part of every APK and are not secret.

## Networks

A network shows ads in NewEra only when three things are there: its adapter is part of the APK, it is active for this app in the LevelPlay dashboard with an instance for the ad unit, and the network itself has approved the app. When one is missing, LevelPlay leaves the network out without a word.

| Network | In the APK | What to know |
| --- | --- | --- |
| ironSource Ads | part of the LevelPlay SDK | Ended: Unity [announced](https://unity.com/products/ironsource-ads-sunset) that it delivers no ads after 2026-12-31. LevelPlay itself goes on |
| Unity Ads | `unityads-adapter` | |
| InMobi | `inmobi-adapter`, since 0.0.64 | Runs as a bidder: its placements need **Audience Bidding** with the partner **Unity LevelPlay** |
| Adster | no | Its adapter is built on Google's ad package, which ends the app at its start without the AdMob or Ad Manager **App ID** of the account in the manifest. That ID comes from Adster |

On 2026-12-31 the settings that LevelPlay sent to the app held instances of **Unity Ads and ironSource only**. InMobi and Adster were not among them, although both had been added to the account: a network also needs an instance for each kind of ad under **Setup → Instances → NewEra → the network**, switched on and in the mediation group.

On 2027-01-01 the owner added the two instances of **InMobi**, and the check of the same hour found them in the app: one for the banner, one for the video, the adapter verified and the SDK of InMobi started. No ad came from InMobi yet. Its dashboard still shows the app as *Pending Review*, without a link to the app, and the payment profile is empty.

The same day a **banner from Unity Ads came and was seen on the home page** (`ads-config`, Android 15, 840 × 131). The eleven other requests of that check were answered with 509. So the app key, the ad units, the adapters and the page are right, and what is missing is ads: more networks with an instance, an app that is approved and live in a store, and people who allow personal ads.

Adster (adster.tech) is a custom network in LevelPlay and has nothing to do with Adsterra (adsterra.com). Its package `com.adstertech:customadapter-ironsource` brings Google Mobile Ads, Meta Audience Network and Amazon Publisher Services along, which would collect data as well and more than double the ad code. It is left out until its App ID and placement IDs are known and the project owner agrees to those companies.

To add a network: the adapter and its SDK in `android/app/build.gradle.kts`, its privacy policy in `ReservePanel.choosePolicy`, and a look at what its packages add to the merged manifest. `device_check.py probes --probe ads-config` on Android 15 then says whether the adapters are found, what comes when a banner is asked for, and, with the debug build, for which networks and kinds of ads the account has instances for this app.

InMobi brings the picture loader Picasso. Its provider starts with the app and only remembers the app's context: it opens no connection and reads nothing, and InMobi needs it for its ads. So the first rule above still holds.

While the page of a banner loads on the phone, Android's browser component asks Google Play services for fonts. Android ties the two together for that time: if Google Play services is updated or restarted in just these seconds, Android may end NewEra too. That happened once in a check on Android 13. Banners load only on the phone page and never while the car is connected, so no drive can be cut off by it.

## The ad after a drive

An ad that fills the screen of the phone (*Interstitial* in LevelPlay). The rules are in `TripAdPolicy.kt`, the code is `TripAd.kt`, and `TripAdPolicyTest` tries each rule.

| Rule | Why |
| --- | --- |
| After a drive of at least 10 minutes, a short stop included | A loose cable or a quick try is no drive |
| From 5 minutes to 2 hours after its end | A connection that broke on the road is back long before, and later the next drive may be the reason why NewEra is opened |
| At most once in 24 hours | An ad counts from the moment it opens, whatever the network does with it |
| Not within an hour after a video | Whoever watched one has seen enough |
| Only on the home page, with nothing over it, 3 seconds after the last touch | An ad that opens under a finger is tapped by mistake |
| Never while a car is connected, or is being connected, or is joined to the phone by Bluetooth | Somebody still sits in it. Without the permission for nearby devices NewEra cannot know about Bluetooth, and the other rules stand alone |

- It is asked for only when all of that is true, so that no network searches for nothing.
- It adds no hours, and a connection waits until it is closed, as with a video.
- It follows the same switch as all ads and has one of its own under **Settings → Drive Reserve → Ad after a drive**. Whoever allowed ads before there was this kind is asked once.
- The log calls it `ads: after a drive`.

## The banner of Adsterra

While LevelPlay has no banner, one of [Adsterra](https://adsterra.com/) takes its place at the bottom of the home page. It is a fallback and never stands beside the other one: as soon as LevelPlay has a banner again, Adsterra's is taken away. The code is `Adsterra.kt`, `WebBanner.kt` and `ReservePanel.loadSpare`.

- Adsterra is not among the networks of LevelPlay and has no package for apps, only codes for pages. So `WebBanner` shows a page that holds the code of the unit *Banner 320x50* and nothing else, under the address of NewEra's own site, for which the unit was made. NewEra 0.0.13 showed the same unit in the same way. What it earns is counted in the dashboard of Adsterra.
- No written rule of Adsterra about its banners inside an app was found. Its blog [speaks of websites and mobile apps](https://adsterra.com/blog/adsterra-malvertising-prevention-techniques/). The project owner decided for it and can ask the support of Adsterra.
- The code comes from others and changes without NewEra, so it gets a picture and a tap and nothing more: no function of NewEra, no file, camera, microphone or place, no window, message or download. It leads out only into the browser and only after a tap on it. When the process of the page dies, NewEra goes on.
- It follows the same switch as all ads, and has one of its own under **Settings → Drive Reserve → Banner from Adsterra**. Whoever allowed ads before 0.0.67 is asked once, because Adsterra was not among the networks then.
- Without **Personal ads** it gets no cookies across sites.
- It is asked at most every 5 minutes, and never on an emulator: visits from tests are false ones. So no check has ever seen a real ad of Adsterra. `phone-pages` tests `WebBanner` with pages of its own.
- The code of the unit is fixed in the app. Adsterra changes the domains of its codes from time to time; a new one needs a new release.

## When no ads come

**Settings → Drive Reserve → Why is there no ad?** says it in words and opens the test page of LevelPlay ("Test the networks"), which lists every network with its adapter and its instances and loads an ad of each. The page works from the next start of NewEra on, because LevelPlay wants to know about it before it starts. The row shows the last answer of the ad service about the video and about the banner, and the log holds all of them in lines that begin with `ads:`. A banner that came is logged with its network.

| Answer | Meaning |
| --- | --- |
| `video · came`, `banner · came` | An ad is there |
| `not asked yet` | The home page has not asked: the car is involved, the setup is not finished, the service has not started, or there is no room for a video |
| `video · 509`, `1024` or `1058`, `banner · 509` or `606` | The networks were asked and have no ad right now. If that never changes, look at the three conditions under Networks |
| `video · 626` | The ad unit is unknown: compare it with the dashboard |
| `start · …` | The service refused the app: compare the app key, and see whether the app and the account are approved |
| `video · no answer`, `banner · no answer` | The service did not answer within 45 seconds, for example behind an ad blocker |
| `520` | The phone has no internet |

**Test ads.** An app that is in no store gets few live ads, and the test page then answers "no fill" although everything is set up. Test ads come on a phone that LevelPlay knows: **Why is there no ad? → Test the networks** shows the advertising ID of the phone and copies it. Enter it in the dashboard under **Test devices**. For ironSource Ads, test mode is switched on for the app in its own settings as well. The ID is read on that tap only and is neither kept nor logged.

Never tap live ads yourself. Register your own phone as a test device first, and leave it there: the list concerns that phone only, everyone else gets live ads.
