# Fabricated Difficulty

**Per-player adaptive difficulty for Minecraft 1.21.1 (Fabric).**

This is a Fabric port of Spiderman31807's Adaptive Difficulty, maintained by Neuromuser, with optional [TierZ](#tierz) and [Legendary Gemstones](#legendary-gemstones-optional) integration.

Instead of a single world difficulty, every player carries their own difficulty level. Damage taken, hunger drain, starvation, mob XP and — when Legendary Gemstones is installed — geode drops all scale with that player's chosen difficulty.

---

## Features

- **Five per-player difficulty levels:** Peaceful, Easy, Normal, Hard and Nightmare.
- **Persistent state:** difficulty is stored on the player through Cardinal Components, defaults to Normal, survives death/respawn (always copied) and is synced to the client.
- **Damage scaling:** incoming damage flagged by vanilla as difficulty-scaled is multiplied based on the player's difficulty.
- **Hunger & starvation:** hunger drain and starvation are tuned per difficulty, with Peaceful immune to starvation and Easy/Normal using a health floor instead of letting starvation kill.
- **Mob XP bonus:** killing mobs near higher-difficulty players grants extra experience orbs.
- **Optional TierZ integration:** random attribute rarity weights are rebalanced at higher difficulty.
- **Optional Legendary Gemstones integration:** hostile mobs killed by a player can drop stone and deepslate geodes based on that player's difficulty (added in this branch — see below).
- **Server commands** for viewing and changing difficulty.

## Difficulty levels

Values come from `Difficulty.java`.

| Difficulty | Incoming scaled damage | Starvation floor | Hunger drain | Mob XP | TierZ weight buff |
|---|---|---|---|---|---|
| Peaceful | ×0.0 (immune) | No starvation damage | ×1.0 | ×0.5 | 1.0 |
| Easy | ×0.5 | 5 hearts (10 HP) | ×1.0 | ×0.75 | 1.0 |
| Normal | ×1.0 | 0.5 hearts (1 HP) | ×1.0 | ×1.0 | 1.0 |
| Hard | ×1.5 | 0 HP | ×1.25 | ×1.25 | 1.4 |
| Nightmare | ×2.5 | 0 HP | ×2.0 | ×2.0 | 2.5 |

- **Damage** only applies to damage sources that vanilla marks as `isScaledWithDifficulty()`.
- **Starvation floor** is the health value below which starvation stops dealing damage.
- **Mob XP** uses the highest multiplier among players within 16 blocks of the slain mob.
- **Peaceful** additionally keeps saturation at 1 and slowly refills the hunger bar, so hunger effectively never becomes a problem.

## Commands

| Command | Permission | Description |
|---|---|---|
| `/adaptive` | Everyone | Show your current difficulty. |
| `/adaptive <player>` | Level 2 (operator) | Show another player's difficulty. |
| `/adaptive <player> <difficulty>` | Level 2 (operator) | Set a player's difficulty (`peaceful`, `easy`, `normal`, `hard`, `nightmare`). |

Examples:

```text
/adaptive
/adaptive Steve
/adaptive Steve nightmare
```

## Optional integrations

### TierZ

Compiled against TierZ as a `modCompileOnly` dependency. `TieredRarityMixin` hooks TierZ's random attribute selection and rebalances the weight list using each difficulty's rarity buff, so higher difficulties roll stronger modifiers more often. TierZ is not bundled; install it separately if you want this behavior.

> Note: the TierZ mixin is declared in the main mixin config (`adaptive-difficulty.mixins.json`). If you plan to ship a build for packs without TierZ, verify startup in that configuration first.

### Legendary Gemstones (optional)

Added in this branch. When [Legendary Gemstones](https://github.com/anivire/gemstones) (`gemstones`) is installed, hostile mobs killed by a player can drop geodes scaled by the killer's difficulty. The integration is a soft dependency: no Gemstones classes are referenced at compile time, and nothing runs when the mod is absent.

**How it works**

- Registered by `AdaptiveDifficulty` only when `FabricLoader.getInstance().isModLoaded("gemstones")`; `GemstoneDropHandler` also guards itself.
- Triggers on `HostileEntity` deaths where `DamageSource#getAttacker()` is a `ServerPlayerEntity` (melee or projectile).
- Passive mobs, environmental deaths and pet kills never drop geodes.
- Items are resolved at runtime through `Registries.ITEM` with `Identifier.of("gemstones", "stone_geode" | "deepslate_geode")`; unavailable items are skipped safely.
- Drops spawn as normal `ItemEntity`s at the mob's death position with the default pickup delay.
- Deepslate is rolled first; stone is only rolled if deepslate did not drop, so a kill yields **at most one geode**.

**Drop chances**

| Difficulty | Stone geode | Deepslate (y ≥ 0) | Deepslate (y < 0) |
|---|---|---|---|
| Peaceful | 0% | 0% | 0% |
| Easy | 0% | 0% | 0% |
| Normal | 3% | 0% | 2% |
| Hard | 9% | 0% | 4% |
| Nightmare | 15% | 5% | 7% |

- **Looting:** deepslate chance is multiplied by `1 + 0.25 × level` (equipped gear counts, via `EnchantmentHelper.getEquipmentLevel`) and capped at 20%.
- **Design intent:** 0% at low difficulty keeps early-game mining the primary geode source; stone scales with difficulty; deepslate is the endgame / deep-cave reward.
- **Tuning:** all constants live at the top of `event/GemstoneDropHandler.java`.

TierZ and Legendary Gemstones are both listed under `"suggests"` in `fabric.mod.json`, so neither is required.

## Requirements

| Dependency | Version |
|---|---|
| Minecraft | 1.21.1 |
| Fabric Loader | ≥ 0.16.0 (built with 0.18.4) |
| Fabric API | 0.116.8+1.21.1 |
| Cardinal Components API | 6.1.3 (base + entity, bundled via jar-in-jar) |
| Java | 17+ |
| TierZ (optional) | 1.3.7+ for 1.21.1 |
| Legendary Gemstones (optional) | 1.21.1 build |

## Installation

1. Install Fabric Loader for Minecraft 1.21.1.
2. Place Fabric API in your `mods/` folder.
3. Drop `adaptive-difficulty-<version>.jar` into `mods/`.
4. Optionally add TierZ and/or Legendary Gemstones for their respective integrations.

## Building from source

```bash
./gradlew build
```

The remapped mod jar is written to `build/libs/adaptive-difficulty-<version>.jar`. Use `./gradlew clean build` when in doubt. The build targets Java 17 (the Gradle wrapper uses Gradle 9.3).

## Project structure

```text
src/main/java/com/neuromuser/adaptivedifficulty/
├── AdaptiveDifficulty.java        # Mod entrypoint and event/integration registration
├── Difficulty.java                # Difficulty enum and per-level balance values
├── DifficultyHelper.java          # Query/set a player's difficulty
├── DamageHandler.java             # Player damage and starvation rules
├── PlayerTickHandler.java         # Peaceful hunger upkeep and starvation damage
├── command/AdaptiveCommand.java   # /adaptive commands
├── event/ExperienceHandler.java   # Nearby-player mob XP bonus
├── event/GemstoneDropHandler.java # Optional Legendary Gemstones geode drops
├── mixin/                         # Damage, hunger, TierZ and XP-access mixins
└── network/                       # Cardinal Components player difficulty data
```

## Compatibility & safety notes

- **Legendary Gemstones** is fully soft: its items are resolved through the registry, and no Gemstones classes are referenced anywhere.
- **TierZ** is a `modCompileOnly` dependency used only by `TieredRarityMixin`; see the startup note in the TierZ section above.
- External items are resolved through the registry at use time, so mod-load order cannot cache a stale item reference.
- Geode drops are intentionally limited to hostile mobs killed by players to avoid passive mob-farm exploits.
- Geodes are capped at one per kill to keep progression predictable.

## Credits

- Original Adaptive Difficulty mod: **Spiderman31807**
- Fabric port and enhancements: **Neuromuser**
- Optional integration targets: **TierZ** and **Legendary Gemstones** by their respective authors

## License

Released under the **GNU Affero General Public License v3.0**. See [LICENSE](LICENSE) for the full text.
