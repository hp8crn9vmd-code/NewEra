# Drive Reserve verification backend

Status: schema only; not deployed. Production grants remain disabled.
Proposed hosting: Cloudflare Workers + D1, subject to configuration and validation.

## Required flow
1. Authenticate an installation/account using a server-issued credential.
2. Issue a cryptographically random, short-lived recharge request bound to that account.
3. Pass the opaque request ID as AdMob SSV custom_data before showing the production rewarded ad.
4. Receive Google's HTTPS SSV callback. Verify the ECDSA signature over the original encoded query bytes according to Google's official SSV specification. Resolve key_id using Google's published verifier keys; reject unknown keys and malformed or duplicate parameters.
5. Validate the expected rewarded unit (7531375076), reward amount (12), reward item (Access Hours), callback timestamp, request binding and expiry. Never trust client reward callbacks for production credit.
6. Insert the verified transaction into verified_rewards. The SQL trigger credits 43200 seconds atomically; unique transaction and request IDs prevent repeat grants. Return idempotent success only for an already verified identical transaction.
7. Return a signed entitlement containing account ID, issued time, expiry, version and key ID. Android verifies the signature against a pinned public key and uses a monotonic countdown within a verified boot epoch. After reboot require fresh server validation until secure recovery is implemented.

## Required before activation
- Implement and test the HTTP endpoints, authentication, signature validation and key rotation.
- Define retry window and handle delayed callbacks without granting duplicate or partial rewards.
- Prevent simultaneous outstanding recharge requests per account.
- Store signing keys only as server secrets; never in GitHub or APK.
- Add rate limits, minimal privacy-preserving logs, retention and deletion policies.
- Test concurrent transactions, invalid signatures, wrong ad unit, wrong reward, expired requests, replay, capacity and database rollback.
- Deploy HTTPS endpoint and configure AdMob SSV; verify end-to-end with approved test procedure.
- Keep ordinary app usage available without rewards. No ads on car displays or during connection/session.
- Official reference: https://developers.google.com/admob/android/ssv

The schema is not an operational SSV verifier. No production ad requests or entitlements may be enabled based on this commit alone.
