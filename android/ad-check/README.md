# NewEra Ad Check 1.0.0

**Diagnostic preview, not a NewEra production release.** It is a separate APK with its own package and no reserve access. No car integration, automatic ads, production App ID, or credit grants. The official Start.io demo ID 205489527 and test mode are used only after explicit confirmation.

On the affected Android phone, while parked and disconnected from the car:
1. Open the tool and tap Check DNS + HTTPS.
2. Tap Load test reward video and confirm. If loaded, tap Show test video.
3. Copy the report; repeat on mobile data only after disconnecting Wi-Fi.
4. Compare reports with the production app's 0.0.26 diagnostics.

Root-path HTTP HEAD with normal system DNS and HTTPS validation checks connectivity only; it does not test the ad API or prove account approval. Test-ad success is a control, not proof of production fill. Failure does not by itself prove provider rejection. No raw SDK URLs, IP addresses, or response bodies are included.

Official references:
- https://github.com/StartApp-SDK/android-sdk-demo
- https://support.start.io/hc/en-us/articles/4401980822930-Test-Your-Android-Integration
