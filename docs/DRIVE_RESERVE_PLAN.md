# NewEra Drive Reserve
Status: Integration in progress. Repository JVM suite passed 14/14; Android compilation and device validation pending. Production ads disabled.

## Release 1 — Integration
- [x] 01.01 Isolate development from main.
- [ ] 01.02 Audit current advertising and connection entry points.
- [ ] 01.03 Remove Adsterra runtime, legacy auto-connect advertising gates and remote ad scripts.
- [ ] 01.04 Integrate Google Mobile Ads SDK and consent handling. Use official test ads in development.
- [ ] 01.05 Implement reserve accounting: 12 hours per verified reward, maximum 60 hours; no duplicate grants, no overflow, no clock rollback benefit.
- [ ] 01.06 Implement premium automotive five-segment reserve UI on phone only.
- [ ] 01.07 Keep normal app usage available when users decline ads; reserve unlocks optional enhancements only. No ads during connection, driving or active sessions.
- [ ] 01.08 Implement device-local encrypted reward ledger using Android Keystore, SDK reward callbacks, atomic deduplication, monotonic countdown and conservative reboot recovery. No server or account required.
- [ ] 01.09 Test no-fill, cancellation, duplicate callbacks, expiry, reconnect, process death, offline and safety.
- [ ] 01.10 Build one test APK after checks pass.

## Release 2 — Validation
- [ ] 02.01 Field test USB/Wi-Fi and OEM priority; compare performance against baseline.
- [ ] 02.02 Validate privacy, consent, AdMob readiness and actual ad availability.
- [ ] 02.03 Measure fill, revenue and retention without artificial impressions.
- [ ] 02.04 Fix verified defects and run regression suite.
- [ ] 02.05 Build final candidate and review before merging.

## Configuration
App ID: ca-app-pub-3607960472847022~6824798069
Production rewarded unit: ca-app-pub-3607960472847022/7531375076
Android rewarded test unit: ca-app-pub-3940256099942544/5224354917
Production serving remains subject to Google review and limits for unpublished apps.
No changes to CarLife protocol, video, audio, touch or USB/Wi-Fi transport unless a verified regression requires a fix.
No release or completion claim without test evidence. No production ads for developer self-testing.
Open decisions: exact optional premium features, entitlement time semantics, privacy configuration and conservative reboot recovery policy.

## Implementation evidence
- 7adb7ab: legacy remote configuration disabled.
- 44ca0d8 / 3c3e6c3: legacy home ads and auto-connect gates disconnected.
- b973f2c / c3a6290: SDK dependencies and application ID added; dependency resolution pending.
- 84ae41d / 261008e: accounting policy and unit test source added; verified by JVM run below.
- 1367af0: isolated test-only persistent ledger; duplicate request IDs rejected; reboot invalidates test balance. Not a production entitlement source.
- 2409b45: test ad controller and consent flow.
- f3f05c3 / 62650fe / d018bb3: reserve card, redesign and home integration with connection guards.
- 132b972 / eb7dd20 / 211e9f0 / bd9d906: backend schema, SSV contract, verifier and disabled callback endpoint.
- cbc4461 / d9608d7: signing and Android verification primitives.
- bc46770 / a98a1b6: deployment template and SQLite regression test source.
## Architecture decision — local only
User approved device-local accounting. Cloudflare/SSV code is retained as inactive research, not a deployment dependency. GitHub Pages may host static privacy documentation only. Production rewards use the AdMob SDK earned-reward callback, not a custom server. Test and production ledgers must remain separate. Local storage cannot guarantee tamper resistance on rooted or modified devices. No core functionality is gated. Production remains disabled pending consent, safety, accounting and regression validation.

## Current evidence — 2026-12-19
- 7857c0c / 51546ec: local AES-GCM and atomic encrypted ledger implemented.
- 80afd40 / e25f555: reference design refinement and exact capacity UI.
- e191a29: ad attempt lifecycle and timeout guards.
- 1bfd18e / 5d42a5c: ad failure classification; not proof of ad blocking.
- e84f8bd / 389fe3a: isolated clock policy integrated.
- a966ded / f551670: exact capacity preflight.
- 9689f81: device encryption tests authored, not executed.
- dff7330 / 8e81339: UMP privacy options implemented, Android validation pending.
- Verified JVM suite: 14/14 passed, run 50514316918, commit 5c10bcb. See DRIVE_RESERVE_TEST_EVIDENCE.md. Later Android changes are not covered by that run.

Next: Android dependency resolution and compilation, instrumentation runner configuration, consent and connection lifecycle review. No APK packaging until preflight passes. Exact optional benefits remain undecided. No acceptance gate is closed solely on source implementation.
