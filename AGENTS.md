# AGENTS.md — Adaptive Difficulty (Fabric 1.21.1)

## Git & Version Guardrails (MANDATORY FIRST STEP)
- Before modifying any files, check `git branch --show-current` and `minecraft_version` in `gradle.properties`:
  - **This repository (`adaptive-difficulty-fabric-compat`):** MUST be on the `1.21.1` branch (`minecraft_version=1.21.1`). If another branch is checked out, switch to `1.21.1` before proceeding.
  - **Reference repository (`../legendary-gemstones`):** Only targets Minecraft `1.21.1` and uses `master` as its branch. Confirm it is on `master` and treat it strictly as read-only.
  - **Test harness (`../adaptive-difficulty-dev-tools`):** This sibling directory is in scope for test updates. Keep it in sync with behavior changes; never use it to modify the mod jar by hand.

## Project Overview
- **Mod ID:** `adaptive-difficulty` (as declared in `fabric.mod.json`)
- **Base Package / Internal Namespace:** `com.neuromuser.adaptivedifficulty` / `adaptivedifficulty` (used by the CCA component id `adaptivedifficulty:player_difficulty`)
- **Target Platform:** Minecraft `1.21.1` (Fabric Loader + Fabric API)
- **Java Release Target:** 17
- **Build & Verify Command:** `./gradlew clean build`, then `../adaptive-difficulty-dev-tools/run-all.sh`
- **Documentation roles:**
  - `README.md` — user-facing guide and rule summaries.
  - `AGENTS.md` — agent-facing architecture, rules and workflow.
  - `BALANCE.md` — **single source of truth for every numeric balance table**. Do not duplicate tables in README or AGENTS; link to BALANCE instead.

## Repository Architecture
- `AdaptiveDifficulty.java`: Main mod entrypoint (`ModInitializer`). Register server events and optional mod integrations here.
- `Difficulty.java` & `DifficultyHelper.java`: Core difficulty values and helper methods used to query/set a player's difficulty. New difficulty-scaled balance values belong here or in a focused integration handler.
- `network/AdaptiveComponents.java` & `PlayerDifficultyData.java`: Cardinal Components data for per-player difficulty state (auto-synced, copied on respawn, defaults to `NORMAL`).
- `build.gradle`: Cardinal Components `base` + `entity` 6.1.3 are resolved from `org.ladysnake.cardinal-components-api` and bundled via `include`; the legacy `dev.onyxstudios` POM is only a relocation and does not bundle the module jars.
- `DamageHandler.java` + `mixin/DamageMixin.java`: Player damage scaling and starvation rules.
- `PlayerTickHandler.java` + `mixin/PlayerEntityMixin.java`: Peaceful hunger upkeep, starvation damage, and exhaustion (hunger drain) modifier.
- `event/ExperienceHandler.java`: Bonus mob XP based on the difficulty of nearby players (16-block radius, highest multiplier wins).
- `event/GemstoneDropHandler.java`: Optional Legendary Gemstones integration — difficulty-scaled geode drops from player kills.
- `event/GemstoneMobSocketHandler.java`: Optional Legendary Gemstones integration — difficulty-scaled gem socketing on hostile mob gear.
- `event/KillRateTracker.java`: In-memory per-player 30-second hostile-kill window used to dampen Gemstones rewards during heavy farming.
- `mixin/LivingEntityAccessor.java`: Accessor used to obtain a mob's dropped XP value.
- `event/TieredMobGearHandler.java`: Optional TierZ integration — difficulty-scaled hostile mob gear and equipment drop chance (reflection-only).
- `event/TieredContext.java`: Thread-local TierZ roll/reforge context, including the current reforge stack, current rarity, catalyst count and mob buff. Read-time counter clamping lives here.
- `event/TieredRarity.java`: TierZ rarity ladder, rank lookup and translation keys.
- `event/TieredReforgeData.java`: Per-item pity counter stored in `minecraft:custom_data`.
- `event/TieredReforgeProfile.java`: Netherite/diamond/low floor rules, counter caps, display maxima and Unique curves.
- `event/TieredReforgeMath.java`: Shared reforge weight operations and the client odds simulation. The mixins and the panel must use this class so they cannot drift apart.
- `mixin/AdaptiveMixinPlugin.java`: Skips the TierZ mixins when `tiered` is absent.
- `mixin/MobEntityAccessor.java`: Accessor for a mob's per-slot equipment drop chance.
- `mixin/tiered/TieredAttributeMixin.java`: Applies reforge pity/floor at the first `SortList` call, and the total-preserving floor, absolute Unique share and mob rarity buff at the final sort.
- `mixin/tiered/TieredReforgeMixin.java`: Blocks Unique reforges, sets the reforge floor/counter context, and updates the pity counter only after a successful reforge.
- `src/client/java/com/neuromuser/adaptivedifficulty/client/AdaptiveDifficultyClient.java`: Client entrypoint; registers the item tooltip and the reforge odds panel.
- `src/client/java/com/neuromuser/adaptivedifficulty/client/ReforgeOddsPanel.java`: Side panel rendered only on TierZ's `ReforgeScreen`.
- `src/client/java/com/neuromuser/adaptivedifficulty/client/TieredClientReflection.java`: Reflection-only TierZ data access for the panel. No TierZ class may appear in its constant pool.
- `src/main/resources/adaptive-difficulty.mixins.json`: Mixin list; the config plugin gates `mixin.tiered.*` on `FabricLoader#isModLoaded("tiered")`.
- `tools/reforge_metrics.py`: Reproducible generator for the reforge tables in `BALANCE.md`.
- `BALANCE.md`: All numeric balance tables and the reforge model assumptions.
- `../adaptive-difficulty-dev-tools`: External server-side test harness. Update its assertions and manual checklist whenever behavior or balance changes.

## Coding & Compatibility Conventions
1. **Minecraft 1.21.1 APIs:**
   - Always use `Identifier.of("namespace", "path")` instead of the removed/private `new Identifier(...)` constructor.
   - Use `Registries.ITEM.get(id)` and treat `null`/`Items.AIR` as "item unavailable" before spawning `ItemEntity` drops.
   - Read enchantment levels through the dynamic registry (`RegistryKeys.ENCHANTMENT` + `RegistryEntry`), never through hardcoded numeric ids.
2. **Strict Soft-Dependency Isolation:**
   - Integrations with external mods (such as `tierz` or `gemstones`) MUST remain optional.
   - Never reference classes from external mods directly in core classes if doing so could trigger `NoClassDefFoundError` when those mods are absent.
   - Gate integration logic behind `FabricLoader.getInstance().isModLoaded("<modid>")` and resolve external items/blocks via `Registries`.
   - Resolve registry items at use time (not in a static initializer) so registration order between mods cannot leave a stale `null`/`Items.AIR` cached forever.
   - If you add a mixin that targets an optional mod, gate it with a mixin config plugin (see `AdaptiveMixinPlugin`) so a missing target mod cannot break startup; keep runtime handlers reflection-only so their constant pool has no external-mod references.
   - Client code that touches TierZ (`ReforgeOddsPanel`, `TieredClientReflection`, `AdaptiveDifficultyClient`) must stay reflection/string-only; never import a TierZ class there.
3. **TierZ version target:**
   - The project compiles against the **TierZ 1.3.7** API because the 1.3.9 jar was built with a newer Loom version.
   - Runtime behavior requires **TierZ 1.3.9+** for `tieredPending` (mob gear) and `isReforgeReady` (Unique lock). `fabric.mod.json` advertises `>=1.3.9`.
   - Because `isReforgeReady` does not exist in the 1.3.7 compile target, its `@Inject` uses `remap = false`. Do not remove that flag without either upgrading the compile target or accepting a remap warning that can become a runtime failure.
4. **Scope Boundary:**
   - Only create or edit files inside this repository and `../adaptive-difficulty-dev-tools`. Never edit or create files inside `../legendary-gemstones`.
5. **Scope of Changes:**
   - Do not add unrelated refactors or reformat untouched files. Keep diffs focused on the requested feature.
6. **Documentation and test parity:**
   - Any behavior or balance change must update code, `BALANCE.md`, the relevant rule summaries in `README.md`, and the dev-tools assertions/checklist in the same change.

## Implemented Feature: Legendary Gemstones Geode Drops
`event/GemstoneDropHandler.java` adds optional geode drops without compiling against Legendary Gemstones classes.

- **Registration:** `AdaptiveDifficulty#onInitialize` registers a combined `ServerLivingEntityEvents.AFTER_DEATH` callback only when `FabricLoader.getInstance().isModLoaded("gemstones")`. It calls `GemstoneDropHandler::onLivingEntityDeath` first and `KillRateTracker::onLivingEntityDeath` second, so a kill never penalizes its own drop. The handler repeats the same check as a defensive guard.
- **Trigger:** a `HostileEntity` whose `DamageSource#getAttacker()` is a `ServerPlayerEntity` (this covers melee and projectile kills). Environmental deaths, passive mobs, and pet kills never roll.
- **Item resolution:** `Registries.ITEM.get(Identifier.of("gemstones", "stone_geode" | "deepslate_geode"))`. If an item is missing (`null`/`Items.AIR`), its roll is skipped and the other geode can still drop.
- **Drop spawn:** `new ItemEntity(ServerWorld, entity.getX(), entity.getY() + 0.25, entity.getZ(), new ItemStack(item))`, then `setToDefaultPickupDelay()` and `ServerWorld#spawnEntity`.
- **Tuning:** all balance constants live at the top of `GemstoneDropHandler`.

See `BALANCE.md §4.1` for the drop table. Key rules:
- Deepslate is rolled first; stone is only rolled if deepslate did not drop, so a kill yields at most one geode.
- Looting multiplies the deepslate chance by `1 + 0.25 * level` (via `EnchantmentHelper.getEquipmentLevel`, so equipped armor counts) and caps it at 20%.
- Farm damping multiplies both final chances **after** the Looting bonus and the 20% cap, so the penalty cannot be cancelled out.
- 0% at low difficulty preserves early-game mining; stone scales with difficulty; deepslate is the endgame / deep-cave reward.
- Do not remove the `HostileEntity` check to open these drops to passive mobs; that would turn passive mob farms into geode farms.

## Implemented Feature: Mob Gemstone Socketing
`event/GemstoneMobSocketHandler.java` sockets combat gems into hostile mob gear without compiling against Legendary Gemstones classes.

- **Registration:** `AdaptiveDifficulty#onInitialize` registers `ServerEntityEvents.ENTITY_LOAD` only when `FabricLoader.getInstance().isModLoaded("gemstones")`. The handler repeats the check as a defensive guard.
- **Hook:** Fabric `ServerEntityEvents.ENTITY_LOAD` (`fabric-lifecycle-events-v1`, already part of the required Fabric API). It fires when an entity starts being tracked/loaded into a `ServerWorld`, including chunk reloads.
- **Eligibility:** `HostileEntity` that is alive, with a non-spectator player within 128 blocks. The nearest player's `DifficultyHelper#getDifficulty` decides the roll.
- **Determinism:** `new Random(uuid.mostSigBits ^ uuid.leastSigBits)`. The same mob therefore rolls the same outcome when its chunk reloads.
- **Idempotency:** if any equipment slot already contains a real gem, the whole mob is skipped. This prevents stacking on reload and leaves player-dropped gemmed gear alone.
- **Reflection target:** `name.modid.core.api.modifiers.helpers.GemstoneSlotHelper`:
  - `getGemstones(ItemStack)` → `GemstoneComponent[]` (idempotency check; inspect `gemstoneType()` and treat `EMPTY`/`LOCKED`/`UNDEFINED` as empty).
  - `getFirstEmptySlotIndex(ItemStack)` → `Integer` (also lazily initializes sockets for valid items).
  - `setGemstoneByIndex(ItemStack, int, GemstoneItem)` (rebuilds the item's `ATTRIBUTE_MODIFIERS`; vanilla applies them on the mob's next equipment tick).
  - The `setGemstoneByIndex` overload is found by name/arity rather than resolving `GemstoneItem` at compile time.
- **Gem item resolution:** `Registries.ITEM.get(Identifier.of("gemstones", "<type>_gemstone_<crude|refined|flawless|radiant>"))`. Missing items are skipped.
- **Equipment targeting:** mainhand `SwordItem` (MELEE pool) or `BowItem`/`CrossbowItem` (RANGED pool) first, then shuffled `ArmorItem` pieces (ARMOR pool). Axes, tridents, hoes and empty hands are skipped.
- **Caps:** at most 2 socketed items per mob, one gem per item, no duplicate gem types. A mob with only one eligible item gets one gem even at Nightmare.
- **Elite detection:** `RaiderEntity#isCaptain()`, `PatrolEntity#isPatrolLeader()`, or `WitherSkeletonEntity`. Used only for the Nightmare quality pool.
- **Failure mode:** if the Gemstones API or an item cannot be resolved, log one warning and skip that item/mob instead of crashing.
- **Tuning:** all balance constants live at the top of `GemstoneMobSocketHandler`.

See `BALANCE.md §4.2` for socket chances, quality pools and the gem whitelist. Invariants:
- Legendary Gemstones has **no POLISHED quality**. The enum is `NONE, CRUDE, REFINED, FLAWLESS, RADIANT, MYTHIC, AMPLIFIER`; legacy `*_gemstone_polished` item ids are aliases for `REFINED`.
- Excluded on purpose: axes/pickaxes/shovels (Gemstones `TOOLS` category), tridents (no category), `ENDER_SCALE` (MYTHIC-only), and every on-hit/event gem (its handlers require a `ServerPlayerEntity`).
- Do not socket `MYTHIC`/`AMPLIFIER` gems: they bypass the quality ladder.

## Implemented Feature: Kill-Rate Farm Damping
`event/KillRateTracker.java` dampens Gemstones rewards when a player kills hostile mobs faster than normal.

- **Window:** `WINDOW_MILLIS = 30_000`, in-memory `Map<UUID, Deque<Long>>` on the server thread. Cleared on `SERVER_STOPPED`; swept every 20 ticks by `ServerTickEvents.END_SERVER_TICK`.
- **Counting:** only `HostileEntity` deaths whose `DamageSource#getAttacker()` is a `ServerPlayerEntity` (melee or projectile). Pet kills and environmental deaths do not count.
- **Formula:** `multiplier = clamp(1 - 0.05 * max(0, kills - 5), 0.25, 1.0)`.
- **Consumers:** `GemstoneMobSocketHandler` multiplies the socket chance at mob load; `GemstoneDropHandler` multiplies both geode chances at kill time.
- **Ordering rule:** the geode roll runs before `KillRateTracker` records the kill, so a kill never penalizes its own drop. Do not reorder these two calls in `AdaptiveDifficulty`.
- **Known limitation:** automated kill chambers that do not use direct player damage do not build heat. Switching to "all hostile deaths near a player" would be a small, isolated change.

See `BALANCE.md §4.3` for the multiplier table.

## Implemented Feature: TierZ Mob Gear and Player Reforge
`event/TieredMobGearHandler.java`, `event/TieredContext.java`, `event/TieredRarity.java`, `event/TieredReforgeData.java`, `event/TieredReforgeProfile.java`, `event/TieredReforgeMath.java` and `mixin/tiered/*` provide the optional TierZ integration. The mob handler and the client panel are reflection-only; the two TierZ mixins are gated by `mixin/AdaptiveMixinPlugin.java` when `tiered` is absent.

### Common integration rules
- **Registration:** `AdaptiveDifficulty#onInitialize` registers `ServerEntityEvents.ENTITY_LOAD` only when `FabricLoader.getInstance().isModLoaded("tiered")`. The handler repeats the check as a defensive guard.
- **Compile/runtime target:** see the TierZ version section above. TierZ 1.3.9 itself requires Java 21+, Fabric Loader 0.18.4+, Fabric API 0.116.8+, Cloth Config 15.0.140+ and libz.
- **Mob eligibility:** alive `HostileEntity` with a non-spectator player within 128 blocks. The nearest player's `DifficultyHelper#getDifficulty` decides the roll. Hostile mobs with no nearby player are suppressed but receive no difficulty gear.
- **Suppression:** at `ENTITY_LOAD`, the handler clears TierZ's `tieredPending` field on hostile mobs so TierZ's own 100% first-tick pass does not add a vanilla modifier first. Mobs outside the `HostileEntity` hierarchy keep TierZ's default. The field is annotated `@Unique`, so Mixin renames it at load time; `findTieredPendingField` scans `MobEntity`'s declared boolean fields for the `tieredPending` fragment instead of guessing the prefix.
- **Config:** if TierZ's `entityItemModifier` option is false, the handler returns without adding gear or suppressing.
- **Determinism/idempotency:** `new Random(uuid.mostSigBits ^ uuid.leastSigBits)`; if any equipment slot already has a TierZ attribute, the whole mob is skipped, so chunk reloads cannot stack pieces.
- **Application:** `ModifierUtils.setItemStackAttribute(null, stack, false)` via reflection, with `TieredContext` setting the mob rarity buff for the duration of the call. `TieredAttributeMixin` divides the highest weights (normally common/uncommon) by the buff, mirroring TierZ's luck reforge weight reduction.
- **Drop chance:** modified pieces are raised to the difficulty's drop chance only if their current chance is positive and lower; `MobEntityAccessor#invokeGetDropChance` reads the protected value, and `setEquipmentDropChance` writes it.
- **Failure mode:** API/reflection failures log once and skip the integration; the mod does not crash when TierZ is absent or its API changes.

See `BALANCE.md §2` for the mob gear table. `TieredAttributeMixin` applies the rarity buff only when `TieredContext` has a mob buff >1.0; player rolls and previews keep TierZ's normal weights. Do not reintroduce a difficulty-scaled player reforge path: it allowed rerolling gear by switching to Nightmare.

### Player reforge rules
Difficulty never affects player reforge weights. The following rules are difficulty-independent.

- **Profile selection:** item id path starting with `netherite_` → `NETHERITE`; `diamond_` → `DIAMOND`; everything else (iron/below, bows, crossbows, tridents, shields, elytra, fishing rods) → `LOW`.
- **Netherite floor:** with a netherite ingot in slot 0, the floor is `max(Rare, current rarity)` and never downgrades. Without a netherite ingot there is no floor, but the 8-success guarantee still applies.
- **Diamond/low floor:** `max(Common, current rarity - 1)`, so the worst case is one rarity level down per reforge. A netherite ingot raises the floor to at least Rare without forcing a downgrade.
- **Fallback:** if the item's valid attribute pool cannot reach the floor (small custom pools), `TieredAttributeMixin` falls back to the best available rarity instead of producing an all-zero weight list.
- **Netherite guarantee:** the counter stores prior successful reforges, capped at **7**. The next reforge's Unique chance is `N/7`; the 8th successful reforge is guaranteed Unique. The tooltip shows `N/8`.
- **Unique is terminal:** an item whose current rarity is Unique cannot be reforged. `TieredReforgeMixin` forces `isReforgeReady` false, which makes TierZ darken and disable the button, and also cancels `reforge` as a server-side second guard. The counter resets to **0** on a Unique result.
- **Old counters:** values above the profile cap are clamped at read time. A legacy netherite count of 30 is treated as 7 prior successes and is immediately guarantee-ready. The custom-data value still caps at 64.
- **Storage:** `minecraft:custom_data` key `adaptive_difficulty_reforge_count`; read/write clamps to `0..64` (`TieredReforgeData.MAX_PITY_COUNT`). A zero removes the key.
- **Increment:** only when `ReforgeScreenHandler#reforge` consumes the catalyst (slot 0 count decreases). A blocked or failed roll restores the old tier and consumes nothing, so it must not advance.
- **Reset:** only on a Unique result; Legendary and lower keep the counter.
- **Weight scaling:** at counter > 0 the whole weight list is multiplied by `TieredReforgeProfile.WEIGHT_SCALE` (10) before bonuses are added, so fractional rates such as `+0.25` survive TierZ's integer weights. TierZ's normal `reforgeModifier` pass then runs on the scaled list.
- **Unique gating:** TierZ's reforge path adds `+1` to every valid attribute, so zero-weight Unique attributes enter at weight 1. `TieredAttributeMixin` removes that baseline and zeroes Unique below the profile's threshold. Do not remove this gate without recomputing the tables in `BALANCE.md`.
- **Absolute Unique:** Unique is not another relative weight. At the final sort, `TieredReforgeMath.applyAbsoluteUniquePreservingTotal` allocates an exact share (`round(fraction * total)`) to Unique and rescales non-Unique weights so the total is unchanged. This is why the rarity floor cannot amplify Unique.
- **Injection order:** pity and floor are applied at the first `SortList.concurrentSort` (`At.ordinal = 0`), before TierZ computes the total. The final sort (`ordinal = 1`) applies only total-preserving changes: the floor (needed for pools with two or fewer attributes, where TierZ skips the first sort), the absolute Unique share, and the mob buff. Never add pity at the final sort: the random index was already chosen from the earlier total.
- **Mob buff:** `applyRarityBuff` divides the highest weights and then rescales the whole list to the pre-buff total, so the random index remains valid. It is total-preserving; do not replace it with a plain division at the final sort.
- **Tooltip:** `AdaptiveDifficultyClient` shows prior successes as `N/8` for netherite and `N/64` for diamond/low while the counter is above zero, plus a purple `Unique — reforge locked` line. Lang keys: `tooltip.adaptive-difficulty.reforge_count`, `tooltip.adaptive-difficulty.reforge_locked`.
- **Odds panel:** `ReforgeOddsPanel` registers on `ScreenEvents.AFTER_INIT` for the exact TierZ `ReforgeScreen` class and draws a side panel. It reads the item slot 1 / catalyst slot 0, uses `TieredReforgeMath.simulateNextReforge` and the reflected TierZ pool, and is labelled approximate because it does not model luck/LevelZ. It is client-only and must remain reflection-only.

See `BALANCE.md §3` for floor/counter rules and all per-profile, cumulative and headline probability tables. Do not copy those tables into this file or README.

## Balance Change Protocol
When changing any numeric balance value:

1. Change the source constant in the focused handler or `Difficulty` (and, for reforge curves, `TieredReforgeProfile` plus the matching constants in `tools/reforge_metrics.py`).
2. Regenerate the reforge tables:
   ```bash
   python3 tools/reforge_metrics.py
   ```
   Update `BALANCE.md` from the result; never hand-edit generated table rows.
3. Update the rule summary in `README.md` only if the player-facing rule changed. Do not duplicate tables there.
4. Update `AGENTS.md` only if architecture, gating or an invariant changed.
5. Update the dev-tools assertions and manual checklist in `../adaptive-difficulty-dev-tools` when a test depends on the old number or behavior.
6. Run:
   ```bash
   ./gradlew clean build
   ../adaptive-difficulty-dev-tools/run-all.sh
   ```
7. Report the new tables/metrics and any behavior change in the commit message.

## Lessons Learned / Invariants
- **Final sort runs after the random index.** Any change there must preserve the total. Directly adding or removing weight at the final sort makes TierZ's index fall through to its uniform fallback.
- **First sort only runs when `reforge && poolSize > 2`.** Small pools need the total-preserving floor at the final sort; do not assume the first sort always ran.
- **TierZ adds `+1` to every valid reforge attribute.** Unique must be explicitly zeroed below its threshold, or every item gets a baseline Unique chance.
- **Use the profile cap, not the storage cap, for curves.** `TieredReforgeData.MAX_PITY_COUNT` is 64 for backward compatibility; netherite's effective cap is 7.
- **Old counts must remain guarantee-ready.** Clamping at read time is deliberate; do not "normalize" stored legacy values on load only, because items in inventories may not be revisited.
- **Unique is terminal.** The button-disable path is `isReforgeReady` → `updateResult` → `ReforgeReadyPacket` → `ReforgeScreen$ReforgeButton.setDisabled`. The server-side `reforge` cancel is required as a second guard.
- **Success detection is catalyst consumption.** Do not increment the counter on a reforge call that did not decrease slot 0; TierZ restores the old tier and consumes nothing on a failed roll.
- **`isReforgeReady` is a 1.3.9-only method.** The project compiles against 1.3.7, so that injection uses `remap = false`. Keep the runtime dependency at `>=1.3.9` and re-run the TierZ startup test.
- **The client panel must stay reflection-only.** TierZ class names may appear only as strings in `TieredClientReflection`/`ReforgeOddsPanel`; a direct import would break clients without TierZ.
- **`ScreenEvents.AFTER_INIT` can fire more than once for a screen instance.** The panel keeps a weak set so it never registers duplicate render callbacks.
- **Do not hand-edit generated tables.** `tools/reforge_metrics.py` is the model; `BALANCE.md` is the published output.
- **Keep the dev-tools suite current.** Every new test or bug fix should add/extend a check so the same regression cannot return silently.

## Documentation Upkeep (MANDATORY)
- Any change to features, integrations, commands, dependencies, architecture, or balance numbers MUST update `BALANCE.md` (tables/curves) and the relevant rule summaries in `README.md` and `AGENTS.md` in the same change.
- `BALANCE.md` is the only place that contains numeric balance tables. README/AGENTS must link to it instead of duplicating it.
- Keep the reforge tables in sync with `TieredReforgeProfile`, `TieredReforgeData`, `TieredReforgeMath`, `tools/reforge_metrics.py` and the Unique-gating logic in `TieredAttributeMixin`.
- Keep the TierZ mob gear table in sync with `TieredMobGearHandler` and `Difficulty#getTieredzRarityBuff`; the netherite floor is **Rare** + no downgrade.
- Keep the geode, socket and kill-rate tables in sync with their handlers.
- When TierZ's `tieredPending` field, reforge slot layout, `isReforgeReady`/`reforge` signatures, or `SortList` call shape changes, update `TieredMobGearHandler`, `TieredReforgeMixin`, `TieredAttributeMixin` and the dev-tools startup checks together.
- When adding a new optional integration, document its gating, its new files, and its `"suggests"` entry in `fabric.mod.json`.
- When a command or permission changes, update the command table in `README.md` as well.
- Update `../adaptive-difficulty-dev-tools/README.md`, `run-static.sh` and the manual checklist with every behavior change that the suite can observe.

## Verification Checklist
- Confirm `fabric.mod.json` lists optional integrations (`tiered`, `gemstones`) under `"suggests"`, with `tiered` requiring `>=1.3.9`.
- Confirm `BALANCE.md`, `README.md` and `AGENTS.md` describe the current feature set and rules without stale numbers.
- Confirm the geode drop table in `BALANCE.md` matches `GemstoneDropHandler`.
- Confirm the socket table and gem whitelist match `GemstoneMobSocketHandler`, and the multiplier table matches `KillRateTracker`.
- Confirm the TierZ mob gear table matches `TieredMobGearHandler` and `Difficulty#getTieredzRarityBuff`.
- Confirm the reforge floor/counter rules and tables match `TieredReforgeProfile`, `TieredReforgeMath` and `TieredReforgeData`.
- Confirm the netherite floor is **Rare** + strict no-downgrade, diamond/low allow at most one level down, and a netherite ingot raises the floor to at least Rare for all profiles.
- Confirm the netherite counter caps at 7, `N/7` produces the `0/14.3/28.6/42.9/57.1/71.4/85.7/100%` guarantee, and the 8th success is guaranteed Unique.
- Confirm old netherite counters (`>=7`) are treated as guarantee-ready, and the stored custom-data value still caps at 64.
- Confirm a Unique result resets the counter to 0 and locks the item; the reforge button is darkened/disabled and the server-side `reforge` is cancelled.
- Confirm the pity counter is stored under `adaptive_difficulty_reforge_count`, increments only on catalyst-consuming reforges, and resets only on Unique.
- Confirm the client tooltip shows `N/8` for netherite and `N/64` for diamond/low, plus the Unique lock line.
- Confirm the odds panel appears only on TierZ's reforge screen, shows prior count/floor/catalyst/per-rarity odds, handles Unique/empty/no-pool/unavailable states, and is labelled approximate.
- Confirm the jar contains the `client` entrypoint, `BALANCE.md` is present in the repository, and `assets/adaptive-difficulty/lang/en_us.json` contains all panel/rarity/lock keys.
- Confirm the built jar contains `META-INF/jars/cardinal-components-base-*.jar` and `META-INF/jars/cardinal-components-entity-*.jar` so CCA stays bundled.
- Confirm compiled `GemstoneMobSocketHandler`/`GemstoneDropHandler` classes contain no `name/modid` references (`javap -p -c ... | grep name/modid`), so the mod starts without Gemstones.
- Confirm compiled `TieredMobGearHandler`, `AdaptiveMixinPlugin`, `TieredReforgeMath`, `TieredReforgeProfile` and the client classes contain no `draylar/tiered` references. The only permitted slashed reference is inside the gated `mixin/tiered/*` classes.
- Confirm `adaptive-difficulty.mixins.json` lists the plugin plus `tiered.TieredAttributeMixin` and `tiered.TieredReforgeMixin`, and that `AdaptiveMixinPlugin` skips them when TierZ is absent.
- Start the game without TierZ and confirm the mixin plugin skips the TierZ mixins (no startup crash) and the client panel/tooltip fail soft.
- In-game: reforge a fresh netherite item **with a netherite ingot** and confirm every result is Rare or better; reforge a Legendary netherite item and confirm it never downgrades.
- In-game: reforge a diamond/low item at Legendary and confirm the worst result is Epic, and that a netherite ingot raises a low item's floor to Rare.
- In-game: preset a netherite count of 7 (and a legacy count of 30) and confirm the next successful reforge is Unique with a 100% chance.
- In-game: get a Unique item and confirm the reforge button is dark/disabled, clicking does nothing, and `/data get` shows counter 0.
- In-game: open the TierZ reforge screen and confirm the panel appears beside it with plausible odds; change the catalyst and confirm the floor/catalyst lines update. Resize/close/reopen and confirm no duplicate panel rendering.
- In-game: spawn hostile mobs at Normal/Hard/Nightmare near a player and confirm modifier chance, piece count, and drop chance; reload chunks and confirm no extra modifiers are added. Confirm Peaceful/Easy hostile mobs get no difficulty gear and passive mobs keep TierZ defaults.
- Run `./gradlew clean build` after every change and resolve any compiler warnings or mixin refmap errors before finishing.
- Run the full dev-tools suite: `../adaptive-difficulty-dev-tools/run-all.sh`.
