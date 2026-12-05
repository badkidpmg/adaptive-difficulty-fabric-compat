package com.neuromuser.adaptivedifficulty.mixin.tiered;

import com.neuromuser.adaptivedifficulty.AdaptiveDifficulty;
import com.neuromuser.adaptivedifficulty.event.TieredContext;
import com.neuromuser.adaptivedifficulty.event.TieredRarity;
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
 * Gives netherite-ingot reforges a minimum result rarity and prevents them
 * from downgrading an item. The catalyst is slot 0, the item being reforged is
 * slot 1, and the amethyst shard is slot 2 in TierZ's reforge screen.
 *
 * <p>This class is skipped by {@code AdaptiveMixinPlugin} when TierZ is
 * absent.</p>
 */
@Mixin(ReforgeScreenHandler.class)
public class TieredReforgeMixin {

    @Inject(method = "reforge", at = @At("HEAD"))
    private void adaptiveDifficulty$applyNetheriteFloor(CallbackInfo ci) {
        // Clear any value left behind by a previous reforge that threw before
        // reaching its RETURN injection.
        TieredContext.clearMinRarity();

        try {
            ScreenHandler handler = (ScreenHandler) (Object) this;
            ItemStack catalyst = handler.getSlot(0).getStack();
            if (!catalyst.isOf(Items.NETHERITE_INGOT)) {
                return;
            }

            ItemStack item = handler.getSlot(1).getStack();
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
    private void adaptiveDifficulty$clearNetheriteFloor(CallbackInfo ci) {
        TieredContext.clearMinRarity();
    }

    private static int weightOf(Identifier id) {
        if (id == null || Tiered.ATTRIBUTE_DATA_LOADER == null) {
            return -1;
        }
        PotentialAttribute attribute = Tiered.ATTRIBUTE_DATA_LOADER.getItemAttributes().get(id);
        return attribute != null ? attribute.getWeight() : -1;
    }
}
