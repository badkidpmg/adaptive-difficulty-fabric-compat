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

- **Registration:** `AdaptiveDifficulty#onInitialize` registers `GemstoneDropHandler::onLivingEntityDeath` only when `FabricLoader.getInstance().isModLoaded("gemstones")`. The handler repeats the same check as a defensive guard.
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
- Balance intent: 0% at low difficulty preserves early-game mining; stone scales with difficulty; deepslate is the endgame / deep-cave reward.
- Do not remove the `HostileEntity` check to open these drops to passive mobs; that would turn passive mob farms into geode farms.

## Documentation Upkeep (MANDATORY)
- Any change to features, integrations, commands, dependencies, architecture, or balance numbers MUST update **both** `AGENTS.md` and `README.md` in the same change.
- Keep the drop-chance table above in sync with the constants in `GemstoneDropHandler`; docs must not drift from code.
- When adding a new optional integration, document its gating, its new files, and its `"suggests"` entry in `fabric.mod.json`.
- When a command or permission changes, update the command table in `README.md` as well.

## Verification Checklist
- Confirm `fabric.mod.json` lists optional integrations (`tierz`, `gemstones`) under `"suggests"`.
- Confirm `README.md` and `AGENTS.md` describe the current feature set and balance numbers.
- Confirm the geode drop table in the docs matches the constants in `GemstoneDropHandler`.
- Run `./gradlew build` (use `./gradlew clean build` when in doubt) after every change and resolve any compiler warnings or mixin refmap errors before finishing.
