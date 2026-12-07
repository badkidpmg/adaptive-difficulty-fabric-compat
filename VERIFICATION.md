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
| Scope | Reforge panel text wrapping/dynamic height, generic left/right panel side switch (no hide/show toggle), removal of reforge count/lock item-tooltip lines, stationary-only farm damping with `/adaptive damping` |
| Base commit | `274c699` |
| Checklist | [`../adaptive-difficulty-dev-tools/README.md#manual-verification`](../adaptive-difficulty-dev-tools/README.md#manual-verification) |
| User confirmation | Not given for this scope. The user reported the previous build passed sections 1–3 and 5–7 and failed section 4 (panel). |
| Notes | The only build warning is the known `isReforgeReady` remap warning caused by the 1.3.7 compile target. Untracked client screenshots `diamond40.png`, `diamond49.png`, `diamond64.png` are user test artifacts and must not be deleted. Section 4 failed because the fixed 132 px panel clipped long lines, the panel was still hidden by the removed `O` toggle, the count/lock lines were duplicated in item tooltips, and EMI drew over the right side. The new build wraps text and grows the panel, switches sides with the rebindable key handled at screen level, removes the tooltip hook and toggle keys, and limits damping to stationary players. |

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
