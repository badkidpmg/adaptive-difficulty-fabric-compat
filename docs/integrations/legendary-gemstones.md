# Legendary Gemstones Integration

Read this before changing `event/GemstoneDropHandler.java`,
`event/GemstoneMobSocketHandler.java` or `event/KillRateTracker.java`. Numeric
tables live only in
[`BALANCE.md §4`](../../BALANCE.md#4-legendary-gemstones).

## Route and versions

| Item | Value |
|---|---|
| Upstream repository | [`../legendary-gemstones`](../../../legendary-gemstones) |
| Branch | `master` |
| Reference commit | `8c92e54` |
| Reference Minecraft | `1.21.1` |
| Reference Java | 21 |
| Layout | Multiloader: `common/`, `fabric/`, `neoforge/` |
| Package root | `name.modid` |

Treat `../legendary-gemstones` as **read-only**. Do not edit, create files in,
check out, or build inside it. Read API files directly:

```bash
sed -n '1,220p' ../legendary-gemstones/common/src/main/java/name/modid/core/api/modifiers/helpers/GemstoneSlotHelper.java
git -C ../legendary-gemstones log -1 --oneline master
```

The integration never compiles against Gemstones classes. All access is
through reflection and registry lookups so the mod starts normally when
Gemstones is absent.

## Upstream source map

| Upstream path | Contract we depend on |
|---|---|
| `common/.../core/api/modifiers/helpers/GemstoneSlotHelper.java` | `getGemstones(ItemStack)`, `getFirstEmptySlotIndex(ItemStack)`, `setGemstoneByIndex(ItemStack, int, GemstoneItem)`. Rebuilds `ATTRIBUTE_MODIFIERS` after insertion. |
| `common/.../core/api/components/GemstoneComponent.java` | One socket's payload: gemstone type, quality and locked/empty state. |
| `common/.../core/api/components/GemstoneSlotsComponent.java` | Socket layout for an item. |
| `common/.../core/api/components/ComponentsRegistry.java` | Component registration. |
| `common/.../core/api/modifiers/types/GemstoneType.java` | Gem type ids (`OPAL`, `RUBY`, `TOPAZ`, `PYRITE`, `ZIRCON`, `CELESTINE`, …). |
| `common/.../core/api/modifiers/types/GemstoneQuality.java` | `NONE, CRUDE, REFINED, FLAWLESS, RADIANT, MYTHIC, AMPLIFIER`. |
| `common/.../core/api/modifiers/config/GemstoneModifier.java` | Attribute/effect payload for a gem. |
| `common/.../core/api/modifiers/config/handlers/AttributeModifierHandler.java` | Applies attribute gems to gear. |
| `common/.../content/items/GemstoneItem.java` | Gem item class used by the reflection overload. |
| `common/.../content/items/registries/GemstonesRegistry.java` | Gem item registration. |
| `common/src/main/resources/data/gemstones/gemstones/*.json` | Datapack gem definitions (one file per type). |
| `common/.../datapack/sockets/SocketSettingsDataLoader.java` | Socket counts and rules per item/tag. |

### Item ids

Gem items resolve through `Registries.ITEM` as:

```text
gemstones:<type>_gemstone_<crude|refined|flawless|radiant>
```

Missing items are skipped. Legendary Gemstones has **no POLISHED quality**. The
enum is `NONE, CRUDE, REFINED, FLAWLESS, RADIANT, MYTHIC, AMPLIFIER`; legacy
`*_gemstone_polished` ids are aliases for `REFINED`.

Do not socket `MYTHIC` or `AMPLIFIER` gems: they bypass the quality ladder.

## Gating and registration

- `AdaptiveDifficulty#onInitialize` registers the Gemstones callbacks only when
  `FabricLoader.getInstance().isModLoaded("gemstones")`.
- `ServerLivingEntityEvents.AFTER_DEATH` calls `GemstoneDropHandler` first and
  `KillRateTracker` second, so a kill never penalizes its own drop.
- `ServerEntityEvents.ENTITY_LOAD` calls `GemstoneMobSocketHandler` for every
  loaded entity; the handler filters hostile mobs.
- `ServerTickEvents.END_SERVER_TICK` sweeps `KillRateTracker`; a
  `SERVER_STOPPED` callback clears the in-memory map.
- Every handler repeats the `isModLoaded("gemstones")` check as a defensive
  guard.

## Geode drops

Source: `event/GemstoneDropHandler.java`. Table:
[`BALANCE.md §4.1`](../../BALANCE.md#41-geode-drops).

- **Trigger:** a `HostileEntity` whose `DamageSource#getAttacker()` is a
  `ServerPlayerEntity` (melee or projectile). Environmental deaths, passive
  mobs and pet kills never roll.
- **Item resolution:** `Registries.ITEM.get(Identifier.of("gemstones",
  "stone_geode" | "deepslate_geode"))`. If an item is missing
  (`null`/`Items.AIR`), its roll is skipped and the other geode can still drop.
- **Drop spawn:** `new ItemEntity(ServerWorld, entity.getX(),
  entity.getY() + 0.25, entity.getZ(), new ItemStack(item))`, then
  `setToDefaultPickupDelay()` and `ServerWorld#spawnEntity`.
- **Amethyst shards:** a geode also spawns vanilla `minecraft:amethyst_shard`
  as a separate `ItemEntity`: 1/2/3 for Normal/Hard/Nightmare with a stone
  geode, plus 1 with a deepslate geode. Peaceful/Easy still drop nothing.
  The shard count is fixed once a geode drops; farm damping reduces the geode
  chance and therefore the expected shard yield. This is a vanilla item, not a
  Gemstones item, so no upstream change is required.
- **Ordering:** deepslate is rolled first; stone is only rolled if deepslate
  did not drop, so a kill yields at most one geode.
- **Looting:** deepslate is multiplied by `1 + 0.25 * level` via
  `EnchantmentHelper.getEquipmentLevel` (equipped armor counts) and capped at
  20%.
- **Farm damping:** both final chances are multiplied after the Looting bonus
  and the 20% cap, so the penalty cannot be cancelled out.
- **Design intent:** 0% at low difficulty preserves early-game mining; stone
  scales with difficulty; deepslate is the endgame / deep-cave reward.
- **Tuning:** all balance constants live at the top of
  `GemstoneDropHandler`.

Do not remove the `HostileEntity` check to open these drops to passive mobs;
that would turn passive mob farms into geode farms.

## Mob gemstone socketing

Source: `event/GemstoneMobSocketHandler.java`. Table:
[`BALANCE.md §4.2`](../../BALANCE.md#42-mob-gemstone-socketing).

- **Hook:** Fabric `ServerEntityEvents.ENTITY_LOAD` (part of the required
  Fabric API). It fires when an entity starts being tracked/loaded into a
  `ServerWorld`, including chunk reloads.
- **Eligibility:** `HostileEntity` that is alive, with a non-spectator player
  within 128 blocks. The nearest player's difficulty decides the roll.
- **Determinism:** `new Random(uuid.mostSigBits ^ uuid.leastSigBits)`. The same
  mob therefore rolls the same outcome when its chunk reloads.
- **Idempotency:** if any equipment slot already contains a real gem, the whole
  mob is skipped. This prevents stacking on reload and leaves player-dropped
  gemmed gear alone.
- **Reflection target:** `name.modid.core.api.modifiers.helpers.GemstoneSlotHelper`:
  - `getGemstones(ItemStack)` → `GemstoneComponent[]` (idempotency check;
    inspect `gemstoneType()` and treat `EMPTY`/`LOCKED`/`UNDEFINED` as empty).
  - `getFirstEmptySlotIndex(ItemStack)` → `Integer` (also lazily initializes
    sockets for valid items).
  - `setGemstoneByIndex(ItemStack, int, GemstoneItem)` (rebuilds the item's
    `ATTRIBUTE_MODIFIERS`; vanilla applies them on the mob's next equipment
    tick).
  - The `setGemstoneByIndex` overload is found by name/arity rather than
    resolving `GemstoneItem` at compile time.
- **Gem item resolution:** `Registries.ITEM.get(Identifier.of("gemstones",
  "<type>_gemstone_<crude|refined|flawless|radiant>"))`. Missing items are
  skipped.
- **Equipment targeting:** mainhand `SwordItem` (MELEE pool) or
  `BowItem`/`CrossbowItem` (RANGED pool) first, then shuffled `ArmorItem`
  pieces (ARMOR pool). Axes, tridents, hoes and empty hands are skipped.
- **Caps:** at most 2 socketed items per mob, one gem per item, no duplicate
  gem types. A mob with only one eligible item gets one gem even at Nightmare.
- **Elite detection:** `RaiderEntity#isCaptain()`, `PatrolEntity#isPatrolLeader()`,
  or `WitherSkeletonEntity`. Used only for the Nightmare quality pool.
- **Failure mode:** if the Gemstones API or an item cannot be resolved, log one
  warning and skip that item/mob instead of crashing.
- **Tuning:** all balance constants live at the top of
  `GemstoneMobSocketHandler`.

### Troubleshooting a "no gems" test

The handler can only socket gear that already exists. A bare
`/summon zombie` has **no mainhand weapon and no armor**, so it has no socket
targets at all. The same applies to any mob whose equipment is empty at
`ENTITY_LOAD`. Use a naturally spawned, geared mob, or summon one with gear:

```mcfunction
/summon zombie ~ ~ ~ {HandItems:[{id:"minecraft:iron_sword",count:1},{}],ArmorItems:[{id:"minecraft:iron_boots",count:1},{id:"minecraft:iron_leggings",count:1},{id:"minecraft:iron_chestplate",count:1},{id:"minecraft:iron_helmet",count:1}]}
```

The roll is also UUID-seeded and only **15%** at Nightmare (plus the
Nightmare second-item roll), so a handful of mobs can legitimately produce no
gems. Check several mobs, and confirm the target has a sword, bow, crossbow or
armor piece. Geodes use a separate kill-time roll (15% stone / 5–7% deepslate
at Nightmare), which is why a small test can see geodes without seeing gems.

For a deterministic client check, summon a mob with this UUID: the handler's
seed is `msb ^ lsb = 4096`, and `new Random(4096).nextFloat()` is about
`0.0979`, which passes the 15% Nightmare roll.

```mcfunction
/summon zombie ~ ~ ~ {UUID:[I;0,0,0,4096],HandItems:[{id:"minecraft:iron_sword",count:1},{}],ArmorItems:[{},{},{},{id:"minecraft:iron_helmet",count:1}],PersistenceRequired:1b,NoAI:1b,Silent:1b}
```

Then run `execute as @e[type=zombie] run data get entity @s`; the sword must
show a non-`EMPTY` `gemstoneType`. The dedicated-server harness uses this
fixed UUID in `run-mob-sockets.sh`. A separate 24-mob random-UUID run produced
3 socketed items, confirming the ordinary 15% path.

The reflection path was verified against the installed
`gemstones-1.21.1-1.1.6b` jar: `getGemstones`, `getFirstEmptySlotIndex` and
`setGemstoneByIndex` all match the expected signatures. `getFirstEmptySlotIndex`
initializes the socket component for valid gear, so plain summoned iron gear
works without a prior Jewelry Table step.

### Deliberate exclusions

- Axes/pickaxes/shovels (Gemstones `TOOLS` category), tridents (no category),
  and `ENDER_SCALE` (MYTHIC-only).
- Every on-hit/event gem: its handlers require a `ServerPlayerEntity` and do
  nothing on mobs.
- `MYTHIC` and `AMPLIFIER` gems: they bypass the quality ladder.

## Stationary farm damping

Source: `event/KillRateTracker.java`. Table:
[`BALANCE.md §4.3`](../../BALANCE.md#43-stationary-farm-damping).

- **Window:** `WINDOW_MILLIS = 60_000`, in-memory
  `Map<UUID, Deque<Kill>>` on the server thread. Cleared on `SERVER_STOPPED`;
  swept every 20 ticks by `ServerTickEvents.END_SERVER_TICK`.
- **Counting:** only `HostileEntity` deaths whose `DamageSource#getAttacker()`
  is a `ServerPlayerEntity` (melee or projectile). Pet kills and environmental
  deaths do not count.
- **Stationary check:** every counted kill must be within
  `STATIONARY_RADIUS = 4.0` blocks horizontally of the player's current
  position. The tracker stores the killer's position at each kill, so walking
  more than 4 blocks away from the old spot immediately restores 100%,
  including the first kill at the new location. Height is ignored.
- **Formula:** `multiplier = 1.0` when not stationary or `kills <= 15`;
  otherwise `clamp(1 - 0.03 * (kills - 15), 0.25, 1.0)`. Moving combat is never
  dampened.
- **Consumers:** `GemstoneMobSocketHandler` multiplies the socket chance at mob
  load; `GemstoneDropHandler` multiplies both geode chances at kill time.
- **Ordering rule:** the geode roll runs before `KillRateTracker` records the
  kill, so a kill never penalizes its own drop. Do not reorder these two calls
  in `AdaptiveDifficulty`.
- **Diagnostic:** `/adaptive damping` prints the current multiplier and direct
  kill count for the issuing player.
- **Known limitation:** a player who kills from a fixed spot with ranged
  attacks is dampened even if the mobs come from far away; a player who
  deliberately steps more than 4 blocks between kills avoids the penalty. The
  goal is to stop unattended stationary farms without penalizing normal
  movement, not to defeat every possible macro.

## Drift checklist

When the Gemstones source changes, re-verify:

1. `GemstoneSlotHelper` method names/arities and the `setGemstoneByIndex`
   overload.
2. `GemstoneComponent` accessor names and the empty/locked sentinels.
3. The `GemstoneQuality` enum and the `*_gemstone_<quality>` item ids.
4. The datapack gem definitions under `data/gemstones/gemstones/`.
5. The socket settings loader and item tags.
6. Update this document, the dev-tools static checks and the manual checklist
   in the same change.
