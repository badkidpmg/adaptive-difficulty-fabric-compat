# TierZ Integration

Read this before changing anything under `event/Tiered*`, `mixin/tiered/`,
`mixin/AdaptiveMixinPlugin`, or the client reforge panel. Numeric tables live
only in [`BALANCE.md §2`](../../BALANCE.md#2-tierz-hostile-mob-gear) and
[`BALANCE.md §3`](../../BALANCE.md#3-tierz-player-reforge).

## Route and versions

| Item | Value |
|---|---|
| Upstream repository | [`../tiered`](../../../tiered) |
| Reference branch | `origin/1.21` |
| Reference commit | `bc5434a` (`update 1.3.9`) |
| Reference Minecraft | `1.21.1` |
| Reference Java | 21 |
| Compile target | TierZ **1.3.7** API |
| Runtime requirement | TierZ **1.3.9+** |
| Runtime deps | Fabric Loader 0.18.4+, Fabric API 0.116.8+, Cloth Config 15.0.140+, libz |

The local `../tiered` checkout is usually on `26.3` (TierZ 1.4.0, Minecraft
26.3, Java 25). That checkout is **not** our reference. Read the 1.21 branch
without switching branches:

```bash
git -C ../tiered show origin/1.21:src/main/java/draylar/tiered/Tiered.java
git -C ../tiered log -1 --oneline origin/1.21
```

Treat `../tiered` as **read-only**. Do not edit, check out, or build inside it.

The project compiles against 1.3.7 because the 1.3.9 jar was built with a newer
Loom version. Because `isReforgeReady` does not exist in 1.3.7, its `@Inject`
uses `remap = false`. Do not remove that flag without upgrading the compile
target or accepting a remap warning that can become a runtime failure.

## Upstream source map

| Upstream path | Contract we depend on |
|---|---|
| `draylar/tiered/Tiered.java` | Registers `tiered:tier`, `tiered:reforge`, `ATTRIBUTE_DATA_LOADER`, `REFORGE_DATA_LOADER`, tags and packets. |
| `api/TierComponent.java` | Record `(String tier, float durable, int operation)`. Serialized key is **`durable_factor`**, not `durable`. `DEFAULT` is `durable=-1`, `operation=2`. |
| `api/ModifierUtils.java` | `getRandomAttributeIDFor`, `setItemStackAttribute`, `removeItemStackAttribute`, `getAttributeId`, `applyTierModifiers`. Adds the `max(1, weight + 1)` reforge baseline and runs `SortList.concurrentSort` twice. |
| `api/AttributeTemplate.java` | Attribute modifier payload used by `PotentialAttribute`. |
| `api/PotentialAttribute.java` | Weight, validity predicate and attribute list for one tier id. |
| `api/ItemVerifier.java` | Item-id validity checks used by attribute definitions. |
| `api/TieredItemTags.java` | `MODIFIER_RESTRICTED`, `REFORGE_ADDITION`, `REFORGE_BASE_ITEM`, and other item tags. |
| `data/AttributeDataLoader.java` | Loads `data/<namespace>/item_attributes/*.json`. |
| `data/ReforgeDataLoader.java` | Loads `data/tiered/reforge_item/*.json` base-item overrides. |
| `reforge/ReforgeScreenHandler.java` | Slots `0` catalyst, `1` item, `2` amethyst shard. Owns `isReforgeReady`, `reforge`, `updateResult` and catalyst consumption. |
| `reforge/ReforgeScreen.java` | Client screen (exact class `draylar.tiered.reforge.ReforgeScreen`, 176×166). |
| `network/TieredServerPacket.java` | Sends the reforge-ready and attribute payloads. |
| `network/packet/ReforgeReadyPacket.java` | Carries the disabled state to the client. |
| `config/TieredConfig.java` | `entityItemModifier`, `reforgeModifier` (0.9), `luckReforgeModifier`, `levelzReforgeModifier`, `uniqueReforge`. |
| `mixin/MobEntityMixin.java` | Owns the `@Unique tieredPending` field used by the first-tick mob pass. |
| `mixin/ItemStackMixin.java` | Applies tier components to item stacks. |
| `mixin/compat/TieredMixinPlugin.java` | Upstream's own mixin gating; separate from ours. |

### Verified component key

`TierComponent` serializes its fields as `tier`, `durable_factor` and
`operation`; the record accessor is `durable()`. A command or datapack that
uses `durable` is wrong. Keep `durable_factor` in the manual checklist and in
`/give` examples.

## Gating and registration

- `AdaptiveDifficulty#onInitialize` registers
  `ServerEntityEvents.ENTITY_LOAD` for `TieredMobGearHandler` only when
  `FabricLoader.getInstance().isModLoaded("tiered")`.
- `TieredMobGearHandler` repeats the check as a defensive guard.
- `mixin/AdaptiveMixinPlugin` skips `mixin.tiered.TieredAttributeMixin` and
  `mixin.tiered.TieredReforgeMixin` when `tiered` is absent.
- Runtime handlers and client classes are reflection-only. Their constant
  pools must contain no `draylar/tiered` references. The only slashed
  references allowed are inside the gated `mixin/tiered/*` classes.

## Hostile mob gear

Source: `event/TieredMobGearHandler.java` and
`Difficulty#getTieredzRarityBuff`. The table is
[`BALANCE.md §2`](../../BALANCE.md#2-tierz-hostile-mob-gear).

- **Eligibility:** alive `HostileEntity` with a non-spectator player within
  128 blocks. The nearest player's difficulty decides the roll. Hostile mobs
  with no nearby player are suppressed but receive no difficulty gear.
- **Suppression:** at `ENTITY_LOAD`, the handler clears TierZ's
  `tieredPending` field on hostile mobs so TierZ's own 100% first-tick pass
  does not add a vanilla modifier first. Mobs outside the `HostileEntity`
  hierarchy keep TierZ's default. The field is `@Unique`, so Mixin renames it
  at load time; `findTieredPendingField` scans `MobEntity`'s declared boolean
  fields for the `tieredPending` fragment instead of guessing the prefix.
- **Config:** `entityItemModifier` is re-read on every entity load. If it is
  false, the handler returns without adding gear or suppressing TierZ, so
  toggling the option takes effect without a restart.
- **Determinism/idempotency:**
  `new Random(uuid.mostSigBits ^ uuid.leastSigBits)`. If any equipment slot
  already has a TierZ attribute, the whole mob is skipped, so chunk reloads
  cannot stack pieces.
- **Application:** `ModifierUtils.setItemStackAttribute(null, stack, false)`
  via reflection, with `TieredContext` setting the mob rarity buff for the
  duration of the call. `TieredAttributeMixin` divides the highest weights
  (normally common/uncommon) by the buff, mirroring TierZ's luck reforge
  weight reduction.
- **Drop chance:** modified pieces are raised to the difficulty's drop chance
  only if their current chance is positive and lower.
  `MobEntityAccessor#invokeGetDropChance` reads the protected value;
  `setEquipmentDropChance` writes it.
- **Failure mode:** API/reflection failures log once and skip the integration;
  the mod does not crash when TierZ is absent or its API changes.

`TieredAttributeMixin` applies the rarity buff only when `TieredContext` has a
mob buff > 1.0; player rolls and previews keep TierZ's normal weights. Do not
reintroduce a difficulty-scaled player reforge path: it allowed rerolling gear
by switching to Nightmare.

## Player reforge

Difficulty never affects player reforge weights. The rules below are
difficulty-independent.

### Profile selection

`TieredReforgeProfile.forItem` looks at the item's registry id path:

- starts with `netherite_` → `NETHERITE`;
- starts with `diamond_` → `DIAMOND`;
- everything else (iron/below, bows, crossbows, tridents, shields, elytra,
  fishing rods, modded gear) → `LOW`.

### Floors

**Netherite.** With a netherite ingot in slot 0, the floor is
`max(Rare, current rarity)` and never downgrades. In standard play the reforge
button is disabled without the ingot because TierZ requires the repair
material; the no-floor branch is only reachable through a custom datapack
`reforge_item` base item, but the 8-success guarantee still applies.

**Diamond and low.** The floor is `max(Common, current rarity - 1)`, so the
worst case is one rarity level down per reforge.

**Catalyst acceptance.** TierZ's `isReforgeReady` accepts only the item's
repair material (or a datapack `reforge_item` base item) in slot 0. A netherite
ingot is a valid catalyst for netherite gear only. Placing a netherite ingot
on diamond or low-tier gear leaves the reforge button disabled.

`TieredReforgeProfile#getFloorRank` still contains a netherite-ingot branch for
diamond/low gear, but that path is not reachable through the standard TierZ
screen. It must not be advertised as a supported feature, and the odds panel
only applies the netherite floor to the netherite profile. Do not add an
`isReforgeReady` acceptance hook for that path without explicitly revisiting
this decision, the panel behavior, and the manual checklist.

**Fallback.** If the item's valid attribute pool cannot reach the floor (small
custom pools), `TieredAttributeMixin` falls back to the best available rarity
instead of producing an all-zero weight list.

### Counter and guarantee

- The counter stores **prior successful reforges**. Netherite caps at **7**
  (`N/7`, 8th success guaranteed). Diamond and low-tier gear cap at **99**
  (`N/100`, 100th success guaranteed).
- Diamond Unique starts at **0.5%** and follows a power-5 ramp; low-tier
  Unique starts at **0.1%** and follows a power-6 ramp. Both reach **100%** at
  99 prior successes. There is no dead zone where the chance is zero: the
  final-sort allocator keeps at least one Unique weight when a small pool
  cannot represent the base share exactly.
- The counter lives in `minecraft:custom_data` under
  `adaptive_difficulty_reforge_count`. Read/write clamps to `0..100`
  (`TieredReforgeData.MAX_PITY_COUNT`); a zero removes the key.
- Old counters above the profile cap are clamped at read time. A legacy
  netherite count of 30 is treated as 7 prior successes and is immediately
  guarantee-ready; a legacy diamond/low count of 100 is treated as 99 prior
  successes. The custom-data value itself caps at 100.
- The counter increments only when `ReforgeScreenHandler#reforge` consumes the
  catalyst (slot 0 count decreases). A blocked or failed roll restores the old
  tier and consumes nothing, so it must not advance.
- The counter resets to **0** only on a Unique result. Legendary and lower keep
  the counter.

### Unique is terminal

An item whose current rarity is Unique cannot be reforged:

- `TieredReforgeMixin` forces `isReforgeReady` false, which makes TierZ darken
  and disable the button through `updateResult` →
  `ReforgeReadyPacket` → `ReforgeScreen$ReforgeButton.setDisabled`.
- The same mixin cancels `reforge` as a server-side second guard against a
  bypassed client.
- The counter resets to **0** when the result becomes Unique.

### Weight model

- When the profile has any Unique chance (including the diamond/low base
  chance at counter 0), the whole weight list is multiplied by
  `TieredReforgeProfile.WEIGHT_SCALE` (10) before bonuses are added, so
  fractional rates survive TierZ's integer weights. TierZ's normal
  `reforgeModifier` pass then runs on the scaled list.
- TierZ's reforge path adds `+1` to every valid attribute, so zero-weight
  Unique attributes enter at weight 1. `TieredAttributeMixin` removes that
  baseline for non-Unique items and the final absolute pass sets the intended
  share. Do not remove this gate without recomputing the tables in
  `BALANCE.md`.
- Unique is **absolute**, not another relative weight. At the final sort,
  `TieredReforgeMath.applyAbsoluteUniquePreservingTotal` allocates an exact
  share (`round(fraction * total)`) to Unique and rescales non-Unique weights
  so the total is unchanged. This is why the rarity floor cannot amplify
  Unique.
- **Injection order:** pity and floor are applied at the first
  `SortList.concurrentSort` (`At.ordinal = 0`), before TierZ computes the
  total. The final sort (`ordinal = 1`) applies only total-preserving changes:
  the floor (needed for pools with two or fewer attributes, where TierZ skips
  the first sort), the absolute Unique share, and the mob buff. Never add pity
  at the final sort: the random index was already chosen from the earlier
  total.
- **Mob buff:** `applyRarityBuff` divides the highest weights and then rescales
  the whole list to the pre-buff total, so the random index remains valid. It
  is total-preserving; do not replace it with a plain division at the final
  sort.

### Storage

- The reforge count and Unique lock text are shown **only** in the odds panel
  on the reforge screen. There is no `ItemTooltipCallback`; do not add reforge
  lines to item tooltips.
- Storage key: `adaptive_difficulty_reforge_count`.

## Odds panel

`ReforgeOddsPanel` registers on `ScreenEvents.AFTER_INIT` for the exact TierZ
`ReforgeScreen` class and draws a side panel.

- It reads item slot 1 and catalyst slot 0, uses
  `TieredReforgeMath.simulateNextReforge` and the reflected TierZ pool.
- It is labelled approximate because it does not model luck/LevelZ.
- It is client-only and must remain reflection-only.
- It applies the netherite floor only to the netherite profile; the netherite
  ingot is not a supported catalyst for diamond/low gear.
- `ScreenEvents.AFTER_INIT` can fire more than once for a screen instance. The
  panel keeps a weak set so it never registers duplicate render callbacks.
- The panel is client-only. A dedicated server must never load it.
- `O` (rebindable under Controls → Adaptive Difficulty) switches the panel
  between the left and right sides. This is the generic collision escape hatch
  for recipe-viewer panels (EMI, JEI, REI, …); do not add a mod-specific offset
  or detection path. The press is handled by `ScreenKeyboardEvents` /
  `ScreenMouseEvents` on the reforge screen because vanilla keybinds are not
  delivered while a screen is open. The anvil rename field is skipped so typing
  `o` does not move the panel.
- Text is wrapped to the panel width and the panel height grows to fit; the
  panel is clamped to the screen. Keep labels short and do not reintroduce
  fixed-height rows that can clip the countdown, lock message or footer.
- The panel is always drawn on the reforge screen; there is no hide/show
  toggle. The side switch is the only collision mechanism.
- The status line shows the remaining successful reforges until the next
  guaranteed Unique for every profile. The panel denominator comes from
  `TieredReforgeProfile#getDisplayMax()`.

## Known failure modes

- Missing or renamed `isReforgeReady`/`reforge` → Unique lock or counter
  updates fail; startup tests must catch it.
- Renamed `tieredPending` → mob gear suppression silently fails and TierZ's
  first-tick pass adds a vanilla modifier first.
- Changed reforge slot order → the panel and the counter read the wrong slots.
- Changed `SortList` call count/order → pity and Unique allocation land after
  the random index and the total breaks.
- `durable` instead of `durable_factor` in item components → TierZ rejects or
  resets the tier.

## Drift checklist

When TierZ's source changes, re-verify:

1. `TierComponent` field names and `DEFAULT` values.
2. `ReforgeScreenHandler` slot order, `isReforgeReady`, `reforge` and
   `updateResult`.
3. `ReforgeReadyPacket` and `ReforgeButton#setDisabled` still drive the disabled
   state.
4. `ModifierUtils` still adds `max(1, weight + 1)` and still calls
   `SortList.concurrentSort` twice.
5. `TieredConfig` option names and defaults.
6. `MobEntityMixin`'s `tieredPending` field.
7. `TieredItemTags` names used by the reforge screen.
8. `fabric.mod.json` dependency floor (`>=1.3.9`).
9. Update this document, the dev-tools startup/static checks and the manual
   checklist in the same change.
