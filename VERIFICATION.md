# Verification Status

The current change is **not fully verified** until the manual gate closes. The
agent never marks manual checks as passed; only an explicit user confirmation
does that.

## Current gate

| Field | Value |
|---|---|
| Build | **pass** — `./gradlew clean build` |
| Automated suite | **pass** — `run-all.sh` ended with `[test] ALL TESTS PASSED` |
| Manual | **pending** |
| Scope | Reforge retune: netherite `(N/15)^1.27` with the 16th success guaranteed and `N/16` panel denominator; early Epic/Legendary suppression (0.25 → 1.0 over 8 successes); downgrade suppression (1.0 → 0.05 over 40 successes) with one-level floors intact; legacy netherite count handling. Panel: always starts on the left at every GUI scale and stays on the requested side in small windows; survives window resize/move and EMI/JEI recipe round-trips without reopening the anvil; missing netherite ingot shows the with-ingot Rare floor and odds as a preview instead of `Floor: none`. |
| Base commit | `c0752b1` |
| Checklist | [`../adaptive-difficulty-dev-tools/README.md#manual-verification`](../adaptive-difficulty-dev-tools/README.md#manual-verification) |
| User confirmation | Not given for this scope. The user reported A/B/D pass and C pass on `c0752b1`, then reported the panel default side, small-window EMI overlap, disappearing panel after resize/EMI round-trip, and the missing-ingot floor preview issue. Those fixes invalidate the panel-placement part of the confirmation. |
| Notes | The only build warning is the known `isReforgeReady` remap warning caused by the 1.3.7 compile target. Untracked client screenshots `diamond40.png`, `diamond49.png`, `diamond64.png` are user test artifacts and must not be deleted. Balances are unchanged by this round: fresh netherite `88.5 / 7.7 / 3.8`, fresh diamond `43.6 / 30.8 / 22.0 / 2.2 / 1.0 / 0.5`, fresh low `43.7 / 30.9 / 22.1 / 2.2 / 1.0 / 0.1`; expected first netherite Unique 6.47. Legacy netherite 30 clamps to 15 and is guarantee-ready; a stored 7 is an ordinary 38.0% roll. |

## How to close the gate

Reply with `manual verification completed` plus the scope and pass/fail
summary, or list the failing checks with steps, logs or screenshots.

Allowed manual states:

- `pending` — checks not confirmed yet. Keep reminding.
- `pass` — only after explicit user confirmation. Record the confirmed scope.
- `fail` — a check failed. Keep the gate open and fix it.
- `waived` — explicit user decision to skip manual verification. Never record
  this as `pass`.
- `not-applicable` — docs-only or test-only change. Record the reason.

## History

| Date | Scope | Manual | Notes |
|---|---|---|---|
| 2026-12-06 | TierZ reforge rework + docs split (64-curve) | pending | Earlier build and suite passed; superseded by the 100-curve retune below. |
| 2026-12-06 | User test of 64-curve build | partial | Netherite floor/guarantee, legacy counter, Unique lock, panel and difficulty independence passed. Found: config-off still applied gear (cached option), no sockets in a small sample, EMI collision. Superseded by the fixes below. |
| 2026-12-06 | 100-reforge curve, panel toggle, runtime config, shards, socket diagnosis | pending | Clean build and full dev-tools suite passed, including deterministic socket and config-off checks. Awaiting the user's manual client verification. |
| 2026-12-07 | User test of the 100-curve build (`274c699`) | partial | Sections 1–3 (curves and panel odds) and 5–7 (difficulty independence, amethyst shards, socketing) passed. Section 4 failed: panel text clipped, EMI overlapped, tooltip lines present, and the hide/show toggle was not usable while the screen was open. Fixed by the panel wrap/side-switch and damping changes below. |
| 2026-12-07 | Panel wrapping + side switch, tooltip removal, stationary farm damping | pending | Clean build and full dev-tools suite passed. Requires a fresh client retest, including `/adaptive damping` while stationary and while moving. |
| 2026-12-07 | Replace the panel side keybind with an on-panel header button | pass | Clean build and full dev-tools suite passed. User confirmed sections 1–4 (wrapping/odds, header button/tooltip/no keybind, no tooltip lines, stationary damping) and accepted the section 7/EMI overlap as-is. |
| 2026-12-07 | Reforge retune (16th-success Netherite, early jump and downgrade suppression) + scale-based panel default side | pending | Clean build and full dev-tools suite passed. Reforge odds changed, so the previous curve confirmation no longer covers this build. |
| 2026-12-08 | Panel always-left default, resize/EMI lifecycle fix, netherite ingot preview | pending | User reported A/B/D pass and C pass, plus the panel jumping sides in small windows, disappearing after resize/EMI round-trips, and `Floor: none` when the netherite ingot is missing. Fixed by re-registering on every `AFTER_INIT`, clamping the requested side, and always previewing the with-ingot floor/odds. Balances unchanged. |
