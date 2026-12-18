# HeadSwap Desktop 0.6.0 media pipeline

## What the logs showed

All three provided logs used USB AOA. They contain series of reconnects after EIO/ENODEV read and write errors. Such entries confirm the channel dropped, but on their own they do not distinguish a bad cable from the head unit closing the channel. Short repeated sessions contain frames of around 600–800 KB. Sending one such frame can delay the data that follows.

In the old transport, the queue counters decreased before a frame had actually finished writing. Because of this, the bitrate controller did not see a large frame stuck inside `write`. Audio packets were limited by message count, which allowed several seconds of stale audio to accumulate. PCM used the buffer read time, and the original timestamp was then lost in the bridge.

## Changes

- The USB and wireless transports account for a video frame until `write/flush` completes, including the time of an unfinished write. The controller sees channel pressure even when no further frames are queued yet.
- A single-frame budget was introduced for compatibility with the 600 KiB buffer of the reference native CarLife receiver. An oversized frame is not sent in arbitrary pieces. The bitrate is lowered, the bridge requests a new key frame and does not send dependent P-frames until it arrives. This is a compatibility safety budget, not a claim about every head unit's buffer size.
- The user sets the maximum bitrate in Mbit/s. The frame rate drops dynamically under a sustained queue and recovers after a quiet interval. Head unit and overheating limits are kept. What changes is the rate at which frames are fed to the encoder; arbitrary H.264 reference frames are not dropped.
- PCM time is computed from the `AudioRecord` frame position and `AudioTimestamp` on a monotonic timeline. When the hardware timestamp is unavailable, a continuous sample counter remains.
- The capture PTS of the native video buffer is preserved through GL and the FPS gate to the encoder and transport. Internal video and PCM measurements use a monotonic timeline; the CarLife field units remain different: VIDEO is in seconds, PCM DATA in milliseconds. This was verified in the mobile Baidu CarLife 8.8.2 app, not inferred from a third-party sample. Static repeats get a new monotonic timestamp; a vendor's foreign timeline has explicit fallback diagnostics. AudioRecord ring buffer overflow is accounted for, so a long read pause does not leave all subsequent audio expired.
- Captured PCM keeps its capture time all the way to CarLife. Data older than the 150 ms interactive budget is dropped before queuing and right before writing. INIT, PAUSE, STOP, commands and video frames are not limited by the audio data deadline. This limits data age; it is not a playback delay.
- On reconnect, the new capture gets a new counter. The old generation cannot send audio or STOP into the new session.
- Diagnostics expose the age of an unfinished video write, the number of pending video bytes and the number of expired PCM packets. Audio data is never written to the log.

The virtual desktop stream still uses a single encoder. Swapping the positions of DriveDeck's built-in windows does not by itself require decoding and re-encoding another app's finished video.

## Cover art and playback

`MEDIA_INFO` now carries the cover art from the selected local player's media session. A bounded JPEG image is used, respecting the CarLife limit. Unchanged cover art is cached. Track changes, player changes and cover art disappearing are handled. Display depends on the capabilities of the specific instrument cluster; the emulator receiving the packet does not confirm that the car supports the image.

Automatic playback has its own toggle. In "HeadSwap access" mode, once the picture and audio channel are ready, the selected paused local media session that supports PLAY is resumed. Cold-starting a player without a session and auto-resume in the separate Shizuku backend are not implemented yet. Another player that is already playing is not replaced. Pausing when the activated HeadSwap channel is lost stays on regardless of autoplay.

## Limits of the checks

The open CarLife SDKs examined contain no universal confirmation of the moment a frame is shown or PCM is played through the speakers. So removing queues and timestamp errors is not treated as proof of perfect sync on every head unit. The head unit's decoder delay, its audio buffer, Bluetooth, and the player's internal sync are checked separately.

The field units were verified independently of the original HeadSwap in a local APK `com.baidu.carlife` 8.8.2, code271, SHA-256 `04d5089ce4954aa6cd1d4cf6c67052ce1ce8c63c5bccd5bf40e16da4c37a8454`. APK signature verification succeeds; the certificate has DN `CN=Baidu Carlife` and SHA-256 `509e03e376b676b25adc41c3dbda6dfa5d0ff12dba1c8c0ca32ad110eea78667`. `Recorder.sendVideoData` divides the time in milliseconds by 1000 before writing VIDEO, while `MusicAudioHelper.sendMusicPCMData` writes milliseconds through `PCMPackageHead` without dividing. This is the observed behaviour of a specific Baidu client, not a public normative specification for all head units. The APK and its decompiled code are not included in the repository or the kit.

In the archived [Baidu native receiver](https://github.com/milesking/apollo-DuerOS/blob/master/CarLife-Vehicle-Lib/LibSource/core/CTranRecvPackageProcess.cpp#L1465-L1498) the field is parsed, but the video data callback receives only the data and its length. The archived [Baidu Android FrameDecoder](https://github.com/fgrcwp/apollo-DuerOS/blob/fddb0be12a24b501bee435a56be3f564a158fd39/CarLife-Android-Vehicle-V2.0/carlife-sdk/src/main/java/com/baidu/carlife/sdk/receiver/display/FrameDecoder.kt) assigns decode time from its own clock. So changing the header units alone cannot guarantee exact sync. The 600 KiB frame limit comes from the reference native receiver's buffer; the format is also described in the [original HeadSwap research](https://github.com/YegorkaPomidorka/headswap/blob/8ab72c8846e7777ac355ae6260ab1ce78cba0af4/docs/carlife-protocol.md#51-формат-кадра-к).

In particular, an app's internal desync after its window is recreated must not be fixed by tuning the transport for all other apps. Manual testing needs video with a visible and audible sync pulse, swapping window positions, pause/resume, track changes and reconnection. CarLife audio and Bluetooth audio should be compared separately.
