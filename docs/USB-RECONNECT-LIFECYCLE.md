# Ending the old session on USB reconnect

This is a separate CarLife lifecycle fix. It **does not explain or fix the DriveDeck ANR** reported by the user. A USB EIO error on its own also does not prove a faulty cable.

## Confirmed sequence

In the 0.5.1 log, after an EIO at 18:14:59 the old source was kept for the usual eight seconds. A new USB start was requested at 18:15:07.226; the old source confirmed closing at .259. The new session had already opened USB at .265 and started the protocol, but at .284 it was closed with the reason "service destroyed". The next attempt twenty seconds later started successfully.

The 0.5.1 code and the earlier 0.6.0 code called `stopSelf()` unconditionally from `finish()`. Ending the old source could land between Android accepting the new request and delivering it to `onStartCommand`. So checking only `session == null` does not protect a new request that is still in Android's queue.

## Changes

- The service stores the last delivered `startId` and stops itself with `stopSelfResult(startId)`. This API also accounts for start requests that Android has accepted but not yet delivered to the service. If stopping is refused, the foreground state, wake lock and connection resources are kept. [Android Service contract](https://developer.android.com/reference/android/app/Service#stopSelfResult(int)).
- The previous source's ACK is handled only by its own current host. It does not change the restoration or state of the new owner.
- A reconnection atomically reserves the live host and cancels its grace period before creating the new `CarLifeSession`. Previously, the `isDead` check and the timer cancellation were separate, and a late `onUsbSessionStarted()` refusal was ignored.
- Each grace period has its own identity: an old callback already taken from the scheduler can't close the next grace period after a quick second disconnect.
- If the period has already expired, a new host is created; starting the source still waits for the real closing ACK from the previous one. The grace period stays at **8000 ms**.

## Checks

Deterministic regressions were added: a new Android request before the old stop keeps the foreground state and wake lock; cleanup runs only after an accepted stop; an old grace callback doesn't close a reserved host or the next grace period; an expired host is not reused, and the replacement waits for the ACK. The checks don't rely on longer timeouts and don't depend on the phone model.

The local 0.6.0 build 57 passed: 1252 app tests (1225 passed, 27 existing AA skips), 7 SDK tests, no failures. All five new regressions pass; lint reports 0 errors and 156 warnings. Main APK: `641adc3630e4d9d2685cc366abd789ba246b02c57038209e808e29554f079f07`. A repeat of the physical USB reconnect with this build has not been done yet.

The cause of the DriveDeck ANR remains unconfirmed: the system hang report from the colleague's phone is not available. At the user's request, further analysis of this case is postponed; the DriveDeck update is not considered a proven fix for the ANR.
