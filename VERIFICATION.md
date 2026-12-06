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
| Scope | 100-reforge diamond/low Unique curve (`N/100`), reforge panel toggle, TierZ `entityItemModifier` runtime re-read, geode amethyst shards, deterministic mob socketing |
| Base commit | `3a0d769` |
| Checklist | [`../adaptive-difficulty-dev-tools/README.md#manual-verification`](../adaptive-difficulty-dev-tools/README.md#manual-verification) |
| User confirmation | Not given for this scope |
| Notes | The only build warning is the known `isReforgeReady` remap warning caused by the 1.3.7 compile target. Untracked client screenshots `diamond40.png`, `diamond49.png`, `diamond64.png` are user test artifacts and must not be deleted; they show the previous 64-curve build. The user's last manual report covered that build: netherite floor/guarantee, legacy `30 → 7/8` counter, Unique lock, difficulty independence and panel counts passed; panel collided with EMI but the generic `O` toggle is now available; config-off still applied gear because that build cached the option (the new build re-reads it per load); no sockets were seen in a small sample (the deterministic fixed-UUID socket test now passes). The new 100-curve, shards and runtime config re-read still need a fresh client check. |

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
