# Drive Reserve verified test evidence

Earlier standalone test totals (16 and 316002) are unverified and withdrawn; only the following CI results are accepted.

## JVM verification
Run 50514316918, job 155865323845, commit 5c10bcb4f9b088d05833972dbbd772539c4fb32e. JUnit 4.13.2: OK (14 tests). https://github.com/hp8crn9vmd-code/NewEra/actions/runs/50514316918

## Android preflight
Run 50514591276, job 155866133548, commit 33ecf91878f111e10f72dc1871da15933a17a3d6. 2026-12-19. Gradle :app:testDebugUnitTest completed successfully. BUILD SUCCESSFUL in 2m 17s; 43 actionable tasks executed. 181 report files uploaded, not a test count. Artifact 17320821232. Kotlin/Java compilation and dependency resolution passed. Nonfatal deprecation and compiler warnings remain. No APK packaging, device instrumentation, visual validation or vehicle test performed. Production ads remain disabled.
https://github.com/hp8crn9vmd-code/NewEra/actions/runs/50514591276

## Final preflight and pilot
Run 50515345022: 1407 tests reported, 1380 passed, 27 skipped, zero failures/errors. 43 tasks executed; BUILD SUCCESSFUL in 2m 12s.
Run 50517168706, commit a529db4: debug pilot APK packaging succeeded in 3m 19s; artifact 17321472078, ZIP size 13038441 bytes. Test ads only. https://github.com/hp8crn9vmd-code/NewEra/actions/runs/50517168706/artifacts/17321472078
Device and vehicle validation pending. Pilot 1 of 2 built.

## Pilot 2 — verified build (2026-12-19)
- User-approved Gemini rollback reconciled on the feature branch: eight obsolete files removed, three host files restored exactly from main, manifest and setup hunks applied without removing Reserve. PR #27 closed as superseded, not merged into main.
- Reward video flow now claims a single attempt immediately, allows bounded focus recovery after dialogs and SDK transitions, and requests ads only if UMP permits it (including previously valid consent after an update error). Distinct UMP/AD/SHOW error codes contain no advertising IDs or consent contents.
- Reserve status is restored when a temporary safety restriction clears; the gauge scales its labels, and progress segments avoid per-tick drawable allocations. The professional play mark and Recharge. Connect. Drive. tagline remain.
- Preflight run 50519961426, job 155882879681, commit 1b63782259ef569cc8d3f60379a1a2f8b3f21c66: 1402 tests reported, 1375 passed, 27 skipped, zero errors/failures. Gemini rollback and test-ad configuration guards passed. BUILD SUCCESSFUL in 2m 56s. https://github.com/hp8crn9vmd-code/NewEra/actions/runs/50519961426
- Pilot 2 packaging run 50520342888, job 155884078449, commit 1d65b07d6d3a525e1f0ea678398903db142ee096: BUILD SUCCESSFUL in 3m 04s. Same tested source plus packaging workflow only. APK signature verification and package/version assertions passed (com.headswap.desk, versionCode 75, versionName 0.0.19). Artifact 17322836731 ZIP: 13022016 bytes; digest sha256:1d81b0fda99121955ce92930bfeb2e1bd869480f42f9485b0b73cc2b57bb1647.
  Download: https://github.com/hp8crn9vmd-code/NewEra/actions/runs/50520342888/artifacts/17322836731
  Contents include NewEra-Drive-Reserve-Pilot2.apk, SHA256SUMS.txt, SIGNATURE.txt, APK_BADGING.txt, SOURCE_COMMIT.txt.
- Two of two planned APK builds completed. No more APK builds without explicit approval. Production ads remain disabled. Signature validity does not prove upgrade compatibility with previous debug APKs.

### Pending physical-device acceptance
1. Park safely; unplug car USB, stop all car sessions, switch Auto Connect off, open phone home and tap Recharge Reserve +12H.
2. Confirm parked. Permit any required privacy form. Expect official test video; finish it, verify approximately +12 hours once and visible countdown. Cancel an incomplete video and verify no earned reward.
3. Reopen the app on the same boot and verify remaining test balance; test loss of internet and check the diagnostic code; restore connectivity and retry.
4. Verify recharge is unavailable while connected/connecting, on the vehicle display or when a safety condition blocks the phone UI. Confirm that the reason disappears when the restriction clears.
5. Check branding, readable gauge/status at phone font sizes, and absence of removed Gemini-specific screens.
Actual ad serving, credit on device, visual appearance, installation/upgrade compatibility and vehicle operation are NOT verified by JVM/CI results. Test ads generate no revenue.
