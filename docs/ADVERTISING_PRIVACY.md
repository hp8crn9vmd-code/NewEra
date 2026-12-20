# NewEra · Advertising privacy

NewEra integrates Start.io's Android SDK to offer optional rewarded videos on the phone. The user can receive 12 hours of Drive Reserve access by completing a video. Basic manual Maps and Phone remain available without ads. Neither clicking an ad nor closing it early earns a reward.

NewEra asks permission before initializing Start.io. The SDK may collect or process device identifiers (including advertising identifiers when available), IP address, approximate location, device and app information, and ad interaction data. Start.io and its partners process this information under their own notices:

- [Start.io privacy policy](https://www.start.io/policy/privacy-policy/)
- [Start.io services](https://www.start.io/startio-services/)
- [Start.io data partners](https://www.start.io/startio-data-partners-list/)

NewEra sends the SDK a negative personalization-consent flag and the US privacy opt-out setting. The local privacy choice and timestamp are stored in app-private preferences, and rewarded access is recorded locally in an encrypted production ledger. NewEra does not send navigation routes, call contents, contacts, or the Reserve ledger to Start.io through its reward integration.

After an explicit reward-video choice and consent, NewEra asks the current Android system DNS resolver to refresh the address for the observed Start.io ad service host. If that lookup fails, it checks a public neutral domain (example.com) using the same resolver. These are DNS lookups, not ad impressions or ad requests. The app does not change the resolver, bind another network, send a raw SDK URL, or store resolved addresses. The local report contains only status categories and any DNS response code.

Use **Privacy options** on the phone's Drive Reserve card to allow or disable reward videos. Disabling ads stops new app-initiated ad requests; a previously initialized SDK may continue certain processing until the app is restarted. Start.io's privacy policy describes applicable rights and its contact channels.

This notice is specific to advertising; it is not a complete description of all NewEra features or a certification of regulatory compliance.
