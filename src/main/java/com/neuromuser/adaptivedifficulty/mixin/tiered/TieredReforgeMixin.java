package com.neuromuser.adaptivedifficulty.mixin.tiered;

import com.neuromuser.adaptivedifficulty.AdaptiveDifficulty;
import com.neuromuser.adaptivedifficulty.event.TieredContext;
import com.neuromuser.adaptivedifficulty.event.TieredRarity;
import com.neuromuser.adaptivedifficulty.event.TieredReforgeData;
import draylar.tiered.Tiered;
import draylar.tiered.api.ModifierUtils;
import draylar.tiered.api.PotentialAttribute;
import draylar.tiered.reforge.ReforgeScreenHandler;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Gives netherite-ingot reforges a minimum result rarity, prevents them from
 * downgrading an item, and maintains the per-item reforge pity counter. The
 * catalyst is slot 0, the item being reforged is slot 1, and the amethyst
 * shard is slot 2 in TierZ's reforge screen.
 *
 * <p>The counter is only increased after TierZ actually consumes the catalyst
 * and shard. A blocked or failed reforge restores the old tier and consumes
 * nothing, so it must not advance the pity curve. The counter resets to zero
 * on a Unique result and is capped by {@link TieredReforgeData#MAX_PITY_COUNT}.</p>
 *
 * <p>This class is skipped by {@code AdaptiveMixinPlugin} when TierZ is
 * absent.</p>
 */
@Mixin(ReforgeScreenHandler.class)
public class TieredReforgeMixin {

    @Inject(method = "reforge", at = @At("HEAD"))
    private void adaptiveDifficulty$beginReforge(CallbackInfo ci) {
        // Clear any value left behind by a previous reforge that threw before
        // reaching its RETURN injection.
        TieredContext.clearMinRarity();
        TieredContext.clearReforge();

        ScreenHandler handler = (ScreenHandler) (Object) this;
        ItemStack catalyst = handler.getSlot(0).getStack();
        ItemStack item = handler.getSlot(1).getStack();

        // Capture the pre-reforge counter for the attribute mixin. Every
        // reforge is tracked, not only netherite ones.
        TieredContext.beginReforge(item, catalyst.getCount());

        try {
            if (!catalyst.isOf(Items.NETHERITE_INGOT)) {
                return;
            }

            Identifier currentId = ModifierUtils.getAttributeId(item);
            int currentRank = TieredRarity.rankOf(currentId, weightOf(currentId));
            int floor = Math.max(currentRank, TieredRarity.EPIC.getRank());
            TieredContext.setMinRarity(floor);
        } catch (RuntimeException | LinkageError exception) {
            AdaptiveDifficulty.LOGGER.warn(
                    "TierZ netherite reforge floor could not be applied", exception);
        }
    }

    @Inject(method = "reforge", at = @At("RETURN"))
    private void adaptiveDifficulty$finishReforge(CallbackInfo ci) {
        try {
            ScreenHandler handler = (ScreenHandler) (Object) this;
            int catalystBefore = TieredContext.getReforgeCatalystCount();
            int catalystAfter = handler.getSlot(0).getStack().getCount();

            // Both the catalyst (slot 0) and the amethyst shard (slot 2) are
            // consumed only when the roll produced a new tier. Comparing the
            // catalyst count is enough to distinguish success from a failed
            // roll that restored the previous tier.
            if (catalystBefore >= 0 && catalystAfter < catalystBefore) {
                ItemStack item = handler.getSlot(1).getStack();
                if (!item.isEmpty()) {
                    updateCounter(item);
                }
            }
        } catch (RuntimeException | LinkageError exception) {
            AdaptiveDifficulty.LOGGER.warn(
                    "TierZ reforge pity counter could not be updated", exception);
        } finally {
            TieredContext.clearMinRarity();
            TieredContext.clearReforge();
        }
    }

    private static void updateCounter(ItemStack item) {
        int previous = TieredReforgeData.getCount(item);
        Identifier newId = ModifierUtils.getAttributeId(item);
        int newRank = TieredRarity.rankOf(newId, weightOf(newId));

        int next = newRank >= TieredRarity.UNIQUE.getRank()
                ? 0
                : Math.min(TieredReforgeData.MAX_PITY_COUNT, previous + 1);
        TieredReforgeData.setCount(item, next);
    }

    private static int weightOf(Identifier id) {
        if (id == null || Tiered.ATTRIBUTE_DATA_LOADER == null) {
            return -1;
        }
        PotentialAttribute attribute = Tiered.ATTRIBUTE_DATA_LOADER.getItemAttributes().get(id);
        return attribute != null ? attribute.getWeight() : -1;
    }
}
