# Architecture — Adaptive Difficulty

Read this before changing the core difficulty model, player data, damage,
hunger, or XP behaviour. Numeric tables live only in
[`BALANCE.md`](../BALANCE.md); this document describes structure and invariants.

## Entrypoint and event registration

`AdaptiveDifficulty` (`ModInitializer`) is the only main entrypoint. It
registers, in this order:

1. `CommandRegistrationCallback` → `AdaptiveCommand::register`.
2. `ServerTickEvents.START_SERVER_TICK` → `PlayerTickHandler::onPlayerTick`
   for every online player.
3. `ServerLivingEntityEvents.AFTER_DEATH` → the XP handler. The callback reads
   the mob's protected XP value through `LivingEntityAccessor` and calls
   `ExperienceHandler#onEntityDropExperience`.
4. If `gemstones` is loaded: a second `AFTER_DEATH` callback that calls
   `GemstoneDropHandler` **before** `KillRateTracker`, plus
   `ServerEntityEvents.ENTITY_LOAD` for `GemstoneMobSocketHandler`, the
   end-of-tick sweep, and a `SERVER_STOPPED` cleanup.
5. If `tiered` is loaded: `ServerEntityEvents.ENTITY_LOAD` for
   `TieredMobGearHandler`.

Do not reorder the geode roll and the kill-rate record. A kill must never
penalize its own drop.

## Difficulty model

`Difficulty` is the balance enum: Peaceful, Easy, Normal, Hard and Nightmare.
It carries the damage multiplier, starvation threshold, exhaustion modifier,
starvation immunity flag, XP multiplier and TierZ mob rarity buff. The values
are listed in [`BALANCE.md §1`](../BALANCE.md#1-difficulty-scaling).

`DifficultyHelper` reads and writes the per-player value. New difficulty-scaled
constants belong in `Difficulty` or in the focused integration handler, not in
a mixin.

## Player data

`network/AdaptiveComponents` registers the Cardinal Components key
`adaptivedifficulty:player_difficulty` for players with
`RespawnCopyStrategy.ALWAYS_COPY`. `network/PlayerDifficultyData` stores the
enum and defaults to `NORMAL`.

Consequences:

- The value is auto-synced to the client.
- It survives death, respawn and relog.
- New players start at Normal.
- Two players never share state.

The component id and the mod id are different strings on purpose:
`adaptive-difficulty` is the mod id; `adaptivedifficulty` is the internal
namespace.

## Damage and hunger

`DamageHandler#modifyDamage` is called from `mixin/DamageMixin`:

- Non-player entities are untouched.
- `STARVE` damage is cancelled when the difficulty prevents starvation, or
  when the player's health is at or below the difficulty's starvation
  threshold.
- Other damage is scaled only when
  `DamageSource#isScaledWithDifficulty()` is true. This deliberately leaves
  unmarked sources alone.

`PlayerTickHandler#onPlayerTick` runs every server tick:

- On Peaceful, saturation is pinned to 1 and the food level refills once per
  second up to the vanilla maximum.
- When the food level is zero, starvation damage is applied only above the
  difficulty's threshold and only when the difficulty does not prevent it.

`mixin/PlayerEntityMixin` applies the exhaustion modifier. Do not add a second
hunger-drain path; vanilla's exhaustion is the single source.

## XP

`event/ExperienceHandler` looks for `ServerPlayerEntity` instances within 16
blocks of the slain mob and uses the highest difficulty XP multiplier. It
skips client worlds and zero/negative XP. The mob's XP value comes from
`mixin/LivingEntityAccessor`, not from a hardcoded table.

## Commands

`command/AdaptiveCommand` registers `/adaptive`:

| Form | Permission | Behaviour |
|---|---|---|
| `/adaptive` | everyone | Show your own difficulty. |
| `/adaptive <player>` | level 2 | Show another player's difficulty. |
| `/adaptive <player> <difficulty>` | level 2 | Set that player's difficulty. |

The difficulty ids are the lowercase enum ids (`peaceful`, `easy`, `normal`,
`hard`, `nightmare`). Unknown ids fall back to Normal in `Difficulty#fromId`,
but the command only offers the valid literals.

## Integrations

Optional integrations are registered only when the target mod is loaded, and
their runtime handlers repeat the check defensively.

- TierZ: [`docs/integrations/tierz.md`](integrations/tierz.md)
- Legendary Gemstones:
  [`docs/integrations/legendary-gemstones.md`](integrations/legendary-gemstones.md)

Both integrations are soft dependencies. No external-mod class may appear in a
core class's constant pool. See the conventions in
[`AGENTS.md`](../AGENTS.md#6-coding-and-compatibility-conventions).

## Core invariants

- Difficulty is per-player and difficulty changes never mutate another
  player's state.
- Damage scaling only touches sources vanilla marks as difficulty-scaled.
- Peaceful never takes starvation damage; Easy and Normal stop at their health
  floor; Hard and Nightmare can starve to death.
- The starvation threshold is a health floor, not a damage cap: damage is
  skipped once health is at or below it.
- The XP multiplier uses the highest nearby player, not an average.
- Integration registration order is part of the behaviour; keep the geode
  roll before the kill-rate record.
