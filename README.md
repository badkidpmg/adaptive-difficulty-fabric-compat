# Fabricated Difficulty

**Per-player adaptive difficulty for Minecraft 1.21.1 (Fabric).**

This is a Fabric port of Spiderman31807's Adaptive Difficulty, maintained by Neuromuser, with optional [TierZ](#tierz) and [Legendary Gemstones](#legendary-gemstones-optional) integration.

Instead of a single world difficulty, every player carries their own difficulty level. Damage taken, hunger drain, starvation, mob XP and — when the optional integrations are installed — geode drops, mob gemstone sockets, and difficulty-scaled TierZ mob gear all scale with that player's chosen difficulty.

---

## Features

- **Five per-player difficulty levels:** Peaceful, Easy, Normal, Hard and Nightmare.
- **Persistent state:** difficulty is stored on the player through Cardinal Components, defaults to Normal, survives death/respawn (always copied) and is synced to the client.
- **Damage scaling:** incoming damage flagged by vanilla as difficulty-scaled is multiplied based on the player's difficulty.
- **Hunger & starvation:** hunger drain and starvation are tuned per difficulty, with Peaceful immune to starvation and Easy/Normal using a health floor instead of letting starvation kill.
- **Mob XP bonus:** killing mobs near higher-difficulty players grants extra experience orbs.
- **Optional TierZ integration:** hostile mobs that load near a player may receive better TierZ modifiers and have a higher chance to drop that gear. Anvil/reforge rerolls are difficulty-independent, reforging with a netherite ingot guarantees at least Epic without downgrading the item, and repeated reforges build per-item pity toward Epic, Legendary and Unique results.
- **Optional Legendary Gemstones integration:** hostile mobs killed by a player can drop stone and deepslate geodes, and hostile mobs that load near a player may spawn with gemstones socketed into their weapons and armor (added in this branch — see below).
- **Server commands** for viewing and changing difficulty.

## Difficulty levels

Values come from `Difficulty.java`.

| Difficulty | Incoming scaled damage | Starvation floor | Hunger drain | Mob XP | TierZ mob rarity buff |
|---|---|---|---|---|---|
| Peaceful | ×0.0 (immune) | No starvation damage | ×1.0 | ×0.5 | 1.0 |
| Easy | ×0.5 | 5 hearts (10 HP) | ×1.0 | ×0.75 | 1.0 |
| Normal | ×1.0 | 0.5 hearts (1 HP) | ×1.0 | ×1.0 | 1.0 |
| Hard | ×1.5 | 0 HP | ×1.25 | ×1.25 | 1.4 |
| Nightmare | ×2.5 | 0 HP | ×2.0 | ×2.0 | 2.5 |

- **Damage** only applies to damage sources that vanilla marks as `isScaledWithDifficulty()`.
- **Starvation floor** is the health value below which starvation stops dealing damage.
- **Mob XP** uses the highest multiplier among players within 16 blocks of the slain mob.
- **TierZ mob rarity buff** applies only to difficulty-scaled hostile mob gear; it does not affect player anvil or reforge rerolls.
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

Optional integration for TierZ. TierZ is not bundled; install **TierZ 1.3.9 or newer for Minecraft 1.21.1** to use it. TierZ 1.3.9 itself requires Java 21+, Fabric Loader 0.18.4+, Fabric API 0.116.8+, Cloth Config 15.0.140+ and libz.

**Anvil and reforge rerolls are difficulty-independent.** Difficulty no longer changes TierZ's random attribute weights for player reforges. Switching to Nightmare cannot be used to reroll better gear for yourself or other players; every player uses TierZ's normal weights.

**Hostile mob gear scales with difficulty.** When TierZ is installed, hostile mobs that load within 128 blocks of a non-spectator player may receive TierZ modifiers:

| Difficulty | Modifier chance | Max modified pieces | Rarity buff | Drop chance |
|---|---|---|---|---|
| Peaceful | 0% | — | — | — |
| Easy | 0% | — | — | — |
| Normal | 50% | 1 | ×1.0 | 10% |
| Hard | 75% | 1 | ×1.4 | 20% |
| Nightmare | 100% | 2 | ×2.5 | 30% |

- The roll is seeded from the mob's UUID, so a chunk reload does not produce a fresh random roll; a mob whose gear already has a TierZ modifier is skipped entirely, so pieces never stack.
- The rarity buff reduces the highest weights (normally common and uncommon), making rare and better results more likely. It uses the same top-weight reduction approach as TierZ's luck reforge modifier.
- Modified pieces are raised to at least the listed equipment drop chance when the mob can drop that slot (current chance > 0); an existing higher chance is never lowered.
- TierZ's built-in 100% mob modifier pass is suppressed on hostile mobs, so difficulty controls whether they receive modifiers at all. Mobs outside the hostile hierarchy keep TierZ's default behavior.
- If TierZ's `entityItemModifier` option is disabled, this integration does not add mob gear (it respects the TierZ config).
- Hostile mobs that load with no non-spectator player within 128 blocks are not given difficulty gear.
- The integration is a soft dependency: `AdaptiveMixinPlugin` skips the TierZ mixins when `tiered` is absent, and the mob handler uses reflection for the TierZ API.

**Netherite-ingot reforge floor.** Reforging with a netherite ingot guarantees at least **Epic** and never lowers the item below its current rarity. If the item's valid attribute pool cannot reach that floor (Epic or its current rarity, for example with a custom datapack that has a smaller rarity pool), the best available rarity is used instead. The floor is difficulty-independent, so it cannot be exploited by changing difficulty.

**Per-item reforge pity.** Every item remembers how many times it has been successfully reforged, and its high-rarity odds improve as that count grows:

- The counter is stored in the item's `minecraft:custom_data` under `adaptive_difficulty_reforge_count`, so it survives closing the anvil, chunk unloads and item transfers.
- Only a successful reforge increments it (TierZ consumes the catalyst and amethyst shard). A blocked or failed roll changes nothing.
- The counter caps at **64**. It resets to zero only when the result is **Unique**; Legendary and lower results keep it.
- Pity is difficulty-independent: switching difficulty never changes an item's counter or curves.
- TierZ's reforge path gives every valid attribute at least weight 1, including zero-weight unique attributes. The pity path removes that baseline unique point and gates Unique behind the profile's threshold, so uniques are a pity reward rather than a random baseline result.
- Clients see a gray `Reforges: N/64` tooltip line while the counter is above zero.

Pity is added before TierZ computes its total reforge weight, so the tables below show the actual per-reforge odds at that counter value (TierZ defaults, zero player luck).

**Diamond gear (strong curve)** — `+0.50 Epic`, `+1.00 Legendary`, `+0.25 Unique` per reroll; Unique starts at 35:

| Reforges already on item | Common | Uncommon | Rare | Epic | Legendary | Unique |
|---:|---:|---:|---:|---:|---:|---:|
| 0 | 42.5% | 30.2% | 15.1% | 8.5% | 3.8% | 0.0% |
| 10 | 37.5% | 26.5% | 13.1% | 11.4% | 11.4% | 0.0% |
| 20 | 33.4% | 23.6% | 11.7% | 13.8% | 17.5% | 0.0% |
| 30 | 30.8% | 21.8% | 10.7% | 16.1% | 20.6% | 0.0% |
| 40 | 28.5% | 20.1% | 9.9% | 16.2% | 24.6% | 0.8% |
| 50 | 25.9% | 18.3% | 9.0% | 17.3% | 27.4% | 2.1% |
| 64 | 23.0% | 16.2% | 8.0% | 18.5% | 30.6% | 3.7% |

- Chance of no Legendary/Unique in the first 20 reforges: **9.9%**; first 40: **0.10%**; first 64: effectively **0%**.
- Expected reforges to the first Legendary/Unique: **11.0**.
- Chance of no Unique in the first 64: **56.8%**.

**Netherite gear (mild curve)** — the Epic floor and no-downgrade rule above still apply. `+0.00 Epic`, `+0.10 Legendary`, `+0.10 Unique` per reroll; Unique starts at 50.

These tables are conditional on the item's **current** rarity. An item that is currently Epic rolls 66.7% Epic / 33.3% Legendary on its next reforge, and it becomes Legendary after its first Legendary result. The floor then stays Legendary, so the Legendary table is the practical curve for any item that has been reforged more than a few times. The Epic table mainly applies to command-preset items that are still Epic at a high counter.

From an item that is currently Epic:

| Reforges already on item | Epic | Legendary | Unique |
|---:|---:|---:|---:|
| 0 | 66.7% | 33.3% | 0.0% |
| 20 | 60.0% | 40.0% | 0.0% |
| 40 | 52.9% | 47.1% | 0.0% |
| 50 | 50.0% | 50.0% | 0.0% |
| 55 | 47.4% | 49.7% | 2.9% |
| 60 | 44.8% | 49.7% | 5.5% |
| 64 | 43.1% | 49.5% | 7.4% |

From an item that is currently Legendary (the floor stays Legendary, so it cannot downgrade):

| Reforges already on item | Legendary | Unique |
|---:|---:|---:|
| 0–50 | 100.0% | 0.0% |
| 55 | 94.4% | 5.6% |
| 60 | 90.0% | 10.0% |
| 64 | 86.9% | 13.1% |

- Chance of no Unique in the first 64: **37.5%** from a fresh netherite item. A fresh Epic item upgrades to Legendary long before Unique unlocks at 50, so both starting rarities converge to the same cumulative result.
- Expected reforges to the first Unique: **63.2**.

**Everything else (consistency curve)** — iron and below, bows, crossbows, tridents, shields, elytra and fishing rods: `+0.25 Epic`, `+0.50 Legendary`, `+0.10 Unique`; Unique starts at 45.

| Reforges already on item | Epic | Legendary | Unique |
|---:|---:|---:|---:|
| 0 | 8.5% | 3.8% | 0.0% |
| 20 | 11.4% | 11.4% | 0.0% |
| 40 | 13.8% | 17.5% | 0.0% |
| 50 | 15.1% | 18.3% | 0.4% |
| 64 | 16.3% | 21.1% | 1.2% |

> Build note: the project compiles against the TierZ 1.3.7 API because the 1.3.9 jar was built with a newer Loom version. Runtime behavior requires TierZ 1.3.9+ for the `tieredPending` mob pass; older versions keep TierZ's default mob modifiers and do not get the new mob-gear scaling.

### Legendary Gemstones (optional)

Added in this branch. When [Legendary Gemstones](https://github.com/anivire/gemstones) (`gemstones`) is installed:

- hostile mobs killed by a player can drop geodes scaled by the killer's difficulty;
- hostile mobs that load near a player may spawn with gems socketed into their equipment.

The integration is a soft dependency: no Gemstones classes are referenced at compile time, and nothing runs when the mod is absent.

#### Geode drops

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
- **Farm damping:** both chances are multiplied by the [kill-rate multiplier](#kill-rate-farm-damping) after the Looting bonus and the 20% cap.
- **Design intent:** 0% at low difficulty keeps early-game mining the primary geode source; stone scales with difficulty; deepslate is the endgame / deep-cave reward.
- **Tuning:** all constants live at the top of `event/GemstoneDropHandler.java`.

#### Mob gemstone socketing

**How it works**

- Registered on Fabric's `ServerEntityEvents.ENTITY_LOAD`, which fires when a mob loads near a player (including chunk reloads).
- Only hostile mobs within 128 blocks of a non-spectator player are eligible. The nearest player's difficulty decides the roll.
- The roll is seeded from the mob's UUID, so unloading and reloading a chunk does not reroll it. A mob whose equipment already carries a gem is skipped entirely, so gems never stack on reload.
- Only attribute-based gems are used. Gemstones' on-hit/event gems require a `ServerPlayerEntity` and do nothing on mobs.
- The gem item is resolved through `Registries.ITEM` as `<type>_gemstone_<quality>`, then inserted with `GemstoneSlotHelper#setGemstoneByIndex` via reflection. That call rebuilds the item's attribute modifiers, which vanilla applies to the mob on its next equipment tick.
- At most **2 socketed items per mob**, one gem per item, never the same gem type twice.

**Socket chances**

| Difficulty | Socket chance | Items socketed | Quality per gem |
|---|---|---|---|
| Peaceful | 0% | — | — |
| Easy | 0% | — | — |
| Normal | 5% | 1 | CRUDE 100% |
| Hard | 10% | 1 | CRUDE 65%, REFINED 35% |
| Nightmare | 15% | 1 (75%) / 2 (25%) | REFINED 60%, FLAWLESS 40% |
| Nightmare elite | 15% | 1 (60%) / 2 (40%) | FLAWLESS 85%, RADIANT 15% (max 1 radiant per mob) |

- **Eligible gear:** mainhand swords (MELEE), bows/crossbows (RANGED), and armor pieces (ARMOR). Axes, tridents and empty hands are skipped; the mainhand is socketed first, then a random armor piece.
- **Gem pools:**
  - Sword: OPAL (attack damage).
  - Bow/crossbow: PYRITE (arrow damage), ZIRCON (projectile speed), OPAL (projectile speed).
  - Armor: RUBY (max health), TOPAZ (armor/toughness), PYRITE (evasion), CELESTINE (movement speed), OPAL (attack damage, with a max-health penalty).
- **Elite mobs:** raid captains, patrol leaders, and wither skeletons. On Nightmare they roll better qualities and may receive a single RADIANT gem.
- **No POLISHED tier:** Legendary Gemstones' qualities are CRUDE → REFINED → FLAWLESS → RADIANT. Its legacy `*_gemstone_polished` items are aliases for REFINED, so there is no separate polished step.
- **Farm damping:** the socket chance is multiplied by the [kill-rate multiplier](#kill-rate-farm-damping) evaluated when the mob loads.
- **Tuning:** all balance constants live at the top of `event/GemstoneMobSocketHandler.java`.

#### Kill-rate farm damping

Both rewards read a per-player hostile-kill window:

```text
kills = hostile mobs directly killed by the player in the last 30 seconds
multiplier = clamp(1 - 0.05 × max(0, kills - 5), 0.25, 1.0)
```

| Kills in last 30s | Multiplier |
|---|---|
| 0–5 | 100% |
| 8 | 85% |
| 10 | 75% |
| 15 | 50% |
| 20+ | 25% |

- Every player gets 5 free kills per 30 seconds; each additional kill removes 5 percentage points, down to a floor of 25%.
- Only direct player kills count (melee or projectile). Pet kills, environmental deaths and automated damage traps do not build heat.
- The window is in-memory and server-side (`event/KillRateTracker.java`); it survives relogs within the window and resets on server restart.
- The kill is recorded **after** its own geode roll, so a kill never penalizes its own drop. The multiplier then applies to the next mobs that spawn.
- With the 25% floor, farming still works, just at a quarter of the normal rate.

TierZ and Legendary Gemstones are both listed under `"suggests"` in `fabric.mod.json`, so neither is required.

## Requirements

| Dependency | Version |
|---|---|
| Minecraft | 1.21.1 |
| Fabric Loader | ≥ 0.16.0 (built with 0.18.4) |
| Fabric API | 0.116.8+1.21.1 |
| Cardinal Components API | 6.1.3 (base + entity, bundled via jar-in-jar; no separate install needed) |
| Java | 17+ |
| TierZ (optional) | 1.3.9+ for 1.21.1 (built against the 1.3.7 API) |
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
├── event/GemstoneMobSocketHandler.java # Optional gem socketing on mob gear
├── event/KillRateTracker.java     # Per-player kill-rate damping for Gemstones rewards
├── event/TieredMobGearHandler.java # Optional TierZ hostile mob gear scaling
├── event/TieredContext.java        # Thread-local TierZ roll and reforge context
├── event/TieredRarity.java         # TierZ rarity ranks
├── event/TieredReforgeData.java    # Per-item pity counter in custom data
├── event/TieredReforgeProfile.java # Diamond/netherite/low pity curves
├── mixin/                         # Damage, hunger, XP-access, plugin and mob accessor
├── mixin/tiered/                  # TierZ attribute/reforge mixins
└── network/                       # Cardinal Components player difficulty data

src/client/java/com/neuromuser/adaptivedifficulty/
└── client/AdaptiveDifficultyClient.java # "Reforges: N/64" item tooltip
```

## Compatibility & safety notes

- **Legendary Gemstones** is fully soft: its items are resolved through the registry, and no Gemstones classes are referenced anywhere.
- **TierZ** is a soft dependency: `AdaptiveMixinPlugin` skips the TierZ mixins when `tiered` is absent, and `TieredMobGearHandler` uses reflection for the mob-gear API. Player anvil/reforge rerolls are not difficulty-scaled; only hostile mob gear, the netherite floor and the per-item pity curve are affected.
- TierZ's built-in hostile-mob modifier pass is suppressed so difficulty controls modifier presence; mobs outside the hostile hierarchy keep TierZ defaults.
- The netherite reforge floor is difficulty-independent; it never downgrades an item below its current rarity unless the item's attribute pool cannot reach that rarity, in which case the best available rarity is used.
- Reforge pity is stored in item custom data and is difficulty-independent. The pity path suppresses TierZ's baseline reforge unique weight below the profile threshold, so Unique is a pity reward rather than a random baseline result.
- The reforge-count tooltip is registered by the client entrypoint only, so dedicated servers never load client tooltip classes.
- External items are resolved through the registry at use time, so mod-load order cannot cache a stale item reference.
- Geode drops are intentionally limited to hostile mobs killed by players to avoid passive mob-farm exploits.
- Geodes are capped at one per kill to keep progression predictable.
- Mob socketing targets hostile mobs only, caps at two socketed items per mob, and skips any mob whose gear already has a gem.
- Socketing uses reflection against `GemstoneSlotHelper`, so no Gemstones class is linked when the mod is absent.

## Credits

- Original Adaptive Difficulty mod: **Spiderman31807**
- Fabric port and enhancements: **Neuromuser**
- Optional integration targets: **TierZ** and **Legendary Gemstones** by their respective authors

## License

Released under the **GNU Affero General Public License v3.0**. See [LICENSE](LICENSE) for the full text.
