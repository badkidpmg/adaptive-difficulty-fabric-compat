# Verification — Adaptive Difficulty

This document is the agent-facing verification index. The persistent status of
the current change lives in [`VERIFICATION.md`](../VERIFICATION.md). The full
step-by-step manual checklist lives in
[`../adaptive-difficulty-dev-tools/README.md`](../../adaptive-difficulty-dev-tools/README.md#manual-verification).

## Manual verification gate

Any change that affects runtime behaviour, gameplay, balance, GUI/tooltip/odds
panel output, mixins, dependencies or an optional integration requires manual
verification. Docs-only or test-only changes may be marked
`not-applicable` with a one-line reason in `VERIFICATION.md`.

The gate is open until the user explicitly says
`manual verification completed` (or an unambiguous equivalent naming the scope
and result). Silence, "looks good", a commit, a push or a passing automated
suite never closes it. The agent never marks a manual check as passed.

While the gate is open, every response ends with the pending block:

```text
> **Manual verification pending**
> - [ ] <specific check>
> Reply `manual verification completed` or list failures.
```

If a check fails, keep the gate open, fix the issue, rerun the build and the
affected manual checks, then ask again.

## Automated checks

Run from the mod repository root:

```bash
./gradlew clean build
../adaptive-difficulty-dev-tools/run-all.sh
```

The suite covers:

- Clean build and jar installation into the external server.
- Jar structure: bundled Cardinal Components, mixin config/plugin,
  `tiered >=1.3.9` metadata, client entrypoint, reforge classes, panel/lang
  keys and absence of the removed reforge mixin.
- Reforge curve drift: the generator anchors, the netherite `N/16` guarantee,
  the early jump and downgrade suppression constants/tables, both 100-reforge
  curves, headline Unique metrics and matching `BALANCE.md` anchors.
- Soft-dependency constant pools: no `draylar/tiered` references in the
  reflection-only TierZ handler/plugin, shared reforge math/profile/context or
  client classes; no `name/modid` references in the Gemstones handlers.
- `TieredReforgeMixin` still targets `isReforgeReady` and `reforge`; the pity
  key is still `adaptive_difficulty_reforge_count`.
- Startup with TierZ 1.3.9: both TierZ mixins apply and the integration
  enables.
- Startup without TierZ: no mixin application, no `NoClassDefFoundError`, the
  mod initializes.
- Peaceful/Easy: no hostile mob gear.
- Normal/Hard/Nightmare: modifier chance, piece count and modified-slot drop
  chance.
- `entityItemModifier=false`: no `tiered:tier` component is added to loaded
  hostile mobs.
- Gemstones socketing: a fixed-UUID Zombie deterministically receives an OPAL
  on its iron sword at Nightmare.
- Documentation gate: `VERIFICATION.md` exists, `AGENTS.md` links the gate and
  the TierZ doc, and the TierZ/Gemstones route docs exist.
- The unsupported extension of the netherite-ingot floor to diamond/low gear
  is absent from the user-facing docs.

## Static checklist

- `fabric.mod.json` lists `tiered >=1.3.9` and `gemstones` under `"suggests"`.
- `BALANCE.md` matches `GemstoneDropHandler`, `GemstoneMobSocketHandler`,
  `KillRateTracker`, `TieredMobGearHandler`, `TieredReforgeProfile`,
  `TieredReforgeMath` and `TieredReforgeData`.
- The netherite floor is **Rare** plus strict no-downgrade; diamond/low allow
  at most one level down. A netherite ingot is a valid catalyst only for
  netherite gear.
- The netherite counter caps at 15; `(N/15)^1.27` produces the
  `0/3.2/7.7/13.0/18.7/24.8/31.2/38.0/45.0/52.3/59.8/67.4/75.3/83.4/91.6/100%`
  curve and the 16th success is guaranteed Unique. Expected first Unique:
  **6.47** reforges (about 0.62× the old pace).
- Epic/Legendary weights above the current rarity use `0.25 + 0.75 × prior / 8`
  and the removed weight moves to the current rarity. A fresh netherite item
  is `88.5% Rare / 7.7% Epic / 3.8% Legendary`, not `53.8 / 30.8 / 15.4`.
- Weights below the current rarity use `max(0.05, 1 - 0.95 × prior / 40)` before
  the floor. A Legendary diamond item drops to Epic 22.0% of the time at 10
  prior successes and 1.0% at 40, while the one-level floor still applies.
- Diamond and low-tier counters cap at 99; Unique starts at **0.5% / 0.1%**
  on a fresh item and reaches **100%** on the 100th success.
- Old netherite counters (`>=15`) are guarantee-ready; a stored 7 is now an
  ordinary `7/16` count with a 38.0% Unique chance. Old diamond/low counters
  (`>=99`) are also guarantee-ready. Stored custom data caps at 100.
- A Unique result resets the counter to 0 and locks the item. The reforge
  button is darkened/disabled and the server-side `reforge` is cancelled.
- The counter is stored under `adaptive_difficulty_reforge_count`, increments
  only on catalyst-consuming reforges, and resets only on Unique.
- The odds panel shows `N/16` for netherite and `N/100` for diamond/low, plus
  the Unique lock line. Reforge count and lock state appear only in the panel,
  never in item tooltips.
- The odds panel shows the guarantee countdown for every profile, wraps long
  text and grows to fit instead of clipping.
- The panel starts on the left at every GUI scale and stays on the requested
  side in small windows, clamped to the screen edge. The `<` / `>` header
  button moves it between sides (generic escape hatch for EMI/JEI panels),
  consumes the click so the screen does not act on it, and the chosen side
  wins for the rest of the client session. There is no panel keybind.
- The panel registers its render and click callbacks on every
  `ScreenEvents.AFTER_INIT`, because Fabric recreates the per-screen event
  instances on init and resize. It must survive a window resize/move and an
  EMI/JEI recipe round-trip without closing the anvil.
- A netherite item without a netherite ingot still previews the with-ingot
  Rare floor and odds, labelled `Catalyst: netherite ingot required` and
  `Odds assume a netherite ingot`; it never falls back to `Floor: none`.
- TierZ's `entityItemModifier` is re-read on every entity load, so toggling it
  takes effect without a restart.
- A geode also drops vanilla amethyst shards: 1/2/3 on Normal/Hard/Nightmare
  for stone, plus 1 for deepslate; Peaceful/Easy drop none.
- Mob socketing requires eligible gear; the manual checklist includes a geared
  summon command and explains the UUID-seeded 15% Nightmare roll.
- A fixed-UUID geared Zombie (`UUID:[I;0,0,0,4096]`) deterministically passes
  the 15% Nightmare socket roll; `run-mob-sockets.sh` asserts a non-empty gem.
- `run-mob-config-off.sh` starts with `entityItemModifier=false` and asserts
  that no `tiered:tier` component appears on loaded hostile mobs.
- The odds panel appears only on TierZ's reforge screen and handles
  Unique/empty/no-pool/unavailable states.
- The jar contains the `client` entrypoint and all panel/rarity/lock lang keys.
- The built jar contains
  `META-INF/jars/cardinal-components-base-*.jar` and
  `META-INF/jars/cardinal-components-entity-*.jar`.
- Compiled `GemstoneMobSocketHandler`/`GemstoneDropHandler` classes contain no
  `name/modid` references.
- Compiled `TieredMobGearHandler`, `AdaptiveMixinPlugin`, `TieredReforgeMath`,
  `TieredReforgeProfile`, `TieredContext` and the client classes contain no
  `draylar/tiered` references. The only permitted slashed reference is inside
  the gated `mixin/tiered/*` classes.
- `adaptive-difficulty.mixins.json` lists the plugin plus
  `tiered.TieredAttributeMixin` and `tiered.TieredReforgeMixin`, and
  `AdaptiveMixinPlugin` skips them when TierZ is absent.
- Starting the game without TierZ skips the TierZ mixins (no startup crash);
  the client panel fails soft.
- Documentation roles stay separate: `BALANCE.md` owns numeric tables;
  `README.md` is the user guide; `AGENTS.md` is the agent index; `docs/` holds
  deep dives.

## Manual checklist

Do not copy the full checklist here. It lives in
[`../adaptive-difficulty-dev-tools/README.md`](../../adaptive-difficulty-dev-tools/README.md#manual-verification)
so the test harness and the mod repository cannot drift apart. That section
covers:

- Netherite floor and the 16-reforge guarantee.
- Diamond/low one-level floor, including the negative netherite-ingot test.
- Unique is terminal.
- Odds panel states and placement.
- Difficulty independence with two items or preset counters.
- Core difficulty: damage, starvation, hunger, XP, persistence and commands.
- TierZ mob gear.
- Legendary Gemstones geodes, sockets and stationary farm damping.
- No-TierZ/no-Gemstones/dedicated-server compatibility.

Record the result in `VERIFICATION.md`; close the gate only on explicit user
confirmation.
