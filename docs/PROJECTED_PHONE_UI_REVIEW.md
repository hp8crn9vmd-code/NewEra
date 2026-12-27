# Projected screens and phone calls

This review used the two screenshots in this repository and the code at NewEra revision `2267118`. The call and audio paths were compared with the reference projects below.

## NewEra Launcher

| Finding | Change |
| --- | --- |
| Six stable cards make locations easy to remember. The map and phone are within reach for drivers seated on the left. | Keep their position and equal target sizes. Use clearer outlines on those two cards and restrained icon-based tints elsewhere. |
| Icons and long names compete for room on low displays. | Adapt icon size, label placement and line count to the card's dimensions. |
| The open-app dock preserves context. Its empty hint provided no action and took up room. | Give the dock its own dark surface and remove the hint. Reserve space for controls in compact layouts and keep the open-app list scrollable. |
| The phone card opened the default dialer on a child display. Android Telecom still managed the call on the handset. | Open the shared NewEra Phone panel from the default card. The dock has a phone shortcut while using an app or browsing the catalog. Custom cards still work. |

## Android Desktop

| Finding | Change |
| --- | --- |
| The app grid fits whole rows to its viewport, and Home restores the previous scroll position. | Keep both behaviors. Add quiet tile surfaces to define the touch targets, with visible press and focus states. |
| The left dock is predictable. Phone access depended on finding the right app and the Close button was missing from the rotary focus model. | Add a dedicated Phone calls button and put both Phone and Close in the rotary focus order. Reserve room for the new control when sizing the dock. |
| App names appear before their icons finish loading. The icon pass also reapplied the same catalog metadata. | Update visible icons after loading. Reapply the catalog when its entries or roles changed. Skip app suggestions when the dock has no space for them. |

## Reference projects and call routing

| Reference | NewEra behavior |
| --- | --- |
| HeadSwap observes calls through Android and uses Telecom for call controls. It reports call state to VW CNS2 Delphi and VW CNS3 20082122. [HeadSwap at d2d0d56](https://github.com/YegorkaPomidorka/headswap/tree/d2d0d56) | Observe call state for the active SIMs when a session begins. Retain the latest state until the CarLife module list and receiver identification are ready. Send state transitions to those two receiver profiles without reading caller numbers, contacts or the call log. |
| HSD observes Android audio mode, retains the playback mix during a call and sends fresh media when there is audible PCM. [HSD at 1cc8cd3](https://github.com/hp8crn9vmd-code/HSD/tree/1cc8cd3) | Keep the playback mix open, clear waiting media in CarLife and CarLink, and wait for audible data before transmission resumes. The call transition does not issue a media PLAY command. |
| HeadSwap Desktop separates phone signaling from the media transport and provides the Delphi call notifications. [HeadSwap Desktop at a421819](https://github.com/SadykovIV/headswap_desk/tree/a421819) | Android Telecom places and answers calls. Android's Bluetooth hands-free profile carries call audio and microphone input. The USB media capture remains playback-only. |

The account-linked copies of [HeadSwap at 9d7d052](https://github.com/hp8crn9vmd-code/headswap/tree/9d7d052) and [HeadSwap Desktop at a421819](https://github.com/hp8crn9vmd-code/headswap_desk/tree/a421819) were also reviewed.

## Setup and hardware check

1. On the handset, grant **NewEra → Settings → Sound → Phone call permissions**. Reconnect projection if the permissions were granted after starting the session.
2. Pair the vehicle in Android Bluetooth settings and enable **Phone calls** for the vehicle. This also applies when CarLife projection is connected over USB.
3. Open **Phone** in NewEra Launcher or **Phone calls** in Android Desktop. Check an outgoing call and each incoming-call action while another projected app is open. Check both SIMs where available.
4. Verify that both callers can hear one another using the car speakers and microphone. Disconnect Bluetooth during a call and verify the handset route. Repeat after reconnecting projection and verify media resumes when the player produces sound.
5. Check the compact layouts and rotary navigation, plus native call notifications on each supported VW receiver.

Completed PCM reads now require one packet allocation instead of two. During the interruption the recorder drains its mix without allocating media packets. Compare launch time, CPU and battery use on the same handset and receiver to measure the overall performance difference.
