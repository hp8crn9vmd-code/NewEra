# Projected screens and phone calls

## NewEra Phone

Since 0.0.66 the phone of the car screen is an app of its own. The order of its pages follows what people know from their phones; the look is NewEra's: smoked glass on black, the corners of the launcher's bar, its ice blue for what is open, and its themes Dark and Night.

![Recent calls, contacts, the keypad and an incoming call](ui/car-phone.png)

**Strengths, kept and made stronger**

| Strength | Made stronger |
| --- | --- |
| A call is answered and ended on the car screen while the map stays in front | The caller is named, with a picture or initials and the kind of number. Mute, hold, a second call, joining two calls, tones and the choice of the speaker came with it |
| The phone is one tap away on Home and in an open app | Saying “Call Sara” leads there too. Nobody is called without a tap |
| Large targets | Rows are 72 dp high, keys at least 62 dp also on an 800 × 480 screen. A list scrolls, and letters beside a long one lead through it |
| Knob and keys of the car work | Every page, sheet and the call itself can be used with them |

**Weaknesses, and what changed**

| Weakness | Change |
| --- | --- |
| It was a keypad and nothing else: no names, no recent calls, no favorites | Five pages, one bar: Favorites, Recents, Contacts, Keypad, Voicemail |
| The keypad took half of the screen all the time | It is shown on its own page only. All others use the whole width |
| A digit was typed when the finger left the key, and a touch that broke off lost it | It is typed when the finger lands. Held, 0 is the plus |
| A number had to be known by heart | Search by a part of a name or number, in Arabic and Latin letters. The keypad finds names by the letters on its keys, and 0501… also finds +966 501… |
| Missed calls could not be found among the others | **All** and **Missed** above the list, and a filter for incoming, outgoing and unknown callers. Calls of one person in a row are one line |
| A wrong or old call stayed for ever | **Edit** deletes one call or all of them, after a question |
| Bluetooth for calls stood deep in the settings, as a button that came and went | A card on the home page of NewEra, a page **Phone calls** in the settings, and a line on every page of the phone in the car, as long as calls are not heard there |
| Whoever liked their own phone app had no choice | **Settings → Phone calls → Phone app in the car**, or the **…** button in the car. The default phone app of the phone never changes |
| The lists could stay empty when the phone had just started | NewEra asks again by itself |

**What it leaves to the phone**

- Blocking a number and marking a missed call as seen: Android allows that to the default phone app only, and NewEra does not want to replace yours.
- An emergency number is dialled on the phone, where Android asks to confirm it.
- Voicemail is called, not listed. Android gives the messages of a provider to the default phone app only.

These open-source phone apps were read for it. NewEra's code is its own: [Fossify Phone](https://github.com/FossifyOrg/Phone), [Fossify Contacts](https://github.com/FossifyOrg/Contacts), [Secure Dialer](https://github.com/Secure-Phone-apps/Secure-Dialer), [Seca](https://github.com/arditore/Seca), [NovaDial](https://github.com/dhilipmpms/NovaDial), [ConnectYou](https://github.com/you-apps/ConnectYou). [RivoPhone](https://github.com/user-grinch/RivoPhone) publishes no source, so only its pictures were looked at.

## The review of 2267118

This review used the two screenshots in this repository and the code at NewEra revision `2267118`. The call and audio paths were compared with the reference projects below.

### NewEra Launcher

| Finding | Change |
| --- | --- |
| Six stable cards make locations easy to remember. The map and phone are within reach for drivers seated on the left. | Keep their position and equal target sizes. Use clearer outlines on those two cards and restrained icon-based tints elsewhere. |
| Icons and long names compete for room on low displays. | Adapt icon size, label placement and line count to the card's dimensions. |
| The open-app dock preserves context. Its empty hint provided no action and took up room. | Give the dock its own dark surface and remove the hint. Reserve space for controls in compact layouts and keep the open-app list scrollable. |
| The phone card opened the default dialer on a child display. Android Telecom still managed the call on the handset. | Open the shared NewEra Phone panel from the default card. The dock has a phone shortcut while using an app or browsing the catalog. Custom cards still work. |

### Android Desktop

| Finding | Change |
| --- | --- |
| The app grid fits whole rows to its viewport, and Home restores the previous scroll position. | Keep both behaviors. Add quiet tile surfaces to define the touch targets, with visible press and focus states. |
| The left dock is predictable. Phone access depended on finding the right app and the Close button was missing from the rotary focus model. | Add a dedicated Phone calls button and put both Phone and Close in the rotary focus order. Reserve room for the new control when sizing the dock. |
| App names appear before their icons finish loading. The icon pass also reapplied the same catalog metadata. | Update visible icons after loading. Reapply the catalog when its entries or roles changed. Skip app suggestions when the dock has no space for them. |

### Reference projects and call routing

| Reference | NewEra behavior |
| --- | --- |
| HeadSwap observes calls through Android and uses Telecom for call controls. It reports call state to VW CNS2 Delphi and VW CNS3 20082122. [HeadSwap at d2d0d56](https://github.com/YegorkaPomidorka/headswap/tree/d2d0d56) | Observe call state for the active SIMs when a session begins. Retain the latest state until the CarLife module list and receiver identification are ready. Send state transitions to those two receiver profiles without reading caller numbers, contacts or the call log. |
| HSD observes Android audio mode, retains the playback mix during a call and sends fresh media when there is audible PCM. [HSD at 1cc8cd3](https://github.com/hp8crn9vmd-code/HSD/tree/1cc8cd3) | Keep the playback mix open, clear waiting media in CarLife and CarLink, and wait for audible data before transmission resumes. The call transition does not issue a media PLAY command. |
| HeadSwap Desktop separates phone signaling from the media transport and provides the Delphi call notifications. [HeadSwap Desktop at a421819](https://github.com/SadykovIV/headswap_desk/tree/a421819) | Android Telecom places and answers calls. Android's Bluetooth hands-free profile carries call audio and microphone input. The USB media capture remains playback-only. |

The account-linked copies of [HeadSwap at 9d7d052](https://github.com/hp8crn9vmd-code/headswap/tree/9d7d052) and [HeadSwap Desktop at a421819](https://github.com/hp8crn9vmd-code/headswap_desk/tree/a421819) were also reviewed.

## Setup and hardware check

1. On the handset, grant **NewEra → Settings → Phone calls → Phone call permissions** and **Contacts and recent calls**. Reconnect projection if the permissions were granted after starting the session.
2. Pair the vehicle in Android Bluetooth settings and enable **Phone calls** for the vehicle. This also applies when CarLife projection is connected over USB.
3. Open **Phone** in NewEra Launcher or **Phone calls** in Android Desktop. Check an outgoing call and each incoming-call action while another projected app is open. Check both SIMs where available.
4. Verify that both callers can hear one another using the car speakers and microphone. Disconnect Bluetooth during a call and verify the handset route. Repeat after reconnecting projection and verify media resumes when the player produces sound.
5. Check the compact layouts and rotary navigation, plus native call notifications on each supported VW receiver.

Completed PCM reads now require one packet allocation instead of two. During the interruption the recorder drains its mix without allocating media packets. Compare launch time, CPU and battery use on the same handset and receiver to measure the overall performance difference.
