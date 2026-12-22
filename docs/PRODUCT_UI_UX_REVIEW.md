# NewEra unified product interface review (0.0.24)

## Objective
A predictable transition from setup to driving, with essential functions retained at zero balance. Shared restrained dark surfaces, readable status, native text and physical targets; no cosmetic motion or blur in the car viewport.

| Journey | Finding in 0.0.23 | Resolution |
|---|---|---|
| Phone home | Setup, update and connection cards competed for attention; Connect could lead into activation instead of describing the next step | Connection first; contextual next action with explicit activation, profile choice or cancellation |
| Setup | Repeated primary Activate/Finish setup actions; narrow button rows could be crowded | One principal action; quiet review, readable notification requirement; stacked buttons when narrow or text enlarged |
| Connection | Cancel/Disconnect looked alike; automatic switch could be stale after balance changes | Neutral primary, secondary cancel, danger disconnect; entitlement refreshed in each access repaint |
| Reserve | Timer drawn into dial; repeated brand, capacity indicators and actions; separate reads could disagree at exact capacity boundary | Native timer even with dial; single gauge or bars, one concise capacity label, coherent ledger snapshot and contextual CTA |
| Ad flow | Disabled recharge and separate fix action; long load not directly cancellable; privacy blocked by automatic setting | One action to disable auto-connect, cancel or recharge; privacy opt-in/opt-out separate, still on disconnected phone |
| Tier expiry | Balance can reach zero in an admitted Pro drive | Explain current drive remains active and Basic applies on next connection; never interrupt navigation |
| Car catalog | Basic used the same wide column policy as Pro; new dock could auto-pin random apps | Two-column maximum for Basic; familiar default pins only, preserving existing user pins and adaptive Pro layout |
| Car safety | Full-screen projection depends on receiver and app display; car controls must remain stable | Keep rail at physical left, large targets, focus indicators, app-launch and display ownership policy; no ad prompts in car |

## Validation
New pure policy tests cover next-action priority, exact millisecond boundary, cancellation, Basic geometry, and pin defaults. Release workflow runs the full debug unit test suite, compiles device tests, builds one production APK, verifies version/manifest and signer continuity and generates checksums.

### On-device acceptance (not performed by source review or CI)
- Phone: first install and update, large text, narrow split-screen, all permission states, activate/re-activate, backend change, USB attach/detach and manual stop.
- Reserve: zero balance, privacy decline/allow/revoke, load/no-fill/retry/cancel, completed video, duplicate/late callbacks, full/partial capacity, balance expiry while connected. Verify real inventory on approval; use a test device for test ads.
- Car: real portrait/landscape/split viewports, Basic Maps/Phone, Pro app catalog, pin/reorder, Home/Back/focus, reverse-camera priority, reconnect/resume. Verify no advertising while connected.
- Confirm accessibility with TalkBack and physical control, no overlap/clipping at enlarged system text. Verify actual receiver and underlying third-party app behavior separately.

Do not mark field acceptance complete without device evidence.

## Follow-up review of the phone interface

The phone uses native controls, a consistent dark palette, a prominent next action, and grouped settings with explanatory text. Drive Reserve already separates test rewards, privacy controls, eligibility, and the sanitized Start.io report.

| Workflow | Strength | Problem observed | Implemented improvement |
|---|---|---|---|
| Activation and connection | One primary button reflects the current operation. | The idle status could say Tap Connect while the button offered activation. The status badge and headline could also repeat each other. | Make routine setup guidance match activation, setup, profile selection, and Wi-Fi prerequisites. Keep specific progress and failure messages visible. Announce a repeated status only once. |
| Options and balance | Profile, transport, and automatic connection have dedicated controls and explanations. | Keeping every option expanded pushed Drive Reserve farther below the fold. A profile lock explanation was updated but stayed hidden. | Show the current profile and transport in a compact disclosure. Keep the controls and lock explanation one tap away. Restore the disclosure and the Home scroll position when the activity is recreated. |
| Settings | Routes have clear titles and existing section history. | The Back button disappeared when a long section was scrolled. | Keep the Settings header and Back control above the scroll area. Preserve position and section history when navigating. |
| Wireless setup | The page already provides native Android permissions and a route to configure the head unit. | Connect and Allow competed for attention. A permission Android no longer prompts for could leave the user repeating the same action. | Show one primary action for the current permission state. Offer Android app permissions after a blocked request, and expose wireless setup directly from Home when it is needed. |
| Ad recovery | The report preserves useful, sanitized request details. | Ad help opened on a long technical report. | Show a plain-language explanation first, with expandable diagnostics, a separate copy action, and the option to copy the report and open Start.io's support form. |

The phone and car interfaces continue to ship in English. The localization draft remains in the documentation. The phone UI probe covers the disclosure, the pinned Settings header, recreation, a simulated ad transport failure, and the technical report disclosure. Actual connection and ad delivery depend on the receiving hardware and Start.io production service.
