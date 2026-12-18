# VDM integration contract for 0.6.0

Work continues after local checkpoint `a3438e6`. Nothing has been published. The positive API37 experiment with a real PIN is confirmed; integration into the working session is still in progress.

## Chosen architecture

The VirtualDevice and all of its VirtualDisplays belong to a separate UID2000 host. The app uses a narrow Binder interface rather than handing control of shell-owned displays over through undocumented cross-UID use of callback tokens. The experimental pre-allocated pool is not used: it complicates task cleanup and confirmation of Surface release, and it diverges from the API's same-UID contract.

One host serves at most one active producer/session. Each new session gets its own Binder capability. The parent and all of its child displays belong to a single VirtualDevice and a single verified non-zero group. Regular displays must not be silently mixed in when VDM fails.

## Interface split

- `IVdmDesktopHost`: protocol version; opening a session with a producer lifetime Binder; checking display ID ownership; stopping the host. The host accepts only our app's UID, or shell for the confirmed internal backend.
- `IVdmDesktopSession`: display create/resize/release, group check, close. The session binder serves as the native-producer lifetime: it lives in the host. Repeated close/release is idempotent; a stale capability cannot control a new session.
- `VdmHostProvider` / `VdmHostLink`: the host is handed over only from UID2000 with a one-time nonce of the currently live activated app; a new host does not replace a live one without an explicit close. The nonce never goes into logs.
- `OwnedDesktopDisplay`: the same interface for a local and a VDM display: display/id/resize/release and native-producer lifetime. The window business logic and input protocol17 are kept.

## Ownership and shutdown

A successful release/close is confirmed after the native VirtualDisplay.release. When the producer dies, the host closes its whole session and exits: the death of the local `:delegated` process alone is not reported as the death of the native owner. The connector and registry watch the native lifetime so that a Surface is not released before the producer confirms.

The input/IME check allows a shell-owned display only when it is confirmed to belong to the current authenticated host and the current producer generation. Arbitrary shell displays or displays of the original HeadSwap are not accepted.

## Activation and recovery

VDM bootstrap uses the standard CDM `associate` with checks of the actual package/profile/MAC/ID. The real command syntax is checked; synthetic restore is not used. HeadSwap Desktop has its own association identifier. Only our own records are removed; other association records or roles are not reset.

The working activation path from the phone and RemoteInput is kept. VDM preparation runs after the activated process is ready. Host recovery must be time-bounded and tied to a live session; stopping by the user halts retries. Dependence on USB debugging/mDNS/ADB TCP is checked separately. A change to adbd's persistent mode must not be hidden as ordinary process recovery.

## Checks

1. Real main APK: a parent and two child windows in a non-zero VDM group, fresh frames and touches after the phone is PIN-locked.
2. Regular Back, keyboard, two windows, Home and DPI after switching to VDM.
3. Closing a child/session, producer death and host death: no false ACK, no leaked tasks or Surfaces, and no use of a stale capability.
4. Reconnecting, host recovery and cancelling the wait. A physical Samsung over USB remains a separate manual check.
5. Android 13–16 regressions with the previous local backend.
