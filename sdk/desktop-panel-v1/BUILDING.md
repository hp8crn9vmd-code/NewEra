# Building and using HeadSwap Profile SDK v1

This is a standalone Android library for **HeadSwap Desktop 0.5.1** profiles (also used by NewEra), compatible with the 0.5.0 host preview. The AAR contains `ProfileContract`, `ProfileSession`, `ProfileNowPlaying` and the generated Binder interface. The library adds no permissions, Activities or services to the developer's manifest. The profile APK is signed by its author.

## Building the AAR

JDK 17 and Android SDK Platform 37 are required. `JAVA_HOME` points to the JDK and `ANDROID_HOME` to the SDK. From the repository root, run

```sh
./android/gradlew -p sdk/desktop-panel-v1 assembleRelease testDebugUnitTest
```

On Windows use `android\gradlew.bat`. The output is `sdk/desktop-panel-v1/build/outputs/aar/headswap-profile-sdk-release.aar`. To build without network access you can add `--offline` if Gradle, Android Gradle Plugin 9.4.1 and the test dependencies are already downloaded. Building the SDK on its own needs no host APK, signing keys, phone or AVD.

**Prebuilt AAR.** Copy the file from the ZIP into `app/libs/` of the profile project. If you built the AAR yourself, rename it to `headswap-desktop-profile-sdk-v1-dev.aar` for the example below. Add to `app/build.gradle.kts`

```kotlin
dependencies { implementation(files("libs/headswap-desktop-profile-sdk-v1-dev.aar")) }
```

**Gradle module from source.** Declare `com.android.library` version `9.4.1` in your project's plugin settings, include the module in `settings.gradle.kts` and add the dependency to the app. Here `../headswap_desk` is your local copy of the repository.

In `settings.gradle.kts`

```kotlin
include(":desktop-panel-sdk")
project(":desktop-panel-sdk").projectDir = file("../headswap_desk/sdk/desktop-panel-v1")
```

In `app/build.gradle.kts`

```kotlin
dependencies { implementation(project(":desktop-panel-sdk")) }
```

Use only one dependency option. The AIDL stubs are already in `classes.jar`. If you previously copied `IDesktopPanelSession.aidl` into the app, delete that copy before adding the library. The minimum Android version is API 33.

## Getting the session

Declare the profile Activity as described in the [SDK guide](README.md). Get the current session in `onCreate`. In `onNewIntent`, replace it entirely, including the standalone-launch case.

```java
private ProfileSession session;

@Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    session = ProfileSession.from(getIntent());
}

@Override protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    session = ProfileSession.from(intent);
}
```

Import `com.headswap.desk.component.api.ProfileSession`. The public named constants are in `ProfileContract` in the same package. After a regular launch from the system launcher, `from` returns `null`. The standalone UI and the profile's own settings can keep working.

When the user taps a shortcut, call `session.requestLaunch(componentName)` with an exact public `MAIN`/`LAUNCHER` Activity, or `session.openCatalog()` to open the host catalog. Before showing the buttons, check `session != null` and `canLaunchApps()` / `canOpenCatalog()`. A `true` result means the host accepted the request for processing. `false` is possible after the session is revoked, for an unsuitable target, and when the Binder is lost. The host re-checks the signer, UID, target component and current window. Do not keep the Binder between launches and do not pass it to other processes. A regular Intent can come from any app and does not prove the sender's identity.

## Your own shell and bottom bar

A profile can draw its own desktop, dock, favourites and menu in a regular Android Activity. To have a separate host-managed maps window placed over it, add **both** logical flags to that Activity.

```xml
<meta-data android:name="com.headswap.desk.component.DASHBOARD" android:value="true" />
<meta-data android:name="com.headswap.desk.component.PROFILE_CHROME" android:value="true" />
```

When `session.canUseProfileChrome()` is available, send the UI state in a single `setDashboardLayout(musicVisible, musicOnRight, targetVisible, dockHeightPx)` call. The first two arguments set the music area's visibility and side. When the area is shown, it takes 30% of the width. Over the remaining area the host places an app, for example a navigator. The last argument reports the measured height of the author's dock in pixels of the Activity's display. The host starts at 39 dp, accepts zero for auto-hide, and limits the space taken to the smaller of 128 dp and 20% of the height (96 dp up to NewEra 0.0.66). Work on a background thread and send only state that changed. If the call returned `false` while opening, repeat the **latest** state once the window appears.

For your own home screen, favourites list, shade or your own input fields, pass `targetVisible=false`. The author's Activity gets the whole area again. Then pass `true` to bring back the app that is already open. Focus and input inside the author's fields are handled by the Android IME. The commands `sendDashboardAction(ProfileContract.DASH_BACK)`, `DASH_NAVIGATION` and `DASH_PHONE_TOGGLE` are meant for taps on the visible dock. The host checks for an active session and picks the controlled window itself. Arbitrary key codes, text for another app's window and display IDs cannot be passed to these methods. When opening your own home screen, save the state you need with `setDashboardLayout`. `openCatalog()` refers to the host's own catalog.

The choice of navigation app is stored by the profile author. On a tap in your own list, call `requestLaunch(componentName)` with an exact exported `MAIN/LAUNCHER` Activity or its public alias. For your own shell, requesting an app with `singleTask` is allowed. An app that is already open on the phone then continues on the head unit. Regular single-window panels still use apps with an independent task. With no target set, `DASH_NAVIGATION` leads to the shared catalog. When the author's panel is fully covered by an app, the control commands are blocked. You can expand your own UI again through `setDashboardLayout`.

## Current track and playback control

A music panel declares access to the media capability with the following element inside **its Activity**. If it is already present for the author's shell, there is no need to duplicate it.

```xml
<meta-data android:name="com.headswap.desk.component.DASHBOARD" android:value="true" />
```

When choosing the profile, the user decides separately whether to share current track information with it and whether to allow the player buttons. A new installation and existing trust in the signature do not by themselves grant this capability. The host app must have system access to media sessions, for example through its already configured notification access. The panel APK needs no Android permissions.

While the music area is open, poll the SDK on a worker thread, for example once every two seconds. Move updates of your own UI to the main thread. Stop the timer and clear the track when the area is hidden, the Activity finishes, or you get `null`. Cover art is optional even for an available track.

```java
if (session != null && session.canUseMedia()) {
    ProfileNowPlaying track = session.getNowPlaying();
    // When track == null, show an empty state. Otherwise
    // getTitle(), getArtist(), isPlaying() and getArtwork() are available.
}
// Run on a tap in the panel, also on a worker thread.
boolean sent = session != null && session.sendMediaCommand(ProfileContract.MEDIA_PLAY_PAUSE);
```

`MEDIA_PREVIOUS`, `MEDIA_PLAY_PAUSE` and `MEDIA_NEXT` apply only to supported actions of the current local player. A `false` result means the command was not sent. On every call the host checks the UID, signature, selected profile, consent and the visibility of its music area. Cover art is returned as a scaled-down copy of up to 192 × 192 pixels. The image and labels are meant for the current frame. If you need a live navigator, the host places its window in a separate area of the projection.

## Reserved for microphone and voice channel

`CAP_MICROPHONE_INPUT` and `CAP_VOICE_CHANNEL` denote two separate possible features. The current SDK has no commands for them. `canUseMicrophone()` and `canUseVoiceChannel()` return `false`. `supports(bit)` accepts a single implemented bit. Zero, a combination of several bits, and unknown or reserved bits give `false`, even if the sender included them in the mask.

A future implementation will require separate user consent for a specific session and audio source. Before transfer, the host will negotiate the stream direction, format, microphone owner, audio focus and the priority of the current voice operation. On lock, head unit disconnect or permission revocation, the host stops capture, closes the channel and invalidates the granted access. Audio content is never written to reports. Navigation hints and media player metadata remain separate capabilities. Declaring the bit alone does not enable recording or audio transfer.

[Building your own APK from the unpacked SDK](DEVELOPER-GUIDE.md). The kit also contains the library's own sources: `./gradlew -p sdk-source assembleRelease testDebugUnitTest`.
