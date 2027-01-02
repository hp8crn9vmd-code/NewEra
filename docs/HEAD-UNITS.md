# Head units with their own rules

Most head units take the same stream. The ones here do not. NewEra recognises a head unit by what it says about itself: the firmware channel in `STATISTIC_INFO`, or the names in `HU_INFO`. No setting is needed. The settings of a whole car are the last part of this page.

**How well these rules are known.** They come from logs and reports of drivers of HeadSwap and HeadSwap Desktop. NewEra has tests that the rules are applied. It has not been driven in these cars, so a report from one of them is worth a lot: **Send log** in NewEra.

## The size that a head unit asks for

Without a choice by the person, and for a car without known settings, NewEra draws the size that the head unit asks for when it connects, and fills it to the edge. Most ask for their whole screen. Some ask for the size of the window in which CarLife stands at that moment, and never again when it grows. The automatic size of DriveBridge Emulator for tablets is such a case: it asks for the area between its buttons, a low strip on a tablet that lies on its side, and after **Full screen** the picture stays a strip with black above and below. NewEra cannot see this, as nothing tells it. What helps: connect while the window fills the screen, choose a fixed size in the head unit, or choose one in NewEra under **Settings → Picture → Resolution**. **Settings → Your car** shows the size that was asked for.

## Limits of the picture (`HeadUnitVideoLimits`)

| Head unit | Channel | What happens without the rule | Rule | Source |
|---|---|---|---|---|
| Mazda Connect 2, China | `20622111` | A message above about 16 KiB stops its USB | ≤ 1.5 Mbit/s, frames in pieces of 15 000 bytes, small covers | HeadSwap Desktop |
| Mitsubishi Outlander (Bon-Auto) | `20362105` | The bottom of the picture breaks into blocks | ≤ 1 Mbit/s, frames in pieces, small covers | [ADR 0047] |
| Range Rover Evoque (LGE Pivi) | `21110001` | Blocks, or the end after 12 s without a picture | Frames above 15 000 bytes are not sent; 500 down to 150 kbit/s; coarser key frames | [ADR 0092] |
| Honda XR-V | `20772122` | A key frame of 605 KiB resets its USB | ≤ 6 Mbit/s; no key frame above 580 000 bytes; less bitrate from 450 000 bytes on, also after a reconnection | [ADR 0056], [ADR 0069] |

## Behaviour (`AaBridge`)

| Head unit | Known by | Rule | Source |
|---|---|---|---|
| Hyundai Elantra CN7 | product `wp_cn7cpe_cn` | After a call the sound waits for the head unit, 5 s at most. After the reversing camera the decoder gets its headers again, and only then | [ADR 0044], [ADR 0059] |
| Toyota RAV4, bZ4X, Venza (Desay) | `21050015`, `21050016`, `21050023` | Music that NewEra paused for the radio plays again when the driver returns to CarLife | [ADR 0057] |
| Honda Vezel | `20832125` | The same. The car has no volume knob: two fingers at the right edge of the screen change the volume. It plays sound about 0.5 s late, so while a video plays the picture waits 500 ms | [ADR 0057], [ADR 0038], [ADR 0088] |
| Kia Seltos | `20032131` | The handset button on the wheel (`LAUNCH_MODE_PHONE`, sent twice) is one press of Call. After reverse the head unit gets key frames at once, 0.5 s and 1.2 s later | HeadSwap, h672 |
| VW Teramont Pro (CNS3) | `20082141` | The heartbeat goes on while another screen is shown | [ADR 0085] |
| Honda CR-V 6 (SEMIDRIVE X9) | `21580005` | A cover is sent twice, at most 16 KB. The picture uses the limited colour range, because the full range pulsed | [ADR 0067], [colour range] |

For all head units: each track has its own number, because some keep the first cover for tracks with the same number.

## Your car (`CarPreset`)

The list of cars and their settings is HeadSwap's: the size of the picture, the rate of the music (32 kHz for Hyundai and Kia) and the values of the Honda CR-V 2026 (30 frames on an even grid, limited colours, at most 6 Mbit/s over Wi-Fi).

Two cars of BYD come from elsewhere. Neither has been tried with NewEra yet:

| Car | Source | What NewEra does |
|---|---|---|
| BYD Qin PLUS DM-i 2023, entry-level DiLink 4.0 | The [tested hardware](https://github.com/andersonlucasg3/dilink-auto-android#tested-hardware) of DiLink-Auto: 1280 × 800, H.264 up to 1080 lines, Wi-Fi at 2.4 GHz | 1280 × 800 with at most 30 frames, for CarLife through [NewEra Emulator](../emulator/README.md) on the car. Over [CarLink](CARLINK.md) the car names its size itself |
| BYD Song, from November 2015 | Baidu's own code for head units gives it the channel `20211100` | The name at the top of the list for this head unit, no settings |

**NewEra never names a car that the person did not choose.** The channel and the name in `HU_INFO` tell the head unit, not the car: a Hyundai Elantra has a board that calls itself IX35, and `2008…` is in Volkswagen and in Jetta. The page says "Head unit recognised" or "Which car is it?" instead. A choice belongs to the head unit it was made for (`CarChoices`), so in a rented car the own one is neither shown nor used.

**Whose settings count**, in this order:

1. The person's choice for this head unit under **Settings → Your car**. "Another car" is a choice too: no settings of a car, whatever the head unit says.
2. Those known for a channel that was only ever seen in one model: `20832125` Honda Vezel, `20582118` Citroen C5 X, `20022179` Hyundai Elantra 7, `20022161` and `20022162` Hyundai Tucson NX4c, `21050015` Toyota RAV4 2025, `21050016` Toyota bZ4X, `21070007` Toyota Corolla Cross.
3. Otherwise none. NewEra does not guess: a wrong size can end the connection. The list of cars begins with those seen with this head unit.

**Which size counts**: the one chosen under Picture, then the one of the car, then the one the head unit asks for. A size this phone does not encode is passed over. A head unit that asks for more than 1920 × 1080 gets the same shape within that limit.

Not the same as in HeadSwap:

- HeadSwap shows the name of the car it takes the head unit for, and the person applies its settings. NewEra uses the settings of the channels under 2 at once and shows no name.
- A size that HeadSwap merely has by default (1280 × 720) is not in the list. There the head unit decides.
- The upright Hyundai Tucson NX4c has 960 × 1152 in HeadSwap, and NewEra sends it a picture of that size since 0.0.67. Nobody has reported yet how it looks there.
- The Tiguan L Pro has a window of 2240 × 976. NewEra sends the same shape as 1920 × 836, which that head unit stretches (h529).

## A new rule

1. Take it from a log of that head unit, not from a guess.
2. Put a limit of the picture into `HeadUnitVideoLimits`, a behaviour next to the other `hu…` flags in `AaBridge`.
3. Add a test and a line here, with the source.

[ADR 0038]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0038-desktop-two-finger-volume.md
**Calls.** Most head units know from their own Bluetooth that the phone rings. A VW Tharu (`20082122`) opens its microphone for a call only after the phone has told it over the cable ([ADR 0045]), so NewEra does that there. Which others need it can only be found out in the car: if the other side does not hear you, set **Settings → Calls and Bluetooth → Tell the head unit about calls** to **Always** and send the log.

[ADR 0045]: https://github.com/YegorkaPomidorka/headswap/tree/main/docs/adr
[ADR 0044]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0044-cn7-wait-hu-music-after-call.md
[ADR 0047]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0047-bonauto-20362105-small-video-packets.md
[ADR 0056]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0056-honda-20772122-idr-ceiling.md
[ADR 0057]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0057-toyota-desay-resume-on-music1.md
[ADR 0059]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0059-hyundai-cn7-sps-on-frame-rate-change.md
[ADR 0067]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0067-semidrive-x9-media-info-repeat.md
[ADR 0069]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0069-honda-20772122-idr-qp-cut.md
[ADR 0085]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0085-pause-heartbeat-dev-setting.md
[ADR 0088]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0088-video-hold-for-hu-audio-buffer.md
[ADR 0092]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0092-lge-pivi-frame-limit-15k.md
[colour range]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/h264-color-range-headunit.md
