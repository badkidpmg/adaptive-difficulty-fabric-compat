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
| Scope | TierZ reforge floors/counter/Unique lock, reforge odds panel, docs split and verification gate |
| Base commit | `f4d3833` |
| Checklist | [`../adaptive-difficulty-dev-tools/README.md#manual-verification`](../adaptive-difficulty-dev-tools/README.md#manual-verification) |
| User confirmation | Not given |
| Notes | The only build warning is the known `isReforgeReady` remap warning caused by the 1.3.7 compile target. Untracked client screenshots `diamond40.png`, `diamond49.png`, `diamond64.png` are user test artifacts and must not be deleted. |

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
| 2026-12-06 | TierZ reforge rework + docs split | pending | Clean build and full dev-tools suite passed. Awaiting the user's manual client verification. |
