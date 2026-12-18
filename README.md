# NewEra

NewEra puts the apps of an Android phone on a car head unit with **Baidu CarLife**: a separate desktop appears on the
head unit, its touches go to the phone, and the phone keeps its own home screen. USB and wireless CarLife are supported.
Package `com.newera.desk`, Android 13+.

NewEra is HeadSwap Desktop 0.6.13 with its CarLife protocol layer removed and replaced by
[CarLifeProtocolSDK](https://github.com/hp8crn9vmd-code/CarLifeProtocolSDK) (`carlife-engine` v1.0.0). The desktop,
DriveDeck and DeX profiles, activation, cluster/HUD hints and self-update come from HeadSwap Desktop unchanged apart from
the new identity. [What was replaced and why](docs/NEWERA-CARLIFE-SDK.md).

## CarLife protocol: from the SDK only

Everything on the CarLife wire comes from the library, and the app holds no copy of it:

| Area | SDK package |
| --- | --- |
| Channels, message types, inner/outer headers, framing and resync | `carlife.phone.protocol` (`Channel`, `MsgType`, `Wire`, `FrameParser`, `InnerAssembler`) |
| Protobuf bodies, MD_INFO, media and navigation messages, log rendering | `carlife.phone.protocol` (`Msgs`, `PbReader`, `PbWriter`, `Schemas`, `PbText`, `TouchEvent`) |
| Handshake sequences, protocol version acceptance | `carlife.phone.session` (`Handshake`, `ProtocolHandshake`) |
| Head-unit authentication | `carlife.phone.security.HuAuth` |
| Annex-B / SPS handling, Baidu video plan | `carlife.phone.video` (`AnnexB`, `VideoPlan`) |
| Wireless discovery (beacon, probe responder), TCP6 ports and per-socket codec | `carlife.phone.transport` (`HotspotBeacon`, `LanIface`, `Tcp6Ports`, `InnerCodec`) |

The app keeps what is not protocol: its session orchestration (desktop video delivery, Android Auto bridge, cluster
hints), and the USB/TCP socket writers with their freshness and audio-deadline queues.

## Head-unit authentication key

HeadSwap shipped a private RSA key inside its source. NewEra ships none. CarLife 2.0 head units (`2.0;<random>`
challenge) need no key. For head units that use the RSA challenge, build with your own authorized key:

```sh
CARLIFE_HU_AUTH_KEY="$(cat key.pem)" ./gradlew :app:assembleRelease   # or -Pcarlife.huAuthKey=...
```

The key goes into `BuildConfig` Base64-encoded and is installed with `HuAuth.configure` when the service starts. Never
commit it. Without a key the phone does not answer an RSA challenge, and the head unit decides whether to continue.

## Build

JDK 17+, Android SDK with platform 37 and Build Tools 37. The CarLife engine comes from JitPack.

```sh
cd android
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

The release signing properties are read from `~/.android-keys/newera-release.properties`. More details (instrumented
probes, DriveDeck patching) are in [BUILDING.md](BUILDING.md); the documents under `docs/` describe HeadSwap Desktop
0.6.13, from which NewEra was made.

## Compatibility

- **New package.** NewEra installs next to HeadSwap Desktop, not over it, and updates itself only from
  [NewEra releases](https://github.com/hp8crn9vmd-code/NewEra/releases).
- **Profile SDK v1 unchanged.** The component API (`com.headswap.desk.component.api`, the `DESKTOP_COMPONENT` action and
  its meta-data keys) keeps its names, so profile APKs built for HeadSwap Desktop are found by NewEra.
- **DriveDeck needs a rebuild.** The DriveDeck companion now binds to `com.newera.desk`; a DriveDeck patched for
  HeadSwap Desktop (code334) does not connect to NewEra. Rebuild it with `tools/drivedeck-companion` and sign it with
  the same key as NewEra.
- **Content encryption.** As in HeadSwap Desktop, head units that require CONTENT_ENCRYPTION are reported in the log but
  not served; the SDK's encryption runs only inside its own session class, which this app does not use yet.

## Origin and license

- **YegorkaPomidorka**: author of [HeadSwap](https://github.com/YegorkaPomidorka/headswap), the source of the USB
  transport and of HeadSwap Desktop's original CarLife support.
- **SadykovIV**: author of [HeadSwap Desktop](https://github.com/SadykovIV/headswap_desk), the base of this app
  (revision `a421819`, release 0.6.13).
- **RotkivKiv**: author of the DriveDeck launcher; `tools/drivedeck-companion` adapts it.
- **CarLifeProtocolSDK**: the phone-side CarLife protocol engine.

GPL-3.0, see [LICENSE](LICENSE). The CarLife SDK is GPL-3.0 as well.

---

**بالعربية:** NewEra هو HeadSwap Desktop 0.6.13 بعد حذف طبقة بروتوكول CarLife الخاصة به واستبدالها بمكتبة
CarLifeProtocolSDK. الحزمة الجديدة `com.newera.desk`، ولا يحتوي الكود على مفتاح RSA؛ يُمرَّر المفتاح وقت البناء عبر
`CARLIFE_HU_AUTH_KEY`.
