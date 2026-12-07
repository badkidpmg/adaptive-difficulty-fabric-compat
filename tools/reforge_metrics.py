#!/usr/bin/env python3
"""Reproducible reforge tables for BALANCE.md.

The model mirrors the actual runtime pipeline:

1. TierZ's reforge input is max(1, baseWeight + 1) per valid attribute.
2. The first sort applies the early jump suppression, the downgrade
   suppression, our pity bonuses and the rarity floor.
3. TierZ divides every weight above max/2 by the configured reforge modifier
   (0.9 by default), with a floor of 1.
4. The final sort gives Unique an exact share of the already-chosen total and
   rescales the non-Unique weights so the total is unchanged.
5. A Unique result is terminal and locked.

Diamond and low-tier items start with a small Unique chance and ramp to a
guaranteed Unique on the 100th successful reforge. Netherite follows a
power-1.27 ramp over 15 prior successes, so the 16th is guaranteed Unique and
the overall pace is about 0.6x the old 8-success curve.

Keep the constants below in sync with TieredReforgeProfile and
TieredReforgeData. Run from the repository root:

    python3 tools/reforge_metrics.py
"""

from collections import defaultdict
from math import floor

RARITIES = ["Common", "Uncommon", "Rare", "Epic", "Legendary", "Unique"]
BASE_WEIGHTS = [50, 35, 15, 8, 3, 0]
ATTRIBUTES_PER_RARITY = 4
WEIGHT_SCALE = 10
REFORGE_MODIFIER = 0.9
UNIQUE = 5
RARE = 2
EPIC = 3
LEGENDARY = 4
EARLY_JUMP_FACTOR_START = 0.25
EARLY_JUMP_RAMP = 8
DOWNGRADE_FACTOR_MIN = 0.05
DOWNGRADE_RAMP = 40


class Profile:
    def __init__(self, name, epic, legendary, bonus_cap, unique_base,
                 unique_exponent, unique_guarantee, pity_cap, display_max,
                 floor_mode):
        self.name = name
        self.epic = epic
        self.legendary = legendary
        self.bonus_cap = bonus_cap
        self.unique_base = unique_base
        self.unique_exponent = unique_exponent
        self.unique_guarantee = unique_guarantee
        self.pity_cap = pity_cap
        self.display_max = display_max
        self.floor_mode = floor_mode

    def has_rarity_bonuses(self):
        return self.epic > 0.0 or self.legendary > 0.0

    def floor(self, current_rank, netherite_ingot):
        if self.floor_mode == "netherite":
            return max(RARE, current_rank) if netherite_ingot else -1
        floor = 0 if current_rank < 0 else max(0, current_rank - 1)
        if netherite_ingot:
            floor = max(floor, RARE)
        return floor

    def unique(self, count):
        count = max(0, min(self.pity_cap, count))
        if count >= self.unique_guarantee:
            return 1.0
        progress = count / self.unique_guarantee
        return min(1.0, self.unique_base
                   + (1.0 - self.unique_base) * progress ** self.unique_exponent)

    def bonuses(self, count):
        if not self.has_rarity_bonuses() or count <= 0:
            return 0, 0
        count = min(self.bonus_cap, count)
        return (round(self.epic * count * WEIGHT_SCALE),
                round(self.legendary * count * WEIGHT_SCALE))


NETHERITE = Profile("Netherite", 0.0, 0.0, 0, 0.0, 1.27, 15, 15, 16, "netherite")
DIAMOND = Profile("Diamond", 0.50, 1.00, 99, 0.005, 5.0, 99, 99, 100, "one")
LOW = Profile("Low", 0.25, 0.50, 99, 0.001, 6.0, 99, 99, 100, "one")

PROFILES = [NETHERITE, DIAMOND, LOW]


def round_half_up(value):
    # Java Math.round for non-negative values.
    return int(floor(value + 0.5))


def starting_weights():
    weights = []
    ranks = []
    for rank, base in enumerate(BASE_WEIGHTS):
        for _ in range(ATTRIBUTES_PER_RARITY):
            weights.append(max(1, base + 1))
            ranks.append(rank)
    return weights, ranks


def early_jump_factor(count):
    if count >= EARLY_JUMP_RAMP:
        return 1.0
    return EARLY_JUMP_FACTOR_START + (
        1.0 - EARLY_JUMP_FACTOR_START) * count / EARLY_JUMP_RAMP


def downgrade_factor(count):
    if count >= DOWNGRADE_RAMP:
        return DOWNGRADE_FACTOR_MIN
    return max(DOWNGRADE_FACTOR_MIN,
               1.0 - (1.0 - DOWNGRADE_FACTOR_MIN) * count / DOWNGRADE_RAMP)


def add_weight_to_rank(weights, ranks, target_rank, amount):
    if amount <= 0 or target_rank < 0:
        return
    indices = [i for i, weight in enumerate(weights)
               if ranks[i] == target_rank and weight > 0]
    if not indices:
        return
    each, remainder = divmod(amount, len(indices))
    for position, index in enumerate(indices):
        weights[index] += each + (1 if position < remainder else 0)


def apply_early_jump_suppression(weights, ranks, count, current_rank):
    factor = early_jump_factor(count)
    if factor >= 1.0:
        return
    recipient = current_rank if current_rank >= 0 else RARE
    moved = 0
    for i in range(len(weights)):
        rank = ranks[i]
        if rank < EPIC or rank <= current_rank:
            continue
        weight = weights[i]
        if weight <= 0:
            continue
        scaled = round_half_up(weight * factor)
        if scaled < weight:
            moved += weight - scaled
            weights[i] = scaled
    add_weight_to_rank(weights, ranks, recipient, moved)


def apply_downgrade_suppression(weights, ranks, count, current_rank):
    if current_rank < 0:
        return
    factor = downgrade_factor(count)
    if factor >= 1.0:
        return
    moved = 0
    for i in range(len(weights)):
        if ranks[i] >= current_rank:
            continue
        weight = weights[i]
        if weight <= 0:
            continue
        scaled = round_half_up(weight * factor)
        if scaled < weight:
            moved += weight - scaled
            weights[i] = scaled
    add_weight_to_rank(weights, ranks, current_rank, moved)


def apply_first_sort(weights, ranks, profile, count, current_rank, floor):
    # Unique is zeroed below the curve. TierZ's +1 pass would otherwise give
    # every zero-weight Unique attribute a baseline weight of 1.
    if current_rank < UNIQUE and any(
            ranks[i] < UNIQUE and weights[i] > 0 for i in range(len(weights))):
        for i in range(len(weights)):
            if ranks[i] >= UNIQUE:
                weights[i] = 0

    epic_bonus, legendary_bonus = profile.bonuses(count)
    if count > 0 or profile.unique(count) > 0.0:
        # Scale before the total is computed so the final absolute Unique
        # share has enough integer resolution. Fresh diamond/low items have a
        # base Unique chance, so they need this even at count 0. Netherite at
        # count 0 has no Unique chance and stays unscaled; the jump
        # suppression still applies.
        for i in range(len(weights)):
            weights[i] *= WEIGHT_SCALE
        if epic_bonus or legendary_bonus:
            for i in range(len(weights)):
                if ranks[i] == EPIC:
                    weights[i] += epic_bonus
                elif ranks[i] == LEGENDARY:
                    weights[i] += legendary_bonus

    apply_early_jump_suppression(weights, ranks, count, current_rank)
    apply_downgrade_suppression(weights, ranks, count, current_rank)
    apply_floor(weights, ranks, floor)


def apply_floor(weights, ranks, floor):
    if floor < 0:
        return
    available = [i for i, weight in enumerate(weights) if weight > 0]
    if not available:
        return
    max_available = max(ranks[i] for i in available)
    effective = min(floor, max_available)
    if effective <= 0:
        return
    if not any(ranks[i] >= effective and weights[i] > 0 for i in range(len(weights))):
        return
    for i in range(len(weights)):
        if ranks[i] < effective:
            weights[i] = 0


def apply_floor_preserving_total(weights, ranks, floor):
    if floor < 0:
        return
    available = [i for i, weight in enumerate(weights) if weight > 0]
    if not available:
        return
    max_available = max(ranks[i] for i in available)
    effective = min(floor, max_available)
    if effective <= 0:
        return
    if not any(ranks[i] >= effective and weights[i] > 0 for i in range(len(weights))):
        return

    target = -1
    removed = 0
    for i, weight in enumerate(weights):
        if ranks[i] < effective:
            if weight > 0:
                removed += weight
                weights[i] = 0
        elif weight > 0 and (target < 0 or ranks[i] > ranks[target]):
            target = i

    if target >= 0 and removed > 0:
        weights[target] += removed


def apply_reforge_modifier(weights):
    maximum = max(weights)
    if maximum <= 0:
        return
    threshold = maximum // 2
    for i, weight in enumerate(weights):
        if weight > threshold:
            weights[i] = max(1, int(weight * REFORGE_MODIFIER))


def apply_absolute_unique(weights, ranks, fraction, current_rank):
    if current_rank < UNIQUE and any(
            ranks[i] < UNIQUE and weights[i] > 0 for i in range(len(weights))):
        for i in range(len(weights)):
            if ranks[i] >= UNIQUE:
                weights[i] = 0

    total = sum(max(0, weight) for weight in weights)
    unique_sum = sum(max(0, weights[i]) for i in range(len(weights)) if ranks[i] >= UNIQUE)
    unique_count = sum(1 for rank in ranks if rank >= UNIQUE)
    if total <= 0 or unique_count == 0:
        return

    natural = unique_sum / total
    target = max(0.0, min(1.0, max(fraction, natural)))
    if target <= natural + 1e-9:
        return

    target_unique = min(total, round_half_up(target * total))
    if target_unique <= 0 and target > 0.0:
        # Small pools can round a sub-percent base chance down to zero. Keep
        # at least one Unique weight so the base chance remains possible.
        target_unique = 1
    non_unique_target = total - target_unique
    non_unique_sum = total - unique_sum
    if non_unique_sum <= 0:
        return

    largest_index = -1
    largest_weight = -1
    for i, weight in enumerate(weights):
        if ranks[i] >= UNIQUE:
            continue
        scaled = max(0, round_half_up(max(0, weight) * non_unique_target / non_unique_sum))
        weights[i] = scaled
        if max(0, weight) > largest_weight:
            largest_weight = max(0, weight)
            largest_index = i

    base, remainder = divmod(target_unique, unique_count)
    seen = 0
    for i in range(len(weights)):
        if ranks[i] < UNIQUE:
            continue
        weights[i] = base + (1 if seen < remainder else 0)
        seen += 1

    drift = total - sum(weights)
    if drift != 0:
        if (largest_index >= 0 and ranks[largest_index] < UNIQUE
                and weights[largest_index] + drift >= 0):
            weights[largest_index] += drift
        else:
            step = 1 if drift > 0 else -1
            remaining = abs(drift)
            while remaining > 0:
                candidates = [i for i in range(len(weights))
                              if ranks[i] < UNIQUE and weights[i] > 0]
                if not candidates:
                    if (step > 0 and largest_index >= 0
                            and ranks[largest_index] < UNIQUE):
                        weights[largest_index] += step
                        remaining -= 1
                        continue
                    break
                best = max(candidates, key=lambda i: weights[i])
                weights[best] += step
                remaining -= 1


def next_distribution(profile, count, current_rank, netherite_ingot=None):
    if netherite_ingot is None:
        netherite_ingot = profile is NETHERITE
    weights, ranks = starting_weights()
    floor = profile.floor(current_rank, netherite_ingot)
    count = max(0, min(profile.pity_cap, count))

    if len(weights) > 2:
        apply_first_sort(weights, ranks, profile, count, current_rank, floor)
        apply_reforge_modifier(weights)
    else:
        apply_floor_preserving_total(weights, ranks, floor)

    apply_absolute_unique(weights, ranks, profile.unique(count), current_rank)

    total = sum(weights)
    odds = [0.0] * 6
    for i, weight in enumerate(weights):
        odds[ranks[i]] += weight / total
    return odds


def advance(states, profile, netherite_ingot=None):
    nxt = defaultdict(float)
    unique = 0.0
    for (current_rank, count), probability in states.items():
        if current_rank >= UNIQUE:
            unique += probability
            continue
        odds = next_distribution(profile, count, current_rank, netherite_ingot)
        for rank, chance in enumerate(odds):
            if chance == 0.0:
                continue
            if rank >= UNIQUE:
                unique += probability * chance
            else:
                nxt[(rank, min(profile.pity_cap, count + 1))] += probability * chance
    if unique > 0.0:
        nxt[(UNIQUE, profile.pity_cap)] += unique
    return nxt


def first_hit(profile, hit_ranks, steps=500):
    states = {(-1, 0): 1.0}
    expectation = 0.0
    survival = 1.0
    by_step = {}
    for step in range(1, steps + 1):
        nxt = defaultdict(float)
        hit = 0.0
        for (current_rank, count), probability in states.items():
            if current_rank >= UNIQUE:
                continue
            odds = next_distribution(profile, count, current_rank)
            for rank, chance in enumerate(odds):
                mass = probability * chance
                if mass == 0.0:
                    continue
                if rank in hit_ranks:
                    hit += mass
                else:
                    nxt[(rank, min(profile.pity_cap, count + 1))] += mass
        expectation += step * hit
        survival -= hit
        by_step[step] = 1.0 - survival
        states = nxt
        if not states:
            break
    return expectation, by_step


def state_after(profile, steps):
    states = {(-1, 0): 1.0}
    for _ in range(steps):
        states = advance(states, profile)
    by_rank = defaultdict(float)
    for (current_rank, _count), probability in states.items():
        by_rank[current_rank] += probability
    return by_rank


def fmt_distribution(odds):
    return " | ".join(f"{100.0 * chance:.1f}%" for chance in odds)


def print_next_table(profile, current_rank, label, counts, netherite_ingot=None):
    print(f"\n**{label}**\n")
    print("| Reforges already on item | " + " | ".join(RARITIES) + " |")
    print("|---:|" + "---:|" * len(RARITIES))
    for count in counts:
        odds = next_distribution(profile, count, current_rank, netherite_ingot)
        print(f"| {count} | " + " | ".join(f"{100.0 * chance:.1f}%" for chance in odds) + " |")


def print_state_table(profile, steps_list, precision=1):
    print("\n| Reforges attempted | Common | Uncommon | Rare | Epic | Legendary | Unique (locked) |")
    print("|---:|---:|---:|---:|---:|---:|---:|")
    for steps in steps_list:
        by_rank = state_after(profile, steps)
        print(f"| {steps} | " + " | ".join(
            f"{100.0 * by_rank.get(rank, 0.0):.{precision}f}%"
            for rank in range(6)) + " |")


def print_early_table():
    print("\n**Early Epic/Legendary chance (fresh item)**\n")
    print("| Prior successes | Netherite Epic | Netherite Legendary "
          "| Diamond Epic | Diamond Legendary | Low Epic | Low Legendary |")
    print("|---:|---:|---:|---:|---:|---:|---:|")
    for count in [0, 1, 2, 3, 4, 6, 8]:
        netherite = next_distribution(NETHERITE, count, -1)
        diamond = next_distribution(DIAMOND, count, -1)
        low = next_distribution(LOW, count, -1)
        print(f"| {count} "
              f"| {100.0 * netherite[EPIC]:.1f}% | {100.0 * netherite[LEGENDARY]:.1f}% "
              f"| {100.0 * diamond[EPIC]:.1f}% | {100.0 * diamond[LEGENDARY]:.1f}% "
              f"| {100.0 * low[EPIC]:.1f}% | {100.0 * low[LEGENDARY]:.1f}% |")


def print_downgrade_table(profile, label):
    counts = [0, 5, 10, 20, 30, 40, 60, 80, 99]
    targets = [(LEGENDARY, "Legendary -> Epic"),
               (EPIC, "Epic -> Rare"),
               (RARE, "Rare -> Uncommon")]
    print(f"\n**{label} downgrade chance**\n")
    print("| Current rarity | " + " | ".join(str(count) for count in counts) + " |")
    print("|---|" + "---:|" * len(counts))
    for rank, name in targets:
        values = []
        for count in counts:
            odds = next_distribution(profile, count, rank)
            values.append(f"{100.0 * odds[rank - 1]:.1f}%")
        print(f"| {name} | " + " | ".join(values) + " |")


def main():
    print("# TierZ reforge probabilities\n")
    print("Generated by `tools/reforge_metrics.py`. Assumes TierZ's default")
    print("reforge modifier (0.9), no player luck, no LevelZ bonuses, four")
    print("attributes per rarity. Netherite rows use a netherite ingot in")
    print("slot 0; diamond and low-tier rows use no netherite ingot unless")
    print("their heading says otherwise.\n")

    print_early_table()

    print("\n## Netherite\n")
    print("Prior successes are capped at 15; the next reforge is guaranteed")
    print("Unique at 15 prior successes (the 16th successful reforge). The")
    print("power-1.27 ramp is about 0.6x the pace of the old 8-success curve.\n")
    print("| Prior successes | Next-reforge Unique chance |")
    print("|---:|---:|")
    for count in range(16):
        print(f"| {count} | {100.0 * NETHERITE.unique(count):.1f}% |")

    print_next_table(NETHERITE, -1, "Fresh item, current rarity none", range(16))
    print_next_table(NETHERITE, 4, "Current Legendary item", range(16))

    print_state_table(NETHERITE, list(range(1, 17)), precision=3)
    expectation, by_step = first_hit(NETHERITE, {UNIQUE})
    print(f"\nExpected first Unique: **{expectation:.2f}** reforges.")
    print(f"P(Unique by 16): **{100.0 * by_step[16]:.3f}%**; "
          f"P(no Unique in the first 15): **{100.0 * (1.0 - by_step[15]):.3f}%**.")

    print("\n## Diamond\n")
    counts = [0, 10, 20, 30, 40, 50, 60, 70, 80, 90, 99]
    steps = [10, 20, 30, 40, 50, 60, 70, 80, 90, 100]
    print_next_table(DIAMOND, -1, "Fresh item, current rarity none", counts)
    print_next_table(DIAMOND, 4, "Current Legendary item", counts)
    print_state_table(DIAMOND, steps)
    expectation, by_step = first_hit(DIAMOND, {4, UNIQUE})
    unique_expectation, unique_by_step = first_hit(DIAMOND, {UNIQUE})
    print(f"\nExpected first Legendary/Unique: **{expectation:.2f}**; "
          f"P(by 20): **{100.0 * by_step[20]:.2f}%**.")
    print(f"Expected first Unique: **{unique_expectation:.1f}**; "
          f"P(Unique by 50): **{100.0 * unique_by_step[50]:.2f}%**; "
          f"P(Unique by 100): **{100.0 * unique_by_step[100]:.2f}%**.")

    print("\n## Low tier\n")
    print_next_table(LOW, -1, "Fresh item, current rarity none", counts)
    print_next_table(LOW, 4, "Current Legendary item", counts)
    print_state_table(LOW, steps)
    expectation, by_step = first_hit(LOW, {4, UNIQUE})
    unique_expectation, unique_by_step = first_hit(LOW, {UNIQUE})
    print(f"\nExpected first Legendary/Unique: **{expectation:.2f}**; "
          f"P(by 20): **{100.0 * by_step[20]:.2f}%**.")
    print(f"Expected first Unique: **{unique_expectation:.1f}**; "
          f"P(Unique by 50): **{100.0 * unique_by_step[50]:.2f}%**; "
          f"P(Unique by 100): **{100.0 * unique_by_step[100]:.2f}%**.")

    print("\n## Downgrade chance\n")
    print_downgrade_table(DIAMOND, "Diamond")
    print_downgrade_table(LOW, "Low tier")


if __name__ == "__main__":
    main()
