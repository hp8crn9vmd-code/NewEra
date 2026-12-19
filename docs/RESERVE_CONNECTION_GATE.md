# Reserve connection admission — isolated lab

User clarified 19 December 2026: a positive 12-hour Reserve balance must be necessary to start any new vehicle connection; zero permits setup only. Never interrupt an already established car connection when credit expires; apply the gate to the next new session. Do not initiate an ad on the car display or during a session.

## What changed
- A pure admission policy plus a shared adapter, explicitly enabled only in a debug build with `-Pnewera.reserve.connection.lab=true`. The normal release flag is always false; real ads remain disabled. The test ledger does not authorize a commercial release.
- UI begins and async activation continuation, USB scan before USB permission/start, Wi-Fi starts, Bluetooth auto start, service sticky restart, pending listener start, and final asynchronous transport admission all consult the same policy. Cleanup and established sessions are never denied by reserve.
- Idle UI explains zero and directs the user to recharge. Setup remains separate from connection permission.
- Tests cover zero, positive, expiry, and established-session continuity. No new APK or release is created by the preflight workflow.

## Commercial release blockers (not code flags)
AdMob rewarded-ad policies require rewarded ads to be voluntary and skipping them must not impede normal app use. Making Google ads the only means to use NewEra's core connection is not an acceptable release design. The publisher reported that AdMob approval is unconfirmed. A paid/licensed access design independent of ads, or a free core with separately defined optional reward benefits, requires a decision and validation. Existing AdMob app and unit IDs are in the repository but do not establish approval, privacy/UMP configuration or inventory. Source review does not authorize real self-testing.
- Reward policy: https://support.google.com/admob/answer/7313578
- App readiness: https://support.google.com/admob/answer/10564477
- Test devices: https://developers.google.com/admob/android/test-ads

## Field gates (parked, disposable tests)
Zero: setup and permissions available, manual USB/Wi-Fi, auto-connect, delayed USB grant, Bluetooth and sticky restart must not create a new projection. Complete an official test video: approximately +12 hours once. Confirm positive balance admits the next new connection. Wait until expiration (or controlled test fixture); established session remains active, next new connection is denied. Verify service cleanup, manual stop, OEM reverse camera priority and test-only status. The first production version requires a legitimate non-ad licensing implementation or changed AdMob benefit model, privacy policy, actual account readiness and verified physical evidence.

A disposable-emulator fixture `-e probe reserve-connection` verifies actual preference-backed zero/credit/dedup/reset transitions without showing ads. It restores the original test ledger. The fixture is compiled by CI; execution remains required. The UI now distinguishes full capacity from missing ledger/boot access and a failed reward save.
