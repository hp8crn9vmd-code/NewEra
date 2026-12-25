# NewEra · Advertising privacy

NewEra integrates Start.io's Android SDK to offer optional rewarded videos on the phone. The user can receive 12 hours of Drive Reserve access by completing a video. Basic manual Maps and Phone remain available without ads. Neither clicking an ad nor closing it early earns a reward.

NewEra asks permission before initializing Start.io. The SDK may collect or process device identifiers (including advertising identifiers when available), IP address, approximate location, device and app information, and ad interaction data. Start.io and its partners process this information under their own notices:

- [Start.io privacy policy](https://www.start.io/policy/privacy-policy/)
- [Start.io services](https://www.start.io/startio-services/)
- [Start.io data partners](https://www.start.io/startio-data-partners-list/)

When the user taps "Allow reward videos", NewEra sends the SDK a positive personalization-consent flag and the US privacy string `1YNN` (notice given, not opted out). When the user taps "Disable ads", NewEra stops new ad requests and sends a negative consent flag and `1YYN`. Users who allowed ads under the earlier non-personalized wording are asked again. The local privacy choice and timestamp are stored in app-private preferences, and rewarded access is recorded locally in an encrypted production ledger. NewEra does not send navigation routes, call contents, contacts, or the Reserve ledger to Start.io through its reward integration.

After you permit reward videos, NewEra may check the Start.io exchange hostname using Android's DNS APIs on your active network. If normal hostname resolution fails but the configured DNS returns usable public addresses, NewEra can temporarily forward the original encrypted HTTPS connection to that hostname through an on-device loopback tunnel. NewEra does not send queries to an additional DNS provider, change DNS settings, override configured VPN/proxy settings, decrypt the ad traffic, or disable TLS validation. The tunnel closes when the reward attempt ends. Local diagnostic messages record connection status and counts, not ad payloads or IP addresses. If the compatibility feature is disabled in a build, the original bounded HTTPS reachability check may run after a transport failure.

Ad diagnostics can run a fill test, only when you start it and only after you permit reward videos. It requests one reward video, one video, one full-screen ad and one automatically chosen ad from Start.io, with the same data as a normal reward request, and shows none of them. No reward is given. The result lists only whether each type arrived and the error category. Ad diagnostics can also run Start.io exactly as its official demo app sets it up, in a separate app process and only when you start it: it requests a reward video, an interstitial, a video and an automatically chosen ad, without NewEra's US privacy string, and shows none of them. NewEra declares Android's ad services configuration for the Topics API as the official Start.io demo does; only the Start.io SDK, which starts after you permit reward videos, may use it.

Use **Privacy options** on the phone's Drive Reserve card to allow or disable reward videos. Disabling ads stops new app-initiated ad requests; a previously initialized SDK may continue certain processing until the app is restarted. Start.io's privacy policy describes applicable rights and its contact channels.

This notice is specific to advertising; it is not a complete description of all NewEra features or a certification of regulatory compliance.
