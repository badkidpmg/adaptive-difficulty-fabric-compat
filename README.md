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
- **Optional TierZ integration:** hostile mobs that load near a player may receive better TierZ modifiers and have a higher chance to drop that gear. Anvil/reforge rerolls are difficulty-independent; netherite gear floored with a netherite ingot never downgrades, the 16th successful netherite reforge is guaranteed Unique, downgrade odds fall as the counter grows, early reforges rarely jump to Epic or Legendary, diamond/low gear can lose at most one rarity level, and a reforge odds panel shows the next roll.
- **Optional Legendary Gemstones integration:** hostile mobs killed by a player can drop stone and deepslate geodes, and hostile mobs that load near a player may spawn with gemstones socketed into their weapons and armor (added in this branch — see below).
- **Server commands** for viewing and changing difficulty.

## Difficulty levels

Each player is Peaceful, Easy, Normal, Hard or Nightmare. Damage, the
starvation floor, hunger drain, mob XP and the optional TierZ mob rarity buff
all scale with that choice.

**Full numeric table:** [BALANCE.md §1](BALANCE.md#1-difficulty-scaling).

- **Damage** only applies to damage sources that vanilla marks as `isScaledWithDifficulty()`.
- **Starvation floor** is the health value below which starvation stops dealing damage.
- **Mob XP** uses the highest multiplier among players within 16 blocks of the slain mob.
- **TierZ mob rarity buff** applies only to difficulty-scaled hostile mob gear; it does not affect player anvil or reforge rerolls.
- **Peaceful** additionally keeps saturation at 1 and slowly refills the hunger bar, so hunger effectively never becomes a problem.

## Commands

| Command | Permission | Description |
|---|---|---|
| `/adaptive` | Everyone | Show your current difficulty. |
| `/adaptive damping` | Everyone | Show your current farm-damping multiplier and direct hostile kill count. |
| `/adaptive <player>` | Level 2 (operator) | Show another player's difficulty. |
| `/adaptive <player> <difficulty>` | Level 2 (operator) | Set a player's difficulty (`peaceful`, `easy`, `normal`, `hard`, `nightmare`). |

Examples:

```text
/adaptive
/adaptive damping
/adaptive Steve
/adaptive Steve nightmare
```

## Optional integrations

### TierZ

Optional integration for TierZ. TierZ is not bundled; install **TierZ 1.3.9 or newer for Minecraft 1.21.1** to use it. TierZ 1.3.9 itself requires Java 21+, Fabric Loader 0.18.4+, Fabric API 0.116.8+, Cloth Config 15.0.140+ and libz.

**Anvil and reforge rerolls are difficulty-independent.** Difficulty never changes TierZ's random attribute weights for player reforges. Switching to Nightmare cannot be used to reroll better gear for yourself or other players.

**Hostile mob gear scales with difficulty.** Hostile mobs that load within 128 blocks of a non-spectator player may receive TierZ modifiers, with higher chances and better rarity weights at higher difficulty. The roll is UUID-seeded, idempotent across chunk reloads, and respects TierZ's `entityItemModifier` option at runtime (no restart needed after toggling it). **Full table:** [BALANCE.md §2](BALANCE.md#2-tierz-hostile-mob-gear).

**Reforge floor and guarantee.**
- Netherite gear can only be reforged with a **netherite ingot** in the catalyst slot. That floor is **Rare** and never drops below the item's current rarity. When the ingot is missing, the odds panel still previews that floor and the with-ingot odds and marks it as an ingot preview.
- Diamond and low-tier gear can lose at most **one rarity level** per reforge. Their catalyst must be the item's repair material (for example diamond for diamond gear); a netherite ingot is accepted only for netherite gear and leaves the reforge button disabled on other profiles.
- The 16th successful netherite reforge is **guaranteed Unique**. The next reforge's Unique chance is `(N/15)^1.27` (`0%`, `3.2%`, `7.7%`, … `91.6%`, `100%`), roughly **0.62×** the pace of the old 8-success curve; the reforge panel shows prior successes as `N/16`.
- Early reforges resist big jumps: Epic/Legendary weights above the item's current rarity start at **0.25×** and return to normal after 8 prior successes. Downgrade weights below the current rarity decay to **5%** over 40 prior successes, and the removed weight moves to the current rarity so the stay chance rises instead.
- **Unique is terminal.** A Unique item cannot be reforged: the button is darkened and disabled, the server-side reforge is blocked, and the counter resets to 0.
- A blocked or failed roll consumes nothing and does not advance the counter. Old netherite counters above 15 are clamped to 15 prior successes and are immediately guarantee-ready; a stored count of 7 is now an ordinary `7/16` count with a **38.0%** Unique chance.

**Per-item pity.** Every item stores its successful reforge count in `minecraft:custom_data` under `adaptive_difficulty_reforge_count`. The counter survives closing the anvil, chunk unloads and item transfers. Diamond gear has a **0.5%** Unique chance from the first reforge, ramping on a power-5 curve to a **guaranteed Unique on the 100th successful reforge**; low-tier gear starts at **0.1%** and follows a power-6 ramp to the same 100-success guarantee. The reforge panel shows `N/100` for those profiles. Diamond/low pity is scaled ×10 internally so fractional per-reforge bonuses survive TierZ's integer weights. **Full tables and cumulative odds:** [BALANCE.md §3](BALANCE.md#3-tierz-player-reforge).

**Reforge odds panel.** On the TierZ reforge screen only, a side panel shows the current item's prior reforges, the active floor and catalyst, and the approximate odds for each rarity on the next reforge. It is labelled approximate because it models TierZ's default weights without luck or LevelZ bonuses. Unique items show a locked message. The panel starts on the **left** at every GUI scale and stays on the requested side in small windows instead of flipping to the right. Click the small `<` / `>` button in the panel header to move it to the other side; the choice then lasts for the rest of the client session. This is a generic escape hatch for recipe-viewer panels such as EMI or JEI that occupy one side of the screen. The panel survives window resizes and recipe-viewer round-trips. It is client-side only and never appears in item tooltips.

> Build note: the project compiles against the TierZ 1.3.7 API because the 1.3.9 jar was built with a newer Loom version. Runtime behavior requires **TierZ 1.3.9+** for the `tieredPending` mob pass and `isReforgeReady`. Older TierZ versions are unsupported and may fail during mixin application, so install 1.3.9 or newer.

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
- A geode also drops **vanilla amethyst shards**: 1/2/3 for Normal/Hard/Nightmare with a stone geode, plus 1 with a deepslate geode. This keeps combat a viable source of the reforge catalyst without changing Legendary Gemstones.

**Drop chances:** 0% at Peaceful/Easy, rising to 15% stone and 7% deepslate at Nightmare. **Full tables:** [BALANCE.md §4.1](BALANCE.md#41-geode-drops).

- **Looting:** deepslate chance is multiplied by `1 + 0.25 × level` (equipped gear counts, via `EnchantmentHelper.getEquipmentLevel`) and capped at 20%.
- **Farm damping:** both chances are multiplied by the [stationary-farm multiplier](#stationary-farm-damping) after the Looting bonus and the 20% cap.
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

**Socket chances:** 0% at Peaceful/Easy, 5/10/15% at Normal/Hard/Nightmare. Nightmare can socket two items and rolls better qualities, with an extra elite pool. **Full table:** [BALANCE.md §4.2](BALANCE.md#42-mob-gemstone-socketing).

- **Eligible gear:** mainhand swords (MELEE), bows/crossbows (RANGED), and armor pieces (ARMOR). Axes, tridents and empty hands are skipped; the mainhand is socketed first, then a random armor piece. A mob with no eligible gear (for example a bare `/summon zombie`) has nothing to socket, so use a naturally geared mob or summon one with a sword/armor when testing. The roll is UUID-seeded and only 15% at Nightmare; the [Gemstones deep dive](docs/integrations/legendary-gemstones.md#troubleshooting-a-no-gems-test) has a fixed-UUID summon that always passes for a deterministic check.
- **Gem pools:**
  - Sword: OPAL (attack damage).
  - Bow/crossbow: PYRITE (arrow damage), ZIRCON (projectile speed), OPAL (projectile speed).
  - Armor: RUBY (max health), TOPAZ (armor/toughness), PYRITE (evasion), CELESTINE (movement speed), OPAL (attack damage, with a max-health penalty).
- **Elite mobs:** raid captains, patrol leaders, and wither skeletons. On Nightmare they roll better qualities and may receive a single RADIANT gem.
- **No POLISHED tier:** Legendary Gemstones' qualities are CRUDE → REFINED → FLAWLESS → RADIANT. Its legacy `*_gemstone_polished` items are aliases for REFINED, so there is no separate polished step.
- **Farm damping:** the socket chance is multiplied by the [stationary-farm multiplier](#stationary-farm-damping) evaluated when the mob loads.
- **Tuning:** all balance constants live at the top of `event/GemstoneMobSocketHandler.java`.

#### Stationary farm damping

Both rewards read a per-player hostile-kill window that only penalizes players who stay in one spot:

```text
kills = hostile mobs directly killed by the player in the last 60 seconds
stationary = every counted kill was within 4 blocks (horizontal) of the player
multiplier = 1.0 if moving or kills <= 15
           = clamp(1 - 0.03 × (kills - 15), 0.25, 1.0)
```

**Full multiplier table:** [BALANCE.md §4.3](BALANCE.md#43-stationary-farm-damping).

- Normal moving combat is never dampened. 15 direct kills per minute are free while stationary; each additional stationary kill removes 3 percentage points, down to a floor of 25%.
- Moving more than 4 blocks from the recorded kill spots restores 100% immediately, including the first kill at the new location.
- Only direct player kills count (melee or projectile). Pet kills, environmental deaths and automated damage traps do not build heat.
- The window is in-memory and server-side (`event/KillRateTracker.java`); it survives relogs within the window and resets on server restart.
- The kill is recorded **after** its own geode roll, so a kill never penalizes its own drop. The multiplier then applies to the next mobs that spawn.
- `/adaptive damping` prints your current multiplier and kill count for diagnostics.
- With the 25% floor, stationary farming still works, just at a quarter of the normal rate.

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
├── event/KillRateTracker.java     # Per-player stationary-farm damping for Gemstones rewards
├── event/TieredMobGearHandler.java # Optional TierZ hostile mob gear scaling
├── event/TieredContext.java        # Thread-local TierZ roll and reforge context
├── event/TieredRarity.java         # TierZ rarity ranks
├── event/TieredReforgeData.java    # Per-item pity counter in custom data
├── event/TieredReforgeMath.java    # Shared reforge weights and odds simulation
├── event/TieredReforgeProfile.java # Netherite/diamond/low curves and floors
├── mixin/                         # Damage, hunger, XP-access, plugin and mob accessor
├── mixin/tiered/                  # TierZ attribute/reforge mixins
└── network/                       # Cardinal Components player difficulty data

src/client/java/com/neuromuser/adaptivedifficulty/
├── client/AdaptiveDifficultyClient.java # Client hook registration
├── client/ReforgeOddsPanel.java         # Side panel on the TierZ reforge screen
└── client/TieredClientReflection.java   # Reflection-only TierZ data access

tools/reforge_metrics.py            # Generates the reforge tables in BALANCE.md
BALANCE.md                          # Single source of truth for balance tables
```

## Compatibility & safety notes

- **Legendary Gemstones** is fully soft: its items are resolved through the registry, and no Gemstones classes are referenced anywhere.
- **TierZ** is a soft dependency: `AdaptiveMixinPlugin` skips the TierZ mixins when `tiered` is absent, and `TieredMobGearHandler` uses reflection for the mob-gear API. Player anvil/reforge rerolls are not difficulty-scaled; only hostile mob gear, the reforge floors/guarantee and the per-item pity curve are affected.
- TierZ's built-in hostile-mob modifier pass is suppressed so difficulty controls modifier presence; mobs outside the hostile hierarchy keep TierZ defaults.
- The netherite reforge floor is difficulty-independent and requires a netherite ingot. It is **Rare** and never lowers an item below its current rarity; if the item's attribute pool cannot reach that rarity, the best available rarity is used. The ingot is a valid catalyst only for netherite gear; diamond and low-tier gear use their own repair material.
- Reforge pity is stored in item custom data and is difficulty-independent. Unique is applied as an exact final-sort share, so the one-level floor cannot amplify it. A Unique item is terminal and cannot be reforged.
- The reforge odds panel is registered by the client entrypoint only, so dedicated servers never load client screen classes. The panel reads TierZ through reflection and is skipped when TierZ is absent. Reforge count and lock state appear only in the panel, never in item tooltips.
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
