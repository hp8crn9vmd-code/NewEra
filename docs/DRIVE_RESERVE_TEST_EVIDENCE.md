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
