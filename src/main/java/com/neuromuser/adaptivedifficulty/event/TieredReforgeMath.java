package com.neuromuser.adaptivedifficulty.event;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Shared reforge weight math used by the TierZ mixins and the client odds
 * panel. Keeping both paths on the same operations prevents the panel from
 * drifting away from the in-game roll.
 *
 * <p>TierZ picks its random index from the total before the final sort, so any
 * change made at the final sort must preserve that total. The absolute Unique
 * pass does exactly that: it allocates an exact share of the total to Unique
 * attributes and rescales the rest, instead of adding a relative weight that
 * the rarity floor could amplify.</p>
 */
public final class TieredReforgeMath {

    private TieredReforgeMath() {
    }

    /**
     * First-sort pass: removes the baseline Unique weight for non-Unique items,
     * applies the profile's Epic/Legendary pity bonuses, then applies the
     * rarity floor.
     *
     * @param currentRank current rarity rank, or -1 for an unmodified item
     */
    public static void applyReforgeWeights(List<Integer> weights, int[] ranks,
                                           TieredReforgeProfile profile, int reforgeCount,
                                           int minRarity, int currentRank) {
        int size = Math.min(weights.size(), ranks.length);
        if (size <= 0) {
            return;
        }

        boolean currentUnique = currentRank >= TieredRarity.UNIQUE.getRank();
        if (!currentUnique && hasNonUniqueCandidate(weights, ranks, size)) {
            for (int i = 0; i < size; i++) {
                if (ranks[i] >= TieredRarity.UNIQUE.getRank()) {
                    weights.set(i, 0);
                }
            }
        }

        int effectiveCount = Math.max(0, Math.min(profile.getPityCap(), reforgeCount));
        // Scale before the total is computed. This gives the final-sort
        // absolute Unique share enough integer resolution to track the
        // intended N/15 or percentage curve instead of snapping to a few
        // coarse fractions on small weight totals. Fresh diamond/low items
        // already have a small base Unique chance, so they need the scaled
        // total even at count 0. Netherite at count 0 has no Unique chance and
        // is left unscaled; the jump suppression still applies to it.
        if (effectiveCount > 0 || profile.getUniqueFraction(effectiveCount) > 0.0) {
            for (int i = 0; i < weights.size(); i++) {
                weights.set(i, weights.get(i) * TieredReforgeProfile.WEIGHT_SCALE);
            }
            if (profile.hasRarityBonuses()) {
                for (int i = 0; i < size; i++) {
                    int bonus = profile.getScaledBonus(ranks[i], effectiveCount);
                    if (bonus > 0) {
                        weights.set(i, weights.get(i) + bonus);
                    }
                }
            }
        }

        applyEarlyJumpSuppression(weights, ranks, size, profile, effectiveCount, currentRank);
        applyDowngradeSuppression(weights, ranks, size, profile, effectiveCount, currentRank);
        applyRarityFloor(weights, ranks, minRarity);
    }

    /**
     * Reduces Epic/Legendary weights that are above the item's current rarity
     * and moves the removed weight to the rarity the item already has (Rare
     * for a fresh item). Moving instead of deleting keeps the stay chance high
     * and stops the downgrade chance from rising as a side effect.
     */
    private static void applyEarlyJumpSuppression(List<Integer> weights, int[] ranks, int size,
                                                  TieredReforgeProfile profile, int reforgeCount,
                                                  int currentRank) {
        double factor = profile.getEarlyJumpFactor(reforgeCount);
        if (factor >= 1.0 || size <= 0) {
            return;
        }

        int recipient = currentRank >= 0 ? currentRank : TieredRarity.RARE.getRank();
        long moved = 0;
        for (int i = 0; i < size; i++) {
            int rank = ranks[i];
            if (rank < TieredRarity.EPIC.getRank() || rank <= currentRank) {
                continue;
            }
            int weight = weights.get(i);
            if (weight <= 0) {
                continue;
            }
            int scaled = (int) Math.round(weight * factor);
            if (scaled < weight) {
                moved += weight - scaled;
                weights.set(i, scaled);
            }
        }
        addWeightToRank(weights, ranks, size, recipient, moved);
    }

    /**
     * Shrinks weights below the item's current rarity as the pity counter
     * grows, so late reforges rarely lose a level even though the one-level
     * floor still allows it. The removed weight is moved to the current
     * rarity.
     */
    private static void applyDowngradeSuppression(List<Integer> weights, int[] ranks, int size,
                                                  TieredReforgeProfile profile, int reforgeCount,
                                                  int currentRank) {
        if (currentRank < 0 || size <= 0) {
            return;
        }

        double factor = profile.getDowngradeFactor(reforgeCount);
        if (factor >= 1.0) {
            return;
        }

        long moved = 0;
        for (int i = 0; i < size; i++) {
            if (ranks[i] >= currentRank) {
                continue;
            }
            int weight = weights.get(i);
            if (weight <= 0) {
                continue;
            }
            int scaled = (int) Math.round(weight * factor);
            if (scaled < weight) {
                moved += weight - scaled;
                weights.set(i, scaled);
            }
        }
        addWeightToRank(weights, ranks, size, currentRank, moved);
    }

    /** Splits {@code amount} evenly across every positive attribute of a rank. */
    private static void addWeightToRank(List<Integer> weights, int[] ranks, int size,
                                        int targetRank, long amount) {
        if (amount <= 0 || targetRank < 0) {
            return;
        }

        int count = 0;
        for (int i = 0; i < size; i++) {
            if (ranks[i] == targetRank && weights.get(i) > 0) {
                count++;
            }
        }
        if (count <= 0) {
            return;
        }

        long each = amount / count;
        long remainder = amount % count;
        int seen = 0;
        for (int i = 0; i < size && seen < count; i++) {
            if (ranks[i] != targetRank || weights.get(i) <= 0) {
                continue;
            }
            long added = each + (seen < remainder ? 1 : 0);
            long updated = weights.get(i) + added;
            weights.set(i, (int) Math.min(Integer.MAX_VALUE, updated));
            seen++;
        }
    }

    /**
     * First-sort floor: zeroes every attribute below the requested rarity. If
     * the item's pool cannot reach the floor, the best available rarity is used
     * instead of producing an all-zero weight list.
     */
    public static void applyRarityFloor(List<Integer> weights, int[] ranks, int minRarity) {
        if (minRarity < 0) {
            return;
        }

        int size = Math.min(weights.size(), ranks.length);
        int maxAvailable = maxAvailableRank(weights, ranks, size);
        if (maxAvailable < 0) {
            return;
        }

        int effectiveMin = Math.min(minRarity, maxAvailable);
        if (effectiveMin <= TieredRarity.COMMON.getRank()) {
            return;
        }
        if (!hasCandidateAtOrAbove(weights, ranks, size, effectiveMin)) {
            return;
        }

        for (int i = 0; i < size; i++) {
            if (ranks[i] < effectiveMin) {
                weights.set(i, 0);
            }
        }
    }

    /**
     * Final-sort floor. TierZ has already chosen its random index from the
     * current total, so the removed weight is moved to the best available
     * candidate instead of leaving gaps. For normal pools the first-sort floor
     * already removed these candidates, so this is a no-op.
     */
    public static void applyRarityFloorPreservingTotal(List<Integer> weights, int[] ranks,
                                                       int minRarity) {
        if (minRarity < 0) {
            return;
        }

        int size = Math.min(weights.size(), ranks.length);
        int maxAvailable = maxAvailableRank(weights, ranks, size);
        if (maxAvailable < 0) {
            return;
        }

        int effectiveMin = Math.min(minRarity, maxAvailable);
        if (effectiveMin <= TieredRarity.COMMON.getRank()) {
            return;
        }
        if (!hasCandidateAtOrAbove(weights, ranks, size, effectiveMin)) {
            return;
        }

        int target = -1;
        long removed = 0;
        for (int i = 0; i < size; i++) {
            int weight = weights.get(i);
            if (ranks[i] < effectiveMin) {
                if (weight > 0) {
                    removed += weight;
                    weights.set(i, 0);
                }
            } else if (weight > 0 && (target < 0 || ranks[i] > ranks[target])) {
                target = i;
            }
        }

        if (target < 0 || removed <= 0) {
            return;
        }

        long updated = weights.get(target) + removed;
        weights.set(target, (int) Math.min(Integer.MAX_VALUE, updated));
    }

    /**
     * Gives Unique an exact share of the current total while preserving that
     * total. Non-Unique items have their natural Unique weight removed first,
     * because TierZ's reforge {@code +1} pass would otherwise give every
     * zero-weight Unique attribute a baseline 1. If the item is already Unique,
     * the natural Unique share is a floor: the pity curve can increase it but
     * can never force a downgrade.
     *
     * @param currentRank current rarity rank, or -1 for an unmodified item
     */
    public static void applyAbsoluteUniquePreservingTotal(List<Integer> weights, int[] ranks,
                                                          double fraction, int currentRank) {
        int size = Math.min(weights.size(), ranks.length);
        if (size <= 0) {
            return;
        }

        if (currentRank < TieredRarity.UNIQUE.getRank()
                && hasNonUniqueCandidate(weights, ranks, size)) {
            for (int i = 0; i < size; i++) {
                if (ranks[i] >= TieredRarity.UNIQUE.getRank()) {
                    weights.set(i, 0);
                }
            }
        }

        long total = 0;
        long uniqueSum = 0;
        int uniqueCount = 0;
        for (int i = 0; i < size; i++) {
            int weight = Math.max(0, weights.get(i));
            total += weight;
            if (ranks[i] >= TieredRarity.UNIQUE.getRank()) {
                uniqueSum += weight;
                uniqueCount++;
            }
        }

        if (total <= 0 || uniqueCount == 0) {
            return;
        }

        double natural = (double) uniqueSum / total;
        double target = Math.max(0.0, Math.min(1.0, Math.max(fraction, natural)));
        if (target <= natural + 1.0e-9) {
            return;
        }

        int targetUnique = (int) Math.min(total, Math.round(target * total));
        if (targetUnique <= 0 && target > 0.0) {
            // Small pools (for example an already-Legendary low-tier item)
            // can round a sub-percent base chance down to zero. Keep at least
            // one Unique weight so the base chance remains possible instead of
            // disappearing on high-rarity items.
            targetUnique = 1;
        }
        int nonUniqueTarget = (int) total - targetUnique;
        long nonUniqueSum = total - uniqueSum;
        if (nonUniqueSum <= 0) {
            return;
        }

        // Prefer the largest original non-Unique weight for rounding drift.
        // After the floor, below-floor candidates are zero, so this cannot
        // resurrect a rarity the floor removed.
        int largestIndex = -1;
        int largestOriginal = -1;
        for (int i = 0; i < size; i++) {
            if (ranks[i] >= TieredRarity.UNIQUE.getRank()) {
                continue;
            }
            int weight = Math.max(0, weights.get(i));
            int scaled = (int) Math.max(0,
                    Math.round((double) weight * nonUniqueTarget / nonUniqueSum));
            weights.set(i, scaled);
            if (weight > largestOriginal) {
                largestOriginal = weight;
                largestIndex = i;
            }
        }

        int base = targetUnique / uniqueCount;
        int remainder = targetUnique % uniqueCount;
        int seen = 0;
        for (int i = 0; i < size; i++) {
            if (ranks[i] < TieredRarity.UNIQUE.getRank()) {
                continue;
            }
            weights.set(i, base + (seen < remainder ? 1 : 0));
            seen++;
        }

        long newTotal = sum(weights, size);
        long drift = total - newTotal;
        if (drift != 0) {
            fixNonUniqueDrift(weights, ranks, size, drift, largestIndex);
        }
    }

    /**
     * TierZ's reforge modifier: every weight above half of the maximum is
     * multiplied by the configured factor, with a minimum of 1.
     */
    public static void applyReforgeModifier(List<Integer> weights, float modifier) {
        int maxWeight = 0;
        for (int weight : weights) {
            if (weight > maxWeight) {
                maxWeight = weight;
            }
        }
        if (maxWeight <= 0) {
            return;
        }

        float factor = Math.max(0.0f, modifier);
        int threshold = maxWeight / 2;
        for (int i = 0; i < weights.size(); i++) {
            int weight = weights.get(i);
            if (weight > threshold) {
                weights.set(i, Math.max(1, (int) (weight * factor)));
            }
        }
    }

    /**
     * Simulates one reforge for the odds panel. {@code reforgeWeights} must
     * already include TierZ's {@code max(1, baseWeight + 1)} reforge pass.
     * Returns six rarity probabilities, or {@code null} when the pool is empty.
     */
    public static double[] simulateNextReforge(List<Integer> reforgeWeights, int[] ranks,
                                               TieredReforgeProfile profile, int reforgeCount,
                                               int currentRank, int minRarity,
                                               float reforgeModifier) {
        int size = Math.min(reforgeWeights.size(), ranks.length);
        if (size <= 0) {
            return null;
        }

        List<Integer> weights = new ArrayList<>(reforgeWeights.subList(0, size));
        int[] rankCopy = Arrays.copyOf(ranks, size);

        if (size > 2) {
            // TierZ only runs its first sort and its reforge modifier when the
            // pool has more than two attributes. For tiny pools the pity
            // bonuses never enter the roll, so the panel must not show them.
            applyReforgeWeights(weights, rankCopy, profile, reforgeCount, minRarity, currentRank);
            applyReforgeModifier(weights, reforgeModifier);
        } else {
            applyRarityFloorPreservingTotal(weights, rankCopy, minRarity);
        }

        applyAbsoluteUniquePreservingTotal(weights, rankCopy,
                profile.getUniqueFraction(reforgeCount), currentRank);

        long total = sum(weights, size);
        if (total <= 0) {
            return null;
        }

        double[] odds = new double[TieredRarity.UNIQUE.getRank() + 1];
        for (int i = 0; i < size; i++) {
            int rank = rankCopy[i];
            if (rank >= 0 && rank < odds.length) {
                odds[rank] += (double) weights.get(i) / total;
            }
        }
        return odds;
    }

    private static boolean hasNonUniqueCandidate(List<Integer> weights, int[] ranks, int size) {
        for (int i = 0; i < size; i++) {
            if (ranks[i] < TieredRarity.UNIQUE.getRank() && weights.get(i) > 0) {
                return true;
            }
        }
        return false;
    }

    private static int maxAvailableRank(List<Integer> weights, int[] ranks, int size) {
        int maxAvailable = -1;
        for (int i = 0; i < size; i++) {
            if (weights.get(i) > 0) {
                maxAvailable = Math.max(maxAvailable, ranks[i]);
            }
        }
        return maxAvailable;
    }

    private static boolean hasCandidateAtOrAbove(List<Integer> weights, int[] ranks, int size,
                                                 int minRarity) {
        for (int i = 0; i < size; i++) {
            if (ranks[i] >= minRarity && weights.get(i) > 0) {
                return true;
            }
        }
        return false;
    }

    private static long sum(List<Integer> weights, int size) {
        long total = 0;
        for (int i = 0; i < size; i++) {
            total += Math.max(0, weights.get(i));
        }
        return total;
    }

    private static void fixNonUniqueDrift(List<Integer> weights, int[] ranks, int size,
                                          long drift, int preferredIndex) {
        if (drift == 0) {
            return;
        }

        if (preferredIndex >= 0 && preferredIndex < size
                && ranks[preferredIndex] < TieredRarity.UNIQUE.getRank()) {
            long adjusted = weights.get(preferredIndex) + drift;
            if (adjusted >= 0 && adjusted <= Integer.MAX_VALUE) {
                weights.set(preferredIndex, (int) adjusted);
                return;
            }
        }

        int step = drift > 0 ? 1 : -1;
        long remaining = Math.abs(drift);
        while (remaining > 0) {
            int best = -1;
            int bestWeight = 0;
            for (int i = 0; i < size; i++) {
                if (ranks[i] >= TieredRarity.UNIQUE.getRank()) {
                    continue;
                }
                int weight = weights.get(i);
                if (weight <= 0) {
                    continue;
                }
                if (weight > bestWeight) {
                    bestWeight = weight;
                    best = i;
                }
            }
            if (best < 0) {
                // Positive drift can still go to the preferred allowed
                // candidate when every non-Unique weight rounded to zero.
                if (step > 0 && preferredIndex >= 0 && preferredIndex < size
                        && ranks[preferredIndex] < TieredRarity.UNIQUE.getRank()) {
                    weights.set(preferredIndex, weights.get(preferredIndex) + step);
                    remaining--;
                    continue;
                }
                return;
            }
            weights.set(best, weights.get(best) + step);
            remaining--;
        }
    }
}
