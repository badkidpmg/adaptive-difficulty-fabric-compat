package com.neuromuser.adaptivedifficulty.mixin.tiered;

import com.neuromuser.adaptivedifficulty.event.TieredContext;
import com.neuromuser.adaptivedifficulty.event.TieredRarity;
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
 * a difficulty-scaled mob gear roll or the netherite reforge floor. Player
 * anvil/reforge rolls are left at TierZ's normal weights at every difficulty.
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
     */
    @ModifyArg(
            method = "getRandomAttributeIDFor",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/libz/util/SortList;concurrentSort(Ljava/util/List;[Ljava/util/List;)V"
            ),
            index = 1
    )
    private static List<?>[] adaptiveDifficulty$modifyWeights(List<?>[] lists) {
        if (lists == null || lists.length < 2 || lists[0] == null || lists[1] == null) {
            return lists;
        }

        List<?> first = lists[0];
        List<?> second = lists[1];
        boolean firstIsWeights = !first.isEmpty() && first.get(0) instanceof Integer;

        @SuppressWarnings("unchecked")
        List<Integer> weights = (List<Integer>) (firstIsWeights ? first : second);
        List<?> attributeIds = firstIsWeights ? second : first;

        if (TieredContext.isReforge()) {
            int minRarity = TieredContext.getMinRarity();
            if (minRarity >= 0) {
                applyRarityFloor(weights, attributeIds, minRarity);
            }
        } else {
            float buff = TieredContext.getMobBuff();
            if (buff > 1.0f) {
                applyRarityBuff(weights, buff);
            }
        }

        return lists;
    }

    private static void applyRarityFloor(List<Integer> weights, List<?> attributeIds, int minRarity) {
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

    private static int rarityRank(Identifier id, int listWeight) {
        if (id != null && Tiered.ATTRIBUTE_DATA_LOADER != null) {
            PotentialAttribute attribute = Tiered.ATTRIBUTE_DATA_LOADER.getItemAttributes().get(id);
            if (attribute != null) {
                return TieredRarity.rankOf(id, attribute.getWeight());
            }
        }
        return TieredRarity.rankOf(id, listWeight);
    }

    private static void applyRarityBuff(List<Integer> weights, float buff) {
        int maxWeight = 0;
        for (int weight : weights) {
            if (weight > maxWeight) {
                maxWeight = weight;
            }
        }
        if (maxWeight <= 0) {
            return;
        }

        for (int i = 0; i < weights.size(); i++) {
            int currentWeight = weights.get(i);
            if (currentWeight > maxWeight / 3) {
                weights.set(i, Math.max(1, (int) (currentWeight / buff)));
            }
        }
    }
}
