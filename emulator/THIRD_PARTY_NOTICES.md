# Third-party references and dependencies

This directory does not contain proprietary OEM firmware, OEM applications, vendor SDKs, signing credentials or research archives.

## CarLife

The CarLife receiver comes from [HSD HeadUnit Emulator 0.6.0](https://github.com/SadykovIV/HSD-HeadUnit-Emulator/tree/2c125d801e582b48083d9deabc642ec59d23f454), which was extracted from [Carlife_on_box](https://github.com/SadykovIV/Carlife_on_box), by SadykovIV and their contributors, under Apache-2.0. The original attribution is kept in `NOTICE`. That project names these references:

- [CarLife-MD-Lib](https://github.com/Doris-duo/CarLife-MD-Lib/tree/b3cc871f7c5c4b41947a3c512caee76624eaffd9): Apache-2.0 in the inspected source. Used as a protocol reference.
- [Apollo DuerOS mirror](https://github.com/milesking/apollo-DuerOS/tree/6a07419818f46aadda34c5f55e63d4a1fc8136ef): Apache-2.0 in the inspected source. CarLife headers and protobuf descriptions informed the wire format.
- [HeadSwap](https://github.com/YegorkaPomidorka/headswap): GPL-3.0. Used to compare protocol behavior.
- [AOSP](https://source.android.com/): Android USB accessory, HID keyboard and display/input documentation.

## ICCOA CarLink

The receiver in `app/src/main/java/com/newera/emulator/iccoa/` was written for this project. No vendor SDK is included or needed. Its message formats follow [CarLinkPro](https://github.com/hp8crn9vmd-code/CarLinkPro), the library NewEra uses on the phone side. [touareg-iccoa](https://github.com/luanqibazao0123-bot/touareg-iccoa) (GPL-2.0) was read to confirm how a car behaves; no code was copied from it.

The unit tests load `carlinkpro.jar` from NewEra's own copy of the library. It is not part of the APK.

## Android application

The application uses [Chaquopy](https://chaquo.com/chaquopy/)/CPython, the Python [cryptography](https://github.com/pyca/cryptography) package with its bundled dependencies, CFFI, pycparser and AndroidX. Their license information accompanies the packages.

`tests/fixtures/smoke-640x360.annexb` and `app/src/main/assets/demo.mp4` are generated test pictures. They contain no recorded display.

## Trademarks

Baidu CarLife, ICCOA, CarLink and other product names identify compatibility targets. Their owners do not sponsor or endorse this project.
