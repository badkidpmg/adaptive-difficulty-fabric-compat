package com.neuromuser.adaptivedifficulty.client;

import com.neuromuser.adaptivedifficulty.event.TieredReforgeData;
import com.neuromuser.adaptivedifficulty.event.TieredReforgeProfile;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * Client-only hooks. Kept out of the common entrypoint so a dedicated server
 * never loads client tooltip, reflection or screen classes.
 */
public final class AdaptiveDifficultyClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        ItemTooltipCallback.EVENT.register((stack, tooltipContext, tooltipType, lines) -> {
            TieredReforgeProfile profile = TieredReforgeProfile.forItem(stack.getItem());
            int count = Math.min(profile.getPityCap(), TieredReforgeData.getCount(stack));

            if (count > 0) {
                lines.add(Text.translatable(
                        "tooltip.adaptive-difficulty.reforge_count",
                        count,
                        profile.getDisplayMax()
                ).formatted(Formatting.GRAY));
            }

            if (TieredClientReflection.isUnique(stack)) {
                lines.add(Text.translatable(
                        "tooltip.adaptive-difficulty.reforge_locked"
                ).formatted(Formatting.DARK_PURPLE));
            }
        });

        ReforgeOddsPanel.register();
    }
}
