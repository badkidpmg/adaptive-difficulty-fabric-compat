package com.neuromuser.adaptivedifficulty.mixin.tiered;

import com.neuromuser.adaptivedifficulty.event.TieredContext;
import com.neuromuser.adaptivedifficulty.event.TieredRarity;
import com.neuromuser.adaptivedifficulty.event.TieredReforgeProfile;
import draylar.tiered.Tiered;
import draylar.tiered.api.ModifierUtils;
import draylar.tiered.api.PotentialAttribute;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Rewrites TierZ's attribute weights only when this mod explicitly asks for it:
 * a difficulty-scaled mob gear roll, the netherite reforge floor, or the
 * per-item reforge pity curve. Player anvil/reforge rolls otherwise keep
 * TierZ's normal weights at every difficulty.
 *
 * <p>Pity must be applied before TierZ computes the total weight, so the first
 * {@code SortList.concurrentSort} call (ordinal 0) is used for reforge changes.
 * The final sort (ordinal 1) runs after the total and only receives
 * total-preserving adjustments (the netherite floor and the mob rarity buff).</p>
 *
 * <p>This class is skipped by {@code AdaptiveMixinPlugin} when TierZ is
 * absent.</p>
 */
@Mixin(ModifierUtils.class)
public class TieredAttributeMixin {

    @Inject(
            method = "getRandomAttributeIDFor",
            at = @At("HEAD")
    )
    private static void adaptiveDifficulty$beginAttributeSelection(
            PlayerEntity playerEntity,
            Item item,
            boolean reforge,
            CallbackInfoReturnable<Identifier> cir
    ) {
        TieredContext.beginAttributeSelection(reforge);
    }

    @Inject(
            method = "getRandomAttributeIDFor",
            at = @At("RETURN")
    )
    private static void adaptiveDifficulty$endAttributeSelection(
            PlayerEntity playerEntity,
            Item item,
            boolean reforge,
            CallbackInfoReturnable<Identifier> cir
    ) {
        TieredContext.endAttributeSelection();
    }

    /**
     * TierZ passes {@code [weights, attributeIds]} as the second argument to
     * {@code SortList.concurrentSort}. Index 1 is used so the mixin can read
     * the rarity of each candidate while rewriting the weights in place.
     *
     * <p>This first invocation happens before TierZ computes the total weight,
     * so pity added here is reflected in the selection distribution.</p>
     */
    @ModifyArg(
            method = "getRandomAttributeIDFor",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/libz/util/SortList;concurrentSort(Ljava/util/List;[Ljava/util/List;)V",
                    ordinal = 0
            ),
            index = 1
    )
    private static List<?>[] adaptiveDifficulty$modifyReforgeWeights(List<?>[] lists) {
        WeightView view = WeightView.of(lists);
        if (view == null) {
            return lists;
        }

        if (TieredContext.isReforge()) {
            TieredReforgeProfile profile = TieredContext.getReforgeProfile();
            if (profile != null) {
                applyReforgeWeights(view.weights, view.attributeIds, profile,
                        TieredContext.getReforgePityCount(), TieredContext.getMinRarity());
            } else {
                applyRarityFloor(view.weights, view.attributeIds, TieredContext.getMinRarity());
            }
        }

        return lists;
    }

    /**
     * The final sort runs after TierZ has already picked a random index from
     * the total weight, so this path must preserve the total. It re-applies the
     * netherite floor total-preservingly (a no-op when the first sort ran, but
     * required for pools with two or fewer attributes, where TierZ skips its
     * first sort) and applies the mob rarity buff for mob gear rolls.
     */
    @ModifyArg(
            method = "getRandomAttributeIDFor",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/libz/util/SortList;concurrentSort(Ljava/util/List;[Ljava/util/List;)V",
                    ordinal = 1
            ),
            index = 1
    )
    private static List<?>[] adaptiveDifficulty$modifyFinalWeights(List<?>[] lists) {
        WeightView view = WeightView.of(lists);
        if (view == null) {
            return lists;
        }

        if (TieredContext.isReforge()) {
            applyRarityFloorPreservingTotal(
                    view.weights, view.attributeIds, TieredContext.getMinRarity());
        } else {
            float buff = TieredContext.getMobBuff();
            if (buff > 1.0f) {
                applyRarityBuff(view.weights, buff);
            }
        }

        return lists;
    }

    /**
     * Applies the per-item pity curve and the netherite floor. TierZ's reforge
     * path gives every valid attribute {@code max(1, weight + 1)}, which means
     * zero-weight unique attributes normally enter the roll at weight 1. The
     * pity design gates Unique behind the profile's threshold, so that +1 is
     * removed here and the unique bonus is the only source of unique weight
     * until the threshold is reached.
     */
    private static void applyReforgeWeights(List<Integer> weights, List<?> attributeIds,
                                            TieredReforgeProfile profile, int count,
                                            int minRarity) {
        int size = Math.min(weights.size(), attributeIds.size());
        int[] ranks = new int[size];

        for (int i = 0; i < size; i++) {
            Object id = attributeIds.get(i);
            ranks[i] = rarityRank(id instanceof Identifier identifier ? identifier : null, weights.get(i));
        }

        if (minRarity < TieredRarity.UNIQUE.getRank()) {
            for (int i = 0; i < size; i++) {
                if (ranks[i] >= TieredRarity.UNIQUE.getRank()) {
                    weights.set(i, Math.max(0, weights.get(i) - 1));
                    if (count < profile.getUniqueStart()) {
                        weights.set(i, 0);
                    }
                }
            }
        }

        if (count > 0) {
            for (int i = 0; i < weights.size(); i++) {
                weights.set(i, weights.get(i) * TieredReforgeProfile.WEIGHT_SCALE);
            }
            for (int i = 0; i < size; i++) {
                int bonus = profile.getScaledBonus(ranks[i], count);
                if (bonus > 0) {
                    weights.set(i, weights.get(i) + bonus);
                }
            }
        }

        applyRarityFloor(weights, attributeIds, minRarity);
    }

    private static void applyRarityFloor(List<Integer> weights, List<?> attributeIds, int minRarity) {
        if (minRarity < 0) {
            return;
        }

        int size = Math.min(weights.size(), attributeIds.size());
        int[] ranks = new int[size];
        int maxAvailable = -1;

        for (int i = 0; i < size; i++) {
            int weight = weights.get(i);
            Object id = attributeIds.get(i);
            ranks[i] = rarityRank(id instanceof Identifier identifier ? identifier : null, weight);
            if (weight > 0) {
                maxAvailable = Math.max(maxAvailable, ranks[i]);
            }
        }

        if (maxAvailable < 0) {
            return;
        }

        // If the item has no attributes at the requested floor, fall back to
        // the best rarity it actually supports instead of producing a null
        // roll or an all-zero weight list.
        int effectiveMin = Math.min(minRarity, maxAvailable);
        if (effectiveMin <= TieredRarity.COMMON.getRank()) {
            return;
        }

        boolean hasCandidate = false;
        for (int i = 0; i < size; i++) {
            if (ranks[i] >= effectiveMin && weights.get(i) > 0) {
                hasCandidate = true;
                break;
            }
        }
        if (!hasCandidate) {
            return;
        }

        for (int i = 0; i < size; i++) {
            if (ranks[i] < effectiveMin) {
                weights.set(i, 0);
            }
        }
    }

    /**
     * Final-sort version of {@link #applyRarityFloor}. TierZ has already chosen
     * its random index from the current total, so simply zeroing below-floor
     * weights would leave gaps and can fall through to TierZ's uniform
     * fallback. Instead, the removed weight is moved to the best available
     * candidate, keeping the total unchanged. For normal items the first-sort
     * floor already removed these candidates, so this method does nothing.
     */
    private static void applyRarityFloorPreservingTotal(List<Integer> weights,
                                                        List<?> attributeIds,
                                                        int minRarity) {
        if (minRarity < 0) {
            return;
        }

        int size = Math.min(weights.size(), attributeIds.size());
        int[] ranks = new int[size];
        int maxAvailable = -1;

        for (int i = 0; i < size; i++) {
            int weight = weights.get(i);
            Object id = attributeIds.get(i);
            ranks[i] = rarityRank(id instanceof Identifier identifier ? identifier : null, weight);
            if (weight > 0) {
                maxAvailable = Math.max(maxAvailable, ranks[i]);
            }
        }

        if (maxAvailable < 0) {
            return;
        }

        int effectiveMin = Math.min(minRarity, maxAvailable);
        if (effectiveMin <= TieredRarity.COMMON.getRank()) {
            return;
        }

        boolean hasCandidate = false;
        for (int i = 0; i < size; i++) {
            if (ranks[i] >= effectiveMin && weights.get(i) > 0) {
                hasCandidate = true;
                break;
            }
        }
        if (!hasCandidate) {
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

    private static int rarityRank(Identifier id, int listWeight) {
        if (id != null && Tiered.ATTRIBUTE_DATA_LOADER != null) {
            PotentialAttribute attribute = Tiered.ATTRIBUTE_DATA_LOADER.getItemAttributes().get(id);
            if (attribute != null) {
                return TieredRarity.rankOf(id, attribute.getWeight());
            }
        }
        return TieredRarity.rankOf(id, listWeight);
    }

    /**
     * Reduces the highest weights, then rescales the whole list so its sum is
     * unchanged. TierZ already picked its random index from the pre-sort total,
     * so a reduced total would make the index fall through to the uniform
     * fallback. Rescaling preserves the reduced distribution exactly.
     */
    private static void applyRarityBuff(List<Integer> weights, float buff) {
        int maxWeight = 0;
        long totalBefore = 0;

        for (int weight : weights) {
            if (weight > maxWeight) {
                maxWeight = weight;
            }
            totalBefore += weight;
        }

        if (maxWeight <= 0 || totalBefore <= 0) {
            return;
        }

        int threshold = maxWeight / 3;
        boolean changed = false;

        for (int i = 0; i < weights.size(); i++) {
            int currentWeight = weights.get(i);
            if (currentWeight > threshold) {
                int reduced = Math.max(1, (int) (currentWeight / buff));
                if (reduced < currentWeight) {
                    weights.set(i, reduced);
                    changed = true;
                }
            }
        }

        if (!changed) {
            return;
        }

        long totalAfter = 0;
        for (int weight : weights) {
            totalAfter += weight;
        }
        if (totalAfter <= 0) {
            return;
        }

        long scaledTotal = 0;
        for (int i = 0; i < weights.size(); i++) {
            int scaled = (int) Math.max(1,
                    Math.round((double) weights.get(i) * totalBefore / totalAfter));
            weights.set(i, scaled);
            scaledTotal += scaled;
        }

        // Correct rounding drift so the sum matches the total TierZ used for
        // its random index.
        long drift = totalBefore - scaledTotal;
        if (drift != 0) {
            for (int i = weights.size() - 1; i >= 0; i--) {
                long adjusted = weights.get(i) + drift;
                if (adjusted >= 0 && adjusted <= Integer.MAX_VALUE) {
                    weights.set(i, (int) adjusted);
                    break;
                }
            }
        }
    }

    private record WeightView(List<Integer> weights, List<?> attributeIds) {

        private static WeightView of(List<?>[] lists) {
            if (lists == null || lists.length < 2 || lists[0] == null || lists[1] == null) {
                return null;
            }

            List<?> first = lists[0];
            List<?> second = lists[1];
            boolean firstIsWeights = !first.isEmpty() && first.get(0) instanceof Integer;
            if (first.isEmpty() && !second.isEmpty() && second.get(0) instanceof Integer) {
                firstIsWeights = false;
            }

            @SuppressWarnings("unchecked")
            List<Integer> weights = (List<Integer>) (firstIsWeights ? first : second);
            List<?> attributeIds = firstIsWeights ? second : first;
            return new WeightView(weights, attributeIds);
        }
    }
}
