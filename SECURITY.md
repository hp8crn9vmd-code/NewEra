# Security

## Versions

Only the [latest release](https://github.com/hp8crn9vmd-code/NewEra/releases/latest) gets fixes. NewEra offers it by itself under **Settings → Updates**.

Install NewEra only from the releases of this repository or from inside the app. Before every update the app checks that the file carries the signature of NewEra. A web page or an ad that offers an "update" is not from us.

## Reporting a weakness

Please do not describe it in a public issue. Use **Security → Report a vulnerability** of this repository. If that button is not there, open an issue that only says you have found a weakness, without details, and ask for a private way.

Helpful are the version, the phone, the steps, and what somebody could do with it.

## What NewEra may do, and what it must not

- The activation gives NewEra rights that Android otherwise keeps for its own tools: a screen for the car, and touches on it. They end with every restart of the phone. More in [Activation](docs/ACTIVATION-SETUP-IMPLEMENTATION.md).
- Rights that are needed only for a moment, such as reading where an app has its search field, are lent for that moment and given back.
- The pairing code is read only from Android's own page, only during an activation that you started, and is never stored or logged.
- What you say to the microphone goes to the speech service of your phone. NewEra stores none of it, and words copied for an app are removed from the clipboard afterwards.
- Password fields are never read or filled by voice.
- The key for head units and the signing key are not in this repository.
