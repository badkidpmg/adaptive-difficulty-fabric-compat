# AGENTS.md — Adaptive Difficulty (Fabric 1.21.1)

Agent-facing operational index. Deep dives live in `docs/`. Every numeric
balance table lives only in [`BALANCE.md`](BALANCE.md).

## 1. Mandatory first step: git and versions

Before modifying files, run:

```bash
git branch --show-current
grep '^minecraft_version=' gradle.properties
```

- **This repository** (`adaptive-difficulty-fabric-compat`): MUST be on the
  `1.21.1` branch with `minecraft_version=1.21.1`. Switch branches before
  proceeding if not.
- **Reference repositories** are read-only: never edit, create files in, check
  out, or build inside them. Inspect pinned commits with `git show`.
- **Test harness** (`../adaptive-difficulty-dev-tools`) is in scope for test
  updates. Keep it in sync with behaviour changes; never use it to modify the
  mod jar by hand.

## 2. Reference repositories and scope

| Repository | Route / pin | Role | Rule |
|---|---|---|---|
| This mod | `1.21.1` branch | Adaptive Difficulty | Edit here. |
| `../legendary-gemstones` | `master` @ `8c92e54` | Gemstones API reference | Read-only. |
| `../tiered` | `origin/1.21` @ `bc5434a` (1.3.9) | TierZ API reference | Read-only. The local checkout may be `26.3`/1.4.0; use `git -C ../tiered show origin/1.21:<path>`. |
| `../adaptive-difficulty-dev-tools` | n/a | Server test harness | In scope for assertions and the manual checklist. |

- Only create or edit files inside this repository and
  `../adaptive-difficulty-dev-tools`.
- Do not add unrelated refactors or reformat untouched files. Keep diffs
  focused on the requested feature.
- Never treat an unfamiliar file or change as disposable. Investigate before
  deleting or overwriting it.

## 3. Project overview

- **Mod ID:** `adaptive-difficulty` (`fabric.mod.json`).
- **Base package / internal namespace:**
  `com.neuromuser.adaptivedifficulty` / `adaptivedifficulty`. The CCA component
  id is `adaptivedifficulty:player_difficulty`.
- **Platform:** Minecraft `1.21.1`, Fabric Loader + Fabric API.
- **Java release target:** 17.
- **Runtime:** TierZ `1.3.9+` and Legendary Gemstones are optional; see
  [`fabric.mod.json`](src/main/resources/fabric.mod.json) `"suggests"`.
- **Build and verify:**
  ```bash
  ./gradlew clean build
  ../adaptive-difficulty-dev-tools/run-all.sh
  ```

## 4. Documentation map and single-source rules

| File | Role |
|---|---|
| [`README.md`](README.md) | User-facing guide and rule summaries. Links to `BALANCE.md`; never duplicates tables. |
| [`BALANCE.md`](BALANCE.md) | **Single source of truth for every numeric balance table.** Generated reforge tables come from `tools/reforge_metrics.py`. |
| [`docs/architecture.md`](docs/architecture.md) | Core difficulty, player data, damage/hunger/XP, commands. Read before editing core classes. |
| [`docs/integrations/tierz.md`](docs/integrations/tierz.md) | TierZ route, upstream API map, mob gear, reforge, Unique lock, odds panel. Read before editing `event/Tiered*`, `mixin/tiered/*`, `AdaptiveMixinPlugin` or the client panel. |
| [`docs/integrations/legendary-gemstones.md`](docs/integrations/legendary-gemstones.md) | Gemstones route, upstream API map, geodes, socketing, stationary farm damping. Read before editing the Gemstones handlers or `KillRateTracker`. |
| [`docs/verification.md`](docs/verification.md) | Automated/static checklist and the manual-gate summary. |
| [`VERIFICATION.md`](VERIFICATION.md) | Persistent manual-verification status for the current change. |
| [`../adaptive-difficulty-dev-tools/README.md`](../adaptive-difficulty-dev-tools/README.md#manual-verification) | Full step-by-step manual checklist. |

Rules:

- `BALANCE.md` is the only place with numeric balance tables. README, AGENTS and
  `docs/` link to it instead of copying rows.
- `AGENTS.md` owns mandatory agent rules; `docs/` owns long feature details.
  Keep the index links current when a deep dive moves.
- When a feature, integration, command, dependency or invariant changes, update
  docs in the same change as the code.
- When adding an optional integration, document its gating, its files and its
  `"suggests"` entry.

## 5. Repository map

```text
src/main/java/com/neuromuser/adaptivedifficulty/
├── AdaptiveDifficulty.java        # Entrypoint; registers events and optional integrations
├── Difficulty.java                # Difficulty enum and per-level balance values
├── DifficultyHelper.java          # Query/set a player's difficulty
├── DamageHandler.java             # Player damage and starvation rules
├── PlayerTickHandler.java         # Peaceful hunger upkeep and starvation damage
├── command/AdaptiveCommand.java   # /adaptive commands
├── event/ExperienceHandler.java   # Nearby-player mob XP bonus
├── event/Gemstone*Handler.java    # Optional Legendary Gemstones geodes/sockets
├── event/KillRateTracker.java     # Per-player stationary-farm damping
├── event/Tiered*Handler.java      # Optional TierZ mob gear (reflection-only)
├── event/TieredContext.java       # Thread-local TierZ roll/reforge context
├── event/TieredRarity.java        # TierZ rarity ladder and translation keys
├── event/TieredReforge*.java      # Pity data, profile curves and shared math
├── mixin/                         # Damage, hunger, XP access, plugin, mob accessor
├── mixin/tiered/                  # Gated TierZ attribute/reforge mixins
└── network/                       # CCA player difficulty data

src/client/java/com/neuromuser/adaptivedifficulty/client/
├── AdaptiveDifficultyClient.java  # Client hook registration
├── ReforgeOddsPanel.java          # Side panel on the TierZ reforge screen
└── TieredClientReflection.java    # Reflection-only TierZ client access

tools/reforge_metrics.py            # Generates the reforge tables in BALANCE.md
docs/                               # Architecture, integration and verification deep dives
BALANCE.md                          # Single source of numeric balance tables
VERIFICATION.md                     # Current manual-verification status
```

## 6. Coding and compatibility conventions

1. **Minecraft 1.21.1 APIs.**
   - Use `Identifier.of("namespace", "path")`, never the removed/private
     `new Identifier(...)` constructor.
   - Resolve items with `Registries.ITEM.get(id)` and treat `null`/`Items.AIR`
     as unavailable before spawning drops.
   - Read enchantment levels through the dynamic registry
     (`RegistryKeys.ENCHANTMENT` + `RegistryEntry`), never hardcoded ids.

2. **Strict soft-dependency isolation.**
   - Integrations with external mods (`tierz`, `gemstones`) MUST remain
     optional.
   - Never reference external-mod classes in core classes if doing so could
     trigger `NoClassDefFoundError` when the mod is absent.
   - Gate integration logic behind
     `FabricLoader.getInstance().isModLoaded("<modid>")` and resolve external
     items/blocks via `Registries`.
   - Resolve registry items at use time, not in a static initializer.
   - Gate optional-mod mixins with a mixin config plugin
     (`mixin/AdaptiveMixinPlugin`); keep runtime handlers reflection-only.
   - Client code that touches TierZ (`ReforgeOddsPanel`,
     `TieredClientReflection`, `AdaptiveDifficultyClient`) must stay
     reflection/string-only. Never import a TierZ class there.

3. **TierZ version target.**
   - Compiles against the **TierZ 1.3.7** API because the 1.3.9 jar was built
     with a newer Loom version.
   - Runtime requires **TierZ 1.3.9+** for `tieredPending` (mob gear) and
     `isReforgeReady` (Unique lock). `fabric.mod.json` advertises `>=1.3.9`.
   - `isReforgeReady` is absent from 1.3.7, so its `@Inject` uses
     `remap = false`. Do not remove that flag without upgrading the compile
     target or accepting a remap warning that can become a runtime failure.

4. **Documentation and test parity.** Any behaviour or balance change updates
   code, `BALANCE.md`, the relevant `README.md` summary, the deep-dive doc and
   the dev-tools assertions/checklist in the same change.

## 7. Change workflow

### Balance changes

1. Change the source constant in the focused handler or `Difficulty` (and, for
   reforge curves, `TieredReforgeProfile` plus the matching constants in
   `tools/reforge_metrics.py`).
2. Regenerate the reforge tables:
   ```bash
   python3 tools/reforge_metrics.py
   ```
   Update `BALANCE.md` from the result; never hand-edit generated rows.
3. Update `README.md` only if the player-facing rule changed.
4. Update `AGENTS.md` only if architecture, gating or an invariant changed.
5. Update the dev-tools assertions and manual checklist when a test depends on
   the old number or behaviour.
6. Run the build and the full suite (section 9).
7. Report the new tables/metrics and any behaviour change in the commit
   message.

### Feature or behaviour changes

- Update the relevant deep-dive doc (`docs/architecture.md` or a file under
  `docs/integrations/`).
- Add or extend a dev-tools static/server check for every observable
  regression.
- Add the affected manual checks to `../adaptive-difficulty-dev-tools/README.md`
  and list them in the manual gate (section 8).

## 8. Manual verification gate (MANDATORY)

Any change to runtime behaviour, gameplay, balance, GUI/tooltip/odds-panel
output, mixins, dependencies or an optional integration requires manual
verification. Docs-only or test-only changes must state why the gate does not
apply and record `not-applicable` in `VERIFICATION.md`.

### Opening the gate

After `./gradlew clean build` and `run-all.sh`:

1. Update `VERIFICATION.md`:
   - `Build`: pass/fail.
   - `Automated suite`: pass/fail.
   - `Manual`: **pending** (unless the user already confirmed).
   - `Scope`: the exact behaviour that needs a client check.
2. List the relevant manual checks in the response.
3. Never say the work is "done", "complete", "verified" or "fully verified"
   while the gate is open.

### While pending

End every subsequent response with:

```text
> **Manual verification pending**
> - [ ] <specific check>
> Reply `manual verification completed` or list failures.
```

- Do not infer completion from silence, "looks good", a commit, a push,
  passing automated tests or time passing.
- The agent never marks a manual check as passed.
- Commits are allowed while pending so the user can test the built jar. Add
  `Manual-Verification: pending (VERIFICATION.md)` to the commit message.
- Do not push unless the user asks.

### Closing or failing

- Close only on an explicit `manual verification completed` (or an
  unambiguous equivalent that names the scope and result). Record the confirmed
  scope in `VERIFICATION.md` and change `Manual` to `pass`.
- An explicit user waiver is recorded as `waived`; never as `pass`.
- On failure: keep the gate open, fix the issue, rerun the build and the
  affected manual checks, then ask again.
- If a later change invalidates an earlier confirmation, reopen the gate and
  list the checks that must be repeated.

## 9. Automated verification

Required commands:

```bash
./gradlew clean build
../adaptive-difficulty-dev-tools/run-all.sh
```

The suite must end with `[test] ALL TESTS PASSED`. It covers the jar structure,
CCA bundling, mixin config/plugin, client entrypoint, lang keys, reforge curve
anchors, soft-dependency constant pools, reforge injection targets, TierZ
startup with and without the mod, the mob-gear balance, suppression when
`entityItemModifier=false`, and deterministic Gemstones socketing. See
[`docs/verification.md`](docs/verification.md) for the full static checklist.

- Resolve compiler warnings and mixin refmap errors before finishing.
- `remapSourcesJar` warnings caused by the 1.3.7 compile target are
  non-fatal, but never silence a new mixin remap failure.
- A green suite does **not** close the manual gate.

## 10. Integration index

### TierZ

- Files: `event/TieredMobGearHandler`, `TieredContext`, `TieredRarity`,
  `TieredReforgeData`, `TieredReforgeProfile`, `TieredReforgeMath`,
  `mixin/tiered/*`, `mixin/AdaptiveMixinPlugin`, client panel/reflection.
- Gating: `AdaptiveMixinPlugin` skips the two TierZ mixins when `tiered` is
  absent; the mob handler and client panel never link TierZ classes.
- Source of truth: [`docs/integrations/tierz.md`](docs/integrations/tierz.md).
- Numeric tables: `BALANCE.md §2` (mob gear) and `§3` (player reforge).

### Legendary Gemstones

- Files: `event/GemstoneDropHandler`, `GemstoneMobSocketHandler`,
  `KillRateTracker`.
- Gating: registration and every handler check
  `isModLoaded("gemstones")`; items resolve through `Registries`.
- Source of truth:
  [`docs/integrations/legendary-gemstones.md`](docs/integrations/legendary-gemstones.md).
- Numeric tables: `BALANCE.md §4`.

## 11. Cross-cutting invariants

- **Final sort runs after the random index.** Any change there must preserve
  the total. Directly adding/removing weight at the final sort makes TierZ's
  index fall through to its uniform fallback.
- **First sort only runs when `reforge && poolSize > 2`.** Small pools need
  the total-preserving floor at the final sort; do not assume the first sort
  always ran.
- **TierZ adds `+1` to every valid reforge attribute.** The baseline Unique
  weight must be removed for non-Unique items; the absolute final pass then
  sets the profile's exact share, including the diamond/low base chance.
- **Use the profile cap, not the storage cap, for curves.**
  `TieredReforgeData.MAX_PITY_COUNT` is 100; netherite's effective cap is 15
  and diamond/low stop at 99 (the 16th/100th success is guaranteed Unique).
- **Suppression runs before the floor and redistributes.** Epic/Legendary
  weights above the current rarity use `0.25 + 0.75 × prior / 8`; weights below
  the current rarity use `max(0.05, 1 - 0.95 × prior / 40)`. Move the removed
  weight to the current rarity (Rare for a fresh item); deleting it would raise
  the relative downgrade chance. Keep `TieredReforgeMath` and
  `tools/reforge_metrics.py` in the same order.
- **Fresh netherite is unscaled.** It has no Unique chance at counter 0, so the
  `WEIGHT_SCALE` branch is skipped, but early jump suppression still runs.
  Do not gate suppression behind the Unique-chance branch.
- **Old counts must remain guarantee-ready.** Clamp at read time; do not
  "normalize" stored legacy values only on load, because items in inventories
  may not be revisited.
- **Unique is terminal.** The button-disable path is `isReforgeReady` →
  `updateResult` → `ReforgeReadyPacket` →
  `ReforgeScreen$ReforgeButton.setDisabled`. The server-side `reforge` cancel
  is required as a second guard.
- **Success detection is catalyst consumption.** Do not increment the counter
  on a reforge call that did not decrease slot 0; TierZ restores the old tier
  and consumes nothing on a failed roll.
- **`isReforgeReady` is a 1.3.9-only method.** Keep the runtime dependency at
  `>=1.3.9` and the `remap = false` injection; rerun the TierZ startup test.
- **The client panel must stay reflection-only.** TierZ class names may appear
  only as strings in `TieredClientReflection`/`ReforgeOddsPanel`; a direct
  import breaks clients without TierZ.
- **`ScreenEvents.AFTER_INIT` fires again after every resize and may fire more
  than once for a screen instance.** Fabric recreates the per-screen event
  instances first, so the panel must register its render and click callbacks on
  every `AFTER_INIT`. Never deduplicate registrations by screen instance; the
  old callbacks are gone and the panel would disappear after a resize or an
  EMI/JEI recipe round-trip.
- **Do not hand-edit generated tables.** `tools/reforge_metrics.py` is the
  model; `BALANCE.md` is the published output.
- **Keep the dev-tools suite current.** Every new test or bug fix should
  add/extend a check so the same regression cannot return silently.

## 12. Documentation upkeep (MANDATORY)

- Any change to features, integrations, commands, dependencies, architecture or
  balance numbers updates `BALANCE.md` and the relevant `README.md` / `docs/`
  summaries in the same change.
- Keep reforge tables in sync with `TieredReforgeProfile`, `TieredReforgeData`,
  `TieredReforgeMath`, `tools/reforge_metrics.py` and the Unique-gating logic
  in `TieredAttributeMixin`.
- Keep the TierZ mob-gear table in sync with `TieredMobGearHandler` and
  `Difficulty#getTieredzRarityBuff`; the netherite floor is **Rare** plus no
  downgrade.
- Keep the geode, socket and stationary-damping tables in sync with their handlers.
- When TierZ's `tieredPending` field, reforge slot layout,
  `isReforgeReady`/`reforge` signatures or `SortList` call shape changes,
  update `TieredMobGearHandler`, `TieredReforgeMixin`,
  `TieredAttributeMixin`, the TierZ deep dive and the dev-tools startup checks
  together.
- When a command or permission changes, update the command table in
  `README.md`.
- Update `../adaptive-difficulty-dev-tools/README.md`, `run-static.sh` and the
  manual checklist with every behaviour change the suite can observe.
