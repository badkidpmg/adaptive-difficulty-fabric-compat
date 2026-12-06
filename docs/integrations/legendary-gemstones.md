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

### Deliberate exclusions

- Axes/pickaxes/shovels (Gemstones `TOOLS` category), tridents (no category),
  and `ENDER_SCALE` (MYTHIC-only).
- Every on-hit/event gem: its handlers require a `ServerPlayerEntity` and do
  nothing on mobs.
- `MYTHIC` and `AMPLIFIER` gems: they bypass the quality ladder.

## Kill-rate farm damping

Source: `event/KillRateTracker.java`. Table:
[`BALANCE.md §4.3`](../../BALANCE.md#43-kill-rate-farm-damping).

- **Window:** `WINDOW_MILLIS = 30_000`, in-memory
  `Map<UUID, Deque<Long>>` on the server thread. Cleared on `SERVER_STOPPED`;
  swept every 20 ticks by `ServerTickEvents.END_SERVER_TICK`.
- **Counting:** only `HostileEntity` deaths whose `DamageSource#getAttacker()`
  is a `ServerPlayerEntity` (melee or projectile). Pet kills and environmental
  deaths do not count.
- **Formula:** `multiplier = clamp(1 - 0.05 * max(0, kills - 5), 0.25, 1.0)`.
- **Consumers:** `GemstoneMobSocketHandler` multiplies the socket chance at mob
  load; `GemstoneDropHandler` multiplies both geode chances at kill time.
- **Ordering rule:** the geode roll runs before `KillRateTracker` records the
  kill, so a kill never penalizes its own drop. Do not reorder these two calls
  in `AdaptiveDifficulty`.
- **Known limitation:** automated kill chambers that do not use direct player
  damage do not build heat. Switching to "all hostile deaths near a player"
  would be a small, isolated change.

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
