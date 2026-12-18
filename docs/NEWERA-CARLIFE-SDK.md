# NewEra: CarLife protocol from CarLifeProtocolSDK

NewEra starts from HeadSwap Desktop 0.6.13 (`SadykovIV/headswap_desk` at `a421819`). The task was to keep the app and
remove its own CarLife protocol code, using `com.github.hp8crn9vmd-code.CarLifeProtocolSDK:carlife-engine:v1.0.0`
instead. The rest of the app was kept as it was, apart from the new identity (`com.newera.desk`, "NewEra").

## Removed from the app

| HeadSwap Desktop file | Replaced by |
| --- | --- |
| `Protocol.kt` (`Ch`, `Msg`, `Wire`, `FrameParser`, `InnerAssembler`, `DataReassembler`, `DeviceInfo`, `Msgs`, `FeatureConfig`, `Hex`, `AnnexB`) | `carlife.phone.protocol.*`, `carlife.phone.video.AnnexB` |
| `Proto.kt` (`PbWriter`, `PbReader`, `Schemas`, `PbText`, `CarlifeTouch`) | `carlife.phone.protocol.*` (`TouchEvent` for `CarlifeTouch`) |
| `Handshake.kt` (`Handshake`, `HuAuth` with an embedded RSA private key, `OutCmd`) | `carlife.phone.session.Handshake`, `carlife.phone.security.HuAuth`; the key is gone |
| `ProtocolHandshake.kt` | `carlife.phone.session.ProtocolHandshake` |
| `link/wifi/HotspotBeacon.kt` (`HotspotBeacon`, `LanIface`, `BeaconCodec`) | `carlife.phone.transport.*` |
| `Tcp6Ports`, `InnerCodec`, `BadInnerHeader`, `LinkSetupException`, `readInners` in `link/MultiSocketTransport.kt` | `carlife.phone.transport.*` (`InnerCodec.readAll`) |
| `NaviTurnInfo`, `NaviField6` in `aa/AaMeta.kt` | `carlife.phone.protocol.NaviTurn`, `NaviField6` |
| Message codes in `aa/AaAudio.kt` (`CarlifeAudio`) and `link/CarTransport.kt` | `MsgType`, `Channel`, `Module` constants |

Kept in the app, because the SDK has no equivalent with the same contract:

- `CarLifeSession.kt`: the app's orchestration of one connection (desktop video delivery, Android Auto bridge, cluster
  hints, thermal and bitrate policy). It now builds and parses every message with the SDK.
- `link/StreamTransport.kt`, `link/MultiSocketTransport.kt` (`Tcp6Listener`): socket I/O with the app's video
  freshness check (`sendVideoFragment`) and audio deadlines (`sendTimed`). Framing and the per-socket codec are the SDK's.
- `CarLifeFps.kt`: the user's FPS setting on top of `VideoPlan.chooseFps`, and the app's 10 fps floor.

The tests of the removed code (`ProtocolTest`, `ProtocolHandshakeTest`, `HotspotBeaconTest`, 64 tests) were removed
with it; the SDK has its own tests of the same code. All other unit tests pass, apart from
`NavigationHintTest.usesTheUpcomingManeuverWhenTheInstructionPreviewsASecondTurn`, which also fails on unmodified HeadSwap Desktop 0.6.13.

## Behavior differences

| | HeadSwap Desktop | NewEra |
| --- | --- | --- |
| RSA challenge of the head unit | Answered with a private key embedded in the source | Answered only when the build carries a key (`CARLIFE_HU_AUTH_KEY` / `-Pcarlife.huAuthKey`); otherwise no answer, as when signing fails |
| CarLife 2.0 challenge | `randomValue` starting with `2.0;` | Baidu's condition: `2.0;` followed by a non-empty value |
| Invalid outer header on USB / debug TCP | Parsing stops for the rest of the session | The SDK skips to the next valid header and logs the number of bytes skipped |
| Declared length on a wireless data socket | Up to 8 MiB | Up to 4 MiB (`InnerAssembler.MAX_STREAM_DECLARED`) |
| Wireless beacon bound to the car's network | `bindNetwork` inside the beacon | `socketFactory` that binds each socket, sweep off |
| Protocol log text produced by the SDK | Russian | English (`<3 bytes JPEG>`, `invalid length on channel ...`) |

None of these was checked in a car. Before a release, test at least one USB head unit, one wireless head unit and one
head unit with the RSA challenge (with a key in the build).
