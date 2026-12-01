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
- `DamageHandler.java` + `mixin/DamageMixin.java`: Player damage scaling and starvation rules.
- `PlayerTickHandler.java` + `mixin/PlayerEntityMixin.java`: Peaceful hunger upkeep, starvation damage, and exhaustion (hunger drain) modifier.
- `event/ExperienceHandler.java`: Bonus mob XP based on the difficulty of nearby players (16-block radius, highest multiplier wins).
- `event/GemstoneDropHandler.java`: Optional Legendary Gemstones integration — difficulty-scaled geode drops from player kills (details below).
- `event/GemstoneMobSocketHandler.java`: Optional Legendary Gemstones integration — difficulty-scaled gem socketing on hostile mob gear (details below).
- `event/KillRateTracker.java`: In-memory per-player 30-second hostile-kill window used to dampen Gemstones rewards during heavy farming.
- `mixin/LivingEntityAccessor.java`: Accessor used to obtain a mob's dropped XP value.
- `mixin/TieredRarityMixin.java`: Optional TierZ integration that rebalances random attribute weights using `Difficulty#getTieredzRarityBuff()`.
- Mixins are configured in `src/main/resources/adaptive-difficulty.mixins.json`.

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
   - If you add a mixin that targets an optional mod, prefer a conditional mixin config/plugin so a missing target mod cannot break startup.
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

## Documentation Upkeep (MANDATORY)
- Any change to features, integrations, commands, dependencies, architecture, or balance numbers MUST update **both** `AGENTS.md` and `README.md` in the same change.
- Keep the drop-chance table above in sync with the constants in `GemstoneDropHandler`; docs must not drift from code.
- Keep the socket chance/quality table in sync with `GemstoneMobSocketHandler`, and the multiplier table in sync with `KillRateTracker`.
- When adding a new optional integration, document its gating, its new files, and its `"suggests"` entry in `fabric.mod.json`.
- When a command or permission changes, update the command table in `README.md` as well.

## Verification Checklist
- Confirm `fabric.mod.json` lists optional integrations (`tierz`, `gemstones`) under `"suggests"`.
- Confirm `README.md` and `AGENTS.md` describe the current feature set and balance numbers.
- Confirm the geode drop table in the docs matches the constants in `GemstoneDropHandler`.
- Confirm the socket table matches `GemstoneMobSocketHandler` and the multiplier table matches `KillRateTracker`.
- Confirm compiled `GemstoneMobSocketHandler`/`GemstoneDropHandler` classes contain no `name/modid` references (`javap -p -c ... | grep name/modid`), so the mod starts without Gemstones.
- Run `./gradlew build` (use `./gradlew clean build` when in doubt) after every change and resolve any compiler warnings or mixin refmap errors before finishing.
