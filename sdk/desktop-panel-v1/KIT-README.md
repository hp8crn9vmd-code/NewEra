# HeadSwap Profile SDK v1 for Android

[Full developer guide](DEVELOPER-GUIDE.md) · [Example of your own desktop](STARTER.md).

Building requires JDK 17 and Android SDK Platform 37. To test on a head unit, you need [HeadSwap Desktop 0.5.1](https://github.com/SadykovIV/headswap_desk/releases/download/v0.5.1/HeadSwap-Desktop-0.5.1.apk) (or NewEra) and a phone running Android 13+. The kit contains the session SDK as an AAR, the matching sources with tests, AIDL, three example APKs in source form and the Gradle Wrapper. Profile API v1 is also supported in HeadSwap Desktop 0.5.0.

To create **your own** independent project, unzip the archive, open a terminal in its root and run:

```sh
python3 tools/new_profile.py ../RouteBoard --package org.example.routeboard --mode routeboard --name "My desktop"
cd ../RouteBoard
./gradlew :app:assembleDebug
```

On Windows, use `py -3` and `.\gradlew.bat`. The APK is `app/build/outputs/apk/debug/app-debug.apk`. Install it, stop projection and choose your name in the **Profile** list on the app's home screen. Confirm the publisher and connect the head unit.

You can build the ready-made variants from the SDK root without the generator:

| Gradle task | Result |
| --- | --- |
| `:app:assembleStarterDebug` | Starter desktop: a full-screen launcher with its own catalog and dock, a real app window and a music panel |
| `:app:assembleExampleDebug` | Demo panel: a minimal Activity, a launch request and a size check |
| `:app:assembleCarbridgePreviewDebug` | HeadSwap music panel: media and user consent. The Gradle variant name is historical; this is a standalone HeadSwap example. |

`libs/headswap-desktop-profile-sdk-v1-dev.aar` can also be added to an existing project. To build just the library with tests: `./gradlew -p sdk-source assembleRelease testDebugUnitTest`. See `LICENSE` for distribution terms.
