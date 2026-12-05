# AGENTS.md — Adaptive Difficulty (Fabric 1.21.1)

## Git & Version Guardrails (MANDATORY FIRST STEP)
- Before modifying any files, check `git branch --show-current` and `minecraft_version` in `gradle.properties`:
  - **This repository (`adaptive-difficulty-fabric-compat`):** MUST be on the `1.21.1` branch (`minecraft_version=1.21.1`). If another branch is checked out, switch to `1.21.1` before proceeding.
  - **Reference repository (`../legendary-gemstones`):** Only targets Minecraft `1.21.1` and uses `master` as its branch. Confirm it is on `master` and treat it strictly as read-only.

## Project Overview
- **Mod ID:** `adaptive-difficulty` (as declared in `fabric.mod.json`)
- **Base Package / Internal Namespace:** `com.neuromuser.adaptivedifficulty` / `adaptivedifficulty` (used by the CCA component id `adaptivedifficulty:player_difficulty`)
- **Target Platform:** Minecraft `1.21.1` (Fabric Loader + Fabric API)
- **Java Release Target:** 17
- **Build & Verify Command:** `./gradlew build`
- **Documentation:** `README.md` is user-facing; this file is agent-facing. Both must describe the current code.

## Repository Architecture
- `AdaptiveDifficulty.java`: Main mod entrypoint (`ModInitializer`). Register server events and optional mod integrations here.
- `Difficulty.java` & `DifficultyHelper.java`: Core difficulty values and helper methods used to query/set a player's difficulty. New difficulty-scaled balance values belong here or in a focused integration handler.
- `network/AdaptiveComponents.java` & `PlayerDifficultyData.java`: Cardinal Components data for per-player difficulty state (auto-synced, copied on respawn, defaults to `NORMAL`).
- `build.gradle`: Cardinal Components `base` + `entity` 6.1.3 are resolved from `org.ladysnake.cardinal-components-api` and bundled via `include`; the legacy `dev.onyxstudios` POM is only a relocation and does not bundle the module jars.
- `DamageHandler.java` + `mixin/DamageMixin.java`: Player damage scaling and starvation rules.
- `PlayerTickHandler.java` + `mixin/PlayerEntityMixin.java`: Peaceful hunger upkeep, starvation damage, and exhaustion (hunger drain) modifier.
- `event/ExperienceHandler.java`: Bonus mob XP based on the difficulty of nearby players (16-block radius, highest multiplier wins).
- `event/GemstoneDropHandler.java`: Optional Legendary Gemstones integration — difficulty-scaled geode drops from player kills (details below).
- `event/GemstoneMobSocketHandler.java`: Optional Legendary Gemstones integration — difficulty-scaled gem socketing on hostile mob gear (details below).
- `event/KillRateTracker.java`: In-memory per-player 30-second hostile-kill window used to dampen Gemstones rewards during heavy farming.
- `mixin/LivingEntityAccessor.java`: Accessor used to obtain a mob's dropped XP value.
- `event/TieredMobGearHandler.java`: Optional TierZ integration — difficulty-scaled hostile mob gear and equipment drop chance (reflection-only; details below).
- `event/TieredContext.java`, `event/TieredRarity.java`, `event/TieredReforgeData.java` & `event/TieredReforgeProfile.java`: Thread-local TierZ roll/reforge context, rarity ranking, the per-item pity counter, and the diamond/netherite/low pity curves used by the TierZ mixins.
- `mixin/AdaptiveMixinPlugin.java`: Skips the TierZ mixins when `tiered` is absent.
- `mixin/MobEntityAccessor.java`: Accessor for a mob's per-slot equipment drop chance.
- `mixin/tiered/TieredAttributeMixin.java`: Applies per-item reforge pity and the netherite floor before TierZ's total weight is computed, and applies the total-preserving mob rarity buff at the final sort.
- `mixin/tiered/TieredReforgeMixin.java`: Captures the netherite catalyst, sets the minimum reforge rarity, and increments/resets the per-item pity counter after a successful reforge.
- `src/client/java/com/neuromuser/adaptivedifficulty/client/AdaptiveDifficultyClient.java`: Client-only `ItemTooltipCallback` that shows `Reforges: N/64`; registered through the `client` entrypoint.
- Mixins are configured in `src/main/resources/adaptive-difficulty.mixins.json`; the config plugin gates `mixin.tiered.*` on `FabricLoader#isModLoaded("tiered")`.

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
   - If you add a mixin that targets an optional mod, gate it with a mixin config plugin (see `AdaptiveMixinPlugin`) so a missing target mod cannot break startup; keep the runtime handler reflection-only so its constant pool has no external-mod references.
3. **Scope Boundary:**
   - Only create or edit files inside this repository. Never edit or create files inside `../legendary-gemstones`.
4. **Scope of Changes:**
   - Do not add unrelated refactors or reformat untouched files. Keep diffs focused on the requested feature.

## Implemented Feature: Legendary Gemstones Geode Drops
`event/GemstoneDropHandler.java` adds optional geode drops without compiling against Legendary Gemstones classes.

- **Registration:** `AdaptiveDifficulty#onInitialize` registers a combined `ServerLivingEntityEvents.AFTER_DEATH` callback only when `FabricLoader.getInstance().isModLoaded("gemstones")`. It calls `GemstoneDropHandler::onLivingEntityDeath` first and `KillRateTracker::onLivingEntityDeath` second, so a kill never penalizes its own drop. The handler repeats the same check as a defensive guard.
- **Trigger:** a `HostileEntity` whose `DamageSource#getAttacker()` is a `ServerPlayerEntity` (this covers melee and projectile kills). Environmental deaths, passive mobs, and pet kills never roll.
- **Item resolution:** `Registries.ITEM.get(Identifier.of("gemstones", "stone_geode" | "deepslate_geode"))`. If an item is missing (`null`/`Items.AIR`), its roll is skipped and the other geode can still drop.
- **Drop spawn:** `new ItemEntity(ServerWorld, entity.getX(), entity.getY() + 0.25, entity.getZ(), new ItemStack(item))`, then `setToDefaultPickupDelay()` and `ServerWorld#spawnEntity`.
- **Tuning:** all balance constants live at the top of `GemstoneDropHandler`.

### Drop chances (must stay in sync with `GemstoneDropHandler`)
| Difficulty | Stone geode | Deepslate (y >= 0) | Deepslate (y < 0) |
|---|---|---|---|
| Peaceful | 0% | 0% | 0% |
| Easy | 0% | 0% | 0% |
| Normal | 3% | 0% | 2% |
| Hard | 9% | 0% | 4% |
| Nightmare | 15% | 5% | 7% |

- Deepslate is rolled first; stone is only rolled if deepslate did not drop, so a kill yields **at most one geode**.
- Looting: the deepslate chance is multiplied by `1 + 0.25 * level` (via `EnchantmentHelper.getEquipmentLevel`, so equipped armor counts) and capped at 20%.
- Farm damping: both final chances are multiplied by `KillRateTracker#getMultiplier(killer)` **after** the Looting bonus and the 20% cap, so the penalty cannot be cancelled out.
- Balance intent: 0% at low difficulty preserves early-game mining; stone scales with difficulty; deepslate is the endgame / deep-cave reward.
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

### Socket chances and qualities (must stay in sync with `GemstoneMobSocketHandler`)
| Difficulty | Socket chance | Items socketed | Quality per gem |
|---|---|---|---|
| Peaceful | 0% | — | — |
| Easy | 0% | — | — |
| Normal | 5% | 1 | CRUDE 100% |
| Hard | 10% | 1 | CRUDE 65%, REFINED 35% |
| Nightmare | 15% | 1 (75%) / 2 (25%) | REFINED 60%, FLAWLESS 40% |
| Nightmare elite | 15% | 1 (60%) / 2 (40%) | FLAWLESS 85%, RADIANT 15% (max 1 radiant per mob) |

### Gem whitelist (only attribute gems that work on non-player `LivingEntity`)
| Gear | Gems | Effect used |
|---|---|---|
| Sword (MELEE) | OPAL | Attack damage |
| Bow / crossbow (RANGED) | PYRITE, ZIRCON, OPAL | Arrow damage, projectile speed |
| Armor (ARMOR) | RUBY, TOPAZ, PYRITE, CELESTINE, OPAL | Max health, armor/toughness, evasion, movement speed, attack damage |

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

| Kills in last 30s | Multiplier |
|---|---|
| 0–5 | 100% |
| 8 | 85% |
| 10 | 75% |
| 15 | 50% |
| 20+ | 25% |

## Implemented Feature: TierZ Mob Gear and Netherite Reforge Floor
`event/TieredMobGearHandler.java`, `event/TieredContext.java`, `event/TieredRarity.java`, and `mixin/tiered/*` provide the optional TierZ integration. The mob handler is reflection-only; the two TierZ mixins are gated by `mixin/AdaptiveMixinPlugin.java` when `tiered` is absent.

- **Registration:** `AdaptiveDifficulty#onInitialize` registers `ServerEntityEvents.ENTITY_LOAD` only when `FabricLoader.getInstance().isModLoaded("tiered")`. The handler repeats the check as a defensive guard.
- **Compile/runtime target:** the project compiles against the TierZ 1.3.7 API because the 1.3.9 jar was built with a newer Loom than this build uses. Runtime behavior requires **TierZ 1.3.9+** for the `tieredPending` field; older versions keep TierZ's default mob modifiers and do not get the new mob-gear scaling. TierZ 1.3.9 itself requires Java 21+, Fabric Loader 0.18.4+, Fabric API 0.116.8+, Cloth Config 15.0.140+ and libz.
- **Anvil/reforge rule:** difficulty does not affect player anvil/reforge rerolls. The old `TieredRarityMixin` player buff was removed. `TieredReforgeMixin` sets a difficulty-independent floor when slot 0 is a netherite ingot: at least **Epic**, and never below the item's current rarity. If the item's valid attribute pool cannot reach the floor, `TieredAttributeMixin` falls back to the best available rarity instead of producing an all-zero weight list.
- **Mob eligibility:** alive `HostileEntity` with a non-spectator player within 128 blocks. The nearest player's `DifficultyHelper#getDifficulty` decides the roll. Hostile mobs with no nearby player are suppressed but receive no difficulty gear.
- **Suppression:** at `ENTITY_LOAD`, the handler clears TierZ's `tieredPending` field on hostile mobs so TierZ's own 100% first-tick pass does not add a vanilla modifier first. Mobs outside the `HostileEntity` hierarchy keep TierZ's default. The field is annotated `@Unique`, so Mixin renames it at load time; `findTieredPendingField` scans `MobEntity`'s declared boolean fields for the `tieredPending` fragment instead of guessing the prefix.
- **Config:** if TierZ's `entityItemModifier` option is false, the handler returns without adding gear or suppressing.
- **Determinism/idempotency:** `new Random(uuid.mostSigBits ^ uuid.leastSigBits)`; if any equipment slot already has a TierZ attribute, the whole mob is skipped, so chunk reloads cannot stack pieces.
- **Application:** `ModifierUtils.setItemStackAttribute(null, stack, false)` via reflection, with `TieredContext` setting the mob rarity buff for the duration of the call. `TieredAttributeMixin` divides the highest weights (normally common/uncommon) by the buff, mirroring TierZ's luck reforge weight reduction.
- **Drop chance:** modified pieces are raised to the difficulty's drop chance only if their current chance is positive and lower; `MobEntityAccessor#invokeGetDropChance` reads the protected value, and `setEquipmentDropChance` writes it.
- **Reforge weight filter:** `TieredAttributeMixin` uses `@ModifyArg` on `SortList.concurrentSort(List, List[])` index 1. TierZ passes `[weights, ids]`; the mixin detects which list is weights, ranks candidates by the attribute id (falling back to the data-loader weight), and zeroes weights below the floor.
- **Failure mode:** API/reflection failures log once and skip the integration; the mod does not crash when TierZ is absent or its API changes.

### TierZ mob gear balance (must stay in sync with `TieredMobGearHandler` and `Difficulty#getTieredzRarityBuff`)
| Difficulty | Modifier chance | Max modified pieces | Rarity buff | Drop chance |
|---|---|---|---|---|
| Peaceful | 0% | — | — | — |
| Easy | 0% | — | — | — |
| Normal | 50% | 1 | ×1.0 | 10% |
| Hard | 75% | 1 | ×1.4 | 20% |
| Nightmare | 100% | 2 | ×2.5 | 30% |

- `TieredAttributeMixin` applies the buff only when `TieredContext` has a mob buff >1.0; player rolls and previews keep TierZ's normal weights.
- Netherite floor: **Epic** minimum, and `max(currentRarity, Epic)`; never a downgrade unless the item's attribute pool cannot reach that rarity, in which case the best available rarity is used. Difficulty-independent.
- Do not reintroduce a difficulty-scaled player reforge path: it allowed rerolling for other players or switching to Nightmare to exploit the anvil.

### Per-item reforge pity (must stay in sync with `TieredReforgeData` and `TieredReforgeProfile`)
- **Storage:** `minecraft:custom_data` key `adaptive_difficulty_reforge_count`; capped at **64**.
- **Increment:** only when `ReforgeScreenHandler#reforge` consumes the catalyst (slot 0 count decreases). A blocked or failed roll restores the old tier and consumes nothing, so it must not advance.
- **Reset:** only on a **Unique** result; Legendary and lower keep the counter.
- **Profile selection:** item id path starting with `netherite_` → `NETHERITE`; `diamond_` → `DIAMOND`; everything else (iron/below, bows, crossbows, tridents, shields, elytra, fishing rods) → `LOW`.
- **Unique gating:** TierZ's reforge path adds +1 to every valid attribute, so zero-weight unique attributes enter at weight 1. `TieredAttributeMixin` removes that +1 and zeroes unique candidates below the profile's `uniqueStart`. This is deliberate: unique is a pity reward, not a baseline reforge result. Do not remove the gate without recomputing the tables and updating both docs.
- **Weight scaling:** at counter > 0 the whole weight list is multiplied by `TieredReforgeProfile.WEIGHT_SCALE` (10) before bonuses are added, so fractional rates such as `+0.25` survive TierZ's integer weights. TierZ's normal `reforgeModifier` pass then runs on the scaled list.
- **Injection order:** pity and floor are applied at the first `SortList.concurrentSort` (`At.ordinal = 0`), before TierZ computes the total. The final sort (`ordinal = 1`) re-applies the floor total-preservingly (needed for pools with two or fewer attributes, where TierZ skips the first sort) and applies the mob buff only. Never add pity at the final sort: the random index was already chosen from the earlier total.
- **Mob buff:** `applyRarityBuff` divides the highest weights and then rescales the whole list to the pre-buff total, so the random index remains valid. It is total-preserving; do not replace it with a plain division at the final sort.
- **Tooltip:** `AdaptiveDifficultyClient` (client entrypoint) shows `Reforges: N/64` in gray when the counter is above zero; lang key `tooltip.adaptive-difficulty.reforge_count`.

All tables below assume TierZ's default reforge config and zero player luck.

#### Diamond pity (strong)
Per reroll: `+0.50 Epic`, `+1.00 Legendary`, `+0.25 Unique`; Unique starts at **35**.

| Reforges already on item | Common | Uncommon | Rare | Epic | Legendary | Unique |
|---:|---:|---:|---:|---:|---:|---:|
| 0 | 42.5% | 30.2% | 15.1% | 8.5% | 3.8% | 0.0% |
| 20 | 33.4% | 23.6% | 11.7% | 13.8% | 17.5% | 0.0% |
| 40 | 28.5% | 20.1% | 9.9% | 16.2% | 24.6% | 0.8% |
| 50 | 25.9% | 18.3% | 9.0% | 17.3% | 27.4% | 2.1% |
| 64 | 23.0% | 16.2% | 8.0% | 18.5% | 30.6% | 3.7% |

- No Legendary/Unique in the first 20: **9.9%**; first 40: **0.10%**; first 64: effectively **0%**.
- Expected reforges to first Legendary/Unique: **11.0**. No Unique in the first 64: **56.8%**.

#### Netherite pity (mild)
Per reroll: `+0.00 Epic`, `+0.10 Legendary`, `+0.10 Unique`; Unique starts at **50**. The Epic floor and no-downgrade rule are unchanged.

| Reforges already on item | Epic start: Epic / Legendary / Unique | Legendary start: Legendary / Unique |
|---:|---|---|
| 0 | 66.7% / 33.3% / 0.0% | 100.0% / 0.0% |
| 20 | 60.0% / 40.0% / 0.0% | 100.0% / 0.0% |
| 40 | 52.9% / 47.1% / 0.0% | 100.0% / 0.0% |
| 50 | 50.0% / 50.0% / 0.0% | 100.0% / 0.0% |
| 55 | 47.4% / 49.7% / 2.9% | 94.4% / 5.6% |
| 60 | 44.8% / 49.7% / 5.5% | 90.0% / 10.0% |
| 64 | 43.1% / 49.5% / 7.4% | 86.9% / 13.1% |

- The Epic rows are conditional on the item still being Epic. In normal play a fresh Epic item becomes Legendary almost immediately (the chance of staying Epic for 20 reforges is about 0.01%), so the Legendary rows are the practical curve; at 64 the real split is **86.9% Legendary / 13.1% Unique**.
- No Unique in the first 64: **37.5%** from either starting rarity (a fresh Epic item upgrades long before Unique unlocks at 50). Expected first Unique: **63.2** reforges.

#### Low-tier pity (consistency)
Per reroll: `+0.25 Epic`, `+0.50 Legendary`, `+0.10 Unique`; Unique starts at **45**.

| Reforges already on item | Epic | Legendary | Unique |
|---:|---:|---:|---:|
| 0 | 8.5% | 3.8% | 0.0% |
| 20 | 11.4% | 11.4% | 0.0% |
| 40 | 13.8% | 17.5% | 0.0% |
| 50 | 15.1% | 18.3% | 0.4% |
| 64 | 16.3% | 21.1% | 1.2% |

## Documentation Upkeep (MANDATORY)
- Any change to features, integrations, commands, dependencies, architecture, or balance numbers MUST update **both** `AGENTS.md` and `README.md` in the same change.
- Keep the drop-chance table above in sync with the constants in `GemstoneDropHandler`; docs must not drift from code.
- Keep the socket chance/quality table in sync with `GemstoneMobSocketHandler`, and the multiplier table in sync with `KillRateTracker`.
- Keep the TierZ mob gear table in sync with `TieredMobGearHandler` and `Difficulty#getTieredzRarityBuff`, and keep the netherite floor documented as Epic + no downgrade.
- Keep the diamond/netherite/low pity tables in sync with `TieredReforgeProfile`, `TieredReforgeData` and the unique-gating logic in `TieredAttributeMixin`.
- When TierZ's `tieredPending` field, reforge slot layout, or `SortList` call shape changes, update `TieredMobGearHandler`, `TieredReforgeMixin`, and `TieredAttributeMixin` together.
- When adding a new optional integration, document its gating, its new files, and its `"suggests"` entry in `fabric.mod.json`.
- When a command or permission changes, update the command table in `README.md` as well.

## Verification Checklist
- Confirm `fabric.mod.json` lists optional integrations (`tiered`, `gemstones`) under `"suggests"`, with `tiered` requiring `>=1.3.9`.
- Confirm `README.md` and `AGENTS.md` describe the current feature set and balance numbers.
- Confirm the geode drop table in the docs matches the constants in `GemstoneDropHandler`.
- Confirm the socket table matches `GemstoneMobSocketHandler` and the multiplier table matches `KillRateTracker`.
- Confirm the TierZ mob gear table matches `TieredMobGearHandler` and `Difficulty#getTieredzRarityBuff`.
- Confirm the diamond/netherite/low pity tables match `TieredReforgeProfile` and `TieredReforgeData`, and that `TieredAttributeMixin` still removes TierZ's baseline +1 unique weight below `uniqueStart`.
- Confirm the pity counter is stored under `adaptive_difficulty_reforge_count`, caps at 64, increments only on successful reforges, and resets only on Unique.
- Confirm the jar contains the `client` entrypoint and `assets/adaptive-difficulty/lang/en_us.json`; start a dedicated server without TierZ and confirm the client tooltip class is not loaded.
- Confirm the built jar contains `META-INF/jars/cardinal-components-base-*.jar` and `META-INF/jars/cardinal-components-entity-*.jar` so CCA stays bundled.
- Confirm compiled `GemstoneMobSocketHandler`/`GemstoneDropHandler` classes contain no `name/modid` references (`javap -p -c ... | grep name/modid`), so the mod starts without Gemstones.
- Confirm compiled `TieredMobGearHandler` and `AdaptiveMixinPlugin` classes contain no `draylar/tiered` references, and that `adaptive-difficulty.mixins.json` lists the plugin plus `tiered.TieredAttributeMixin`/`tiered.TieredReforgeMixin`.
- Start the game without TierZ and confirm the mixin plugin skips the TierZ mixins (no startup crash).
- In-game: reforge without a netherite ingot at Peaceful and Nightmare and confirm the reroll distribution is unchanged; reforge with a netherite ingot and confirm the result is Epic or the item's current rarity, never lower.
- In-game: spawn hostile mobs at Normal/Hard/Nightmare near a player and confirm modifier chance, piece count, and drop chance; reload chunks and confirm no extra modifiers are added. Confirm Peaceful/Easy hostile mobs get no difficulty gear and passive mobs keep TierZ defaults.
- Run `./gradlew build` (use `./gradlew clean build` when in doubt) after every change and resolve any compiler warnings or mixin refmap errors before finishing.
