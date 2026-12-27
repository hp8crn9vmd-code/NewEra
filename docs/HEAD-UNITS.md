# Head units with their own rules

Most head units take the same stream. The ones here do not. NewEra recognises a head unit by what it says about itself: the firmware channel in `STATISTIC_INFO`, or the names in `HU_INFO`. No setting is needed.

**How well these rules are known.** They come from logs and reports of drivers of HeadSwap and HeadSwap Desktop. NewEra has tests that the rules are applied. It has not been driven in these cars, so a report from one of them is worth a lot: **Send log** in NewEra.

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
| Honda Vezel | `20832125` | The same | [ADR 0057] |
| VW Teramont Pro (CNS3) | `20082141` | The heartbeat goes on while another screen is shown | [ADR 0085] |
| Honda CR-V 6 (SEMIDRIVE X9) | `21580005` | A cover is sent twice, at most 16 KB. The picture uses the limited colour range, because the full range pulsed | [ADR 0067], [colour range] |

For all head units: each track has its own number, because some keep the first cover for tracks with the same number.

## A new rule

1. Take it from a log of that head unit, not from a guess.
2. Put a limit of the picture into `HeadUnitVideoLimits`, a behaviour next to the other `hu…` flags in `AaBridge`.
3. Add a test and a line here, with the source.

[ADR 0044]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0044-cn7-wait-hu-music-after-call.md
[ADR 0047]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0047-bonauto-20362105-small-video-packets.md
[ADR 0056]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0056-honda-20772122-idr-ceiling.md
[ADR 0057]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0057-toyota-desay-resume-on-music1.md
[ADR 0059]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0059-hyundai-cn7-sps-on-frame-rate-change.md
[ADR 0067]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0067-semidrive-x9-media-info-repeat.md
[ADR 0069]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0069-honda-20772122-idr-qp-cut.md
[ADR 0085]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0085-pause-heartbeat-dev-setting.md
[ADR 0092]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/adr/0092-lge-pivi-frame-limit-15k.md
[colour range]: https://github.com/YegorkaPomidorka/headswap/blob/main/docs/h264-color-range-headunit.md
