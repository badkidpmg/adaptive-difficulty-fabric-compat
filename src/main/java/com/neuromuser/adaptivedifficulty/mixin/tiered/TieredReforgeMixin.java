package com.neuromuser.adaptivedifficulty.mixin.tiered;

import com.neuromuser.adaptivedifficulty.AdaptiveDifficulty;
import com.neuromuser.adaptivedifficulty.event.TieredContext;
import com.neuromuser.adaptivedifficulty.event.TieredRarity;
import com.neuromuser.adaptivedifficulty.event.TieredReforgeData;
import com.neuromuser.adaptivedifficulty.event.TieredReforgeProfile;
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
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies the per-profile rarity floor, keeps the per-item reforge counter and
 * blocks re-forging a Unique item.
 *
 * <p>The catalyst is slot 0, the item being reforged is slot 1, and the
 * amethyst shard is slot 2 in TierZ's reforge screen. The counter is only
 * increased after TierZ actually consumes the catalyst and shard. A blocked or
 * failed reforge restores the old tier and consumes nothing, so it must not
 * advance the pity curve.</p>
 *
 * <p>Unique is terminal: {@code isReforgeReady} is forced to false so TierZ
 * darkens/disables the button, and {@code reforge} is cancelled as a second
 * guard against a bypassed client. The counter resets to zero on Unique.</p>
 *
 * <p>This class is skipped by {@code AdaptiveMixinPlugin} when TierZ is
 * absent.</p>
 */
@Mixin(ReforgeScreenHandler.class)
public class TieredReforgeMixin {

    // remap = false: isReforgeReady is a TierZ method, and the 1.3.7 compile
    // target does not contain it even though the required 1.3.9 runtime does.
    @Inject(method = "isReforgeReady", at = @At("HEAD"), cancellable = true, remap = false)
    private void adaptiveDifficulty$blockUniqueReforge(CallbackInfoReturnable<Boolean> cir) {
        try {
            ScreenHandler handler = (ScreenHandler) (Object) this;
            if (currentRank(handler.getSlot(1).getStack()) >= TieredRarity.UNIQUE.getRank()) {
                cir.setReturnValue(false);
            }
        } catch (RuntimeException | LinkageError exception) {
            // A failed inspection must not block the screen. The reforge-time
            // guard below still protects the item.
        }
    }

    @Inject(method = "reforge", at = @At("HEAD"), cancellable = true, remap = false)
    private void adaptiveDifficulty$beginReforge(CallbackInfo ci) {
        // Clear any value left behind by a previous reforge that threw before
        // reaching its RETURN injection.
        TieredContext.clearMinRarity();
        TieredContext.clearReforge();

        ScreenHandler handler = (ScreenHandler) (Object) this;
        ItemStack item = handler.getSlot(1).getStack();
        if (item.isEmpty()) {
            return;
        }

        int currentRank;
        try {
            currentRank = currentRank(item);
        } catch (RuntimeException | LinkageError exception) {
            AdaptiveDifficulty.LOGGER.warn(
                    "TierZ reforge rarity could not be read - reforge left unchanged", exception);
            return;
        }

        if (currentRank >= TieredRarity.UNIQUE.getRank()) {
            ci.cancel();
            return;
        }

        ItemStack catalyst = handler.getSlot(0).getStack();
        TieredContext.beginReforge(item, catalyst.getCount(), currentRank);

        try {
            TieredReforgeProfile profile = TieredReforgeProfile.forItem(item.getItem());
            int floor = profile.getFloorRank(
                    currentRank, catalyst.isOf(Items.NETHERITE_INGOT));
            TieredContext.setMinRarity(floor);
        } catch (RuntimeException | LinkageError exception) {
            AdaptiveDifficulty.LOGGER.warn(
                    "TierZ reforge floor could not be applied", exception);
        }
    }

    @Inject(method = "reforge", at = @At("RETURN"), remap = false)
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
        TieredReforgeProfile profile = TieredReforgeProfile.forItem(item.getItem());
        int previous = Math.min(profile.getPityCap(), TieredReforgeData.getCount(item));
        Identifier newId = ModifierUtils.getAttributeId(item);
        int newRank = newId == null ? -1 : TieredRarity.rankOf(newId, weightOf(newId));

        int next = newRank >= TieredRarity.UNIQUE.getRank()
                ? 0
                : Math.min(profile.getPityCap(), previous + 1);
        TieredReforgeData.setCount(item, next);
    }

    private static int currentRank(ItemStack item) {
        if (item == null || item.isEmpty()) {
            return -1;
        }
        Identifier id = ModifierUtils.getAttributeId(item);
        return id == null ? -1 : TieredRarity.rankOf(id, weightOf(id));
    }

    private static int weightOf(Identifier id) {
        if (id == null || Tiered.ATTRIBUTE_DATA_LOADER == null) {
            return -1;
        }
        PotentialAttribute attribute = Tiered.ATTRIBUTE_DATA_LOADER.getItemAttributes().get(id);
        return attribute != null ? attribute.getWeight() : -1;
    }
}
