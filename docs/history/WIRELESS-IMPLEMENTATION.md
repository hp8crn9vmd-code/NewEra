# Wireless CarLife in HeadSwap Desktop 0.6.0

The base was checked against the original HeadSwap, revision `8ab72c8846e7777ac355ae6260ab1ce78cba0af4`, fetched on 9 November 2026. Its CarLife transport is used, while the HeadSwap Desktop desktop remains the picture source.

## Connection

- The head unit connects six separate CarLife TCP channels. The message format matches the original. All channels of one attempt are accepted from a single address; foreign subnets and duplicate connections are rejected.
- Bluetooth RFCOMM `carlife` exchanges the Wi-Fi Direct parameters. An alternative route uses a UDP beacon on the local network and an access point on the head unit or phone.
- Wi-Fi Direct versus access point is chosen by the protocol the head unit provides. A head unit having Bluetooth does not by itself mean it supports wireless CarLife.
- Saving the Bluetooth head unit through CompanionDeviceManager lets the app start waiting when it connects. HeadSwap checks the chosen address, the permissions and an active desktop activation. After a phone reboot the activation still has to be restored.
- Access to Bluetooth, nearby devices and the local network is requested when Wi-Fi is chosen. Wi-Fi for ADB activation remains a separate feature.

The settings are on the home screen in the USB / Wi-Fi / Automatic choice and on the "CarLife over Wi-Fi" page. That page offers permissions, head unit selection and an optional saved head unit network. The SSID and password are never written to the log.

## Shared lifecycle

Wi-Fi uses the same virtual display, CarLife audio capture, music control, panel timer and HUD sources as USB. A stopped session does not resume because of a late TCP connection completing. Cancelling closes both the sockets already accepted and an attempt that is still opening. Reconnecting keeps the existing short desktop recovery window.

"Automatic" mode prefers a compatible USB accessory; without one it picks the pre-configured wireless head unit. If no head unit is configured yet, it stays in the usual USB wait without asking for Wi-Fi permissions. "Wi-Fi" mode does not claim USB; the old boolean setting migrates to USB or Wi-Fi, and the new automatic mode is not turned on by itself.

When a cable is plugged in during a Wi-Fi session, the standard USB permission is requested. The old TCP6 session is closed, and only its onClosed allows a single new USB session. When USB is unplugged, AUTO mode may return to the configured head unit after a debounce. An explicit stop cancels any continuation. This is a new path that needs hardware testing with a wireless head unit; a single TCP emulator does not prove a USB/P2P handoff.

Losing any Wi-Fi channel reports the output as lost before the audio route is released. An explicit stop by the user is handled separately. The load counters of both transports now include the frame currently being written to USB or TCP, not only the queued frames. This is needed for bitrate control when a key frame takes a long time to write.

PCM packets with a bounded wait time are dropped when they expire, both before writing and when new data is added. Each audio channel allows at most 64 KiB and 32 such pending packets; the oldest audio is dropped first. A write already in progress is completed in full so the stream is not corrupted. INIT, STOP and other control messages, as well as video frames, are not dropped by this policy. So a stalled audio socket does not accumulate audio forever, even while the Wi-Fi video channel keeps running.

## Checks

The transport unit checks use real local TCP sockets. They cover six channels without a USB header, a corrupted packet, a duplicate connection, a foreign address, an incomplete connection, cancellation, one channel breaking, and the music-stop notification. They also check frame accounting during a blocked write and after its error, PCM expiry, queue limits with a blocked MEDIA and a running VIDEO channel, and preserved ordering of control messages. In the integrated check, 27 transport tests and 2 audio queue limit tests passed.

The result of the integrated build and test run is recorded in the shared 0.6.0 report. These checks do not replace testing Bluetooth, Wi-Fi Direct and reconnection on a real compatible head unit.

## Notes on the attached logs

All three logs used USB, not the wireless transport. They contain USB I/O errors and system detach events. Those events alone are not enough to blame the cable.

One log shows repeated short sessions of about 8–11 seconds. Before each drop, large frames of around 600–800 KB are being sent. Most of these drops are not preceded by the phone panel turning off. That is a reason to check frame write time and transport and encoder load, rather than tying every drop to the screen timer. The exact cause of the hardware detaches remains to be checked on a head unit.
