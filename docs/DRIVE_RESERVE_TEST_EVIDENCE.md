# Drive Reserve preliminary test evidence

Date: 2026-12-19
Source reference: feature/drive-reserve after 5b2124d.
Environment: Kotlin JVM 1.9.0, Java 21.
Method: manually transcribed pure ReservePolicy and AdIntegrity decision logic into a standalone Kotlin smoke harness; compiled and executed locally. This was not the repository Gradle/JUnit suite and does not establish Android compatibility.
Result: 16 assertions passed, 0 failed. 11 accounting/countdown assertions and 5 ad classification assertions.
Pending: actual repository Gradle tests, Android Keystore and AtomicFile tests, reboot recovery, UMP/AdMob callbacks, USB/Wi-Fi safety, visual reference comparison and APK build. Production remains disabled.

## Independent exhaustive accounting smoke test
Executed a standalone Kotlin transcription of ReservePolicy using kotlinc and Java 21. Checked every integer balance 0 through 216000 against the full reward capacity rule (216001 assertions), and elapsed milliseconds 0 through 100000 against a 100-second countdown (100001 assertions). Actual process output: PASS 316002 assertions. No APK built. This is not a repository Gradle test or Android runtime validation.

## Verified repository JVM tests
GitHub Actions run 50514316918, job 155865323845, source commit 5c10bcb4f9b088d05833972dbbd772539c4fb32e. Completed successfully on 2026-12-19. Log: JUnit version 4.13.2; OK (14 tests); Time: 0.007. Scope: ReservePolicyTest, AdIntegrityTest, LocalReserveClockTest. https://github.com/hp8crn9vmd-code/NewEra/actions/runs/50514316918
Android integration, encryption instrumentation and field validation remain pending. No APK packaging in this workflow.
