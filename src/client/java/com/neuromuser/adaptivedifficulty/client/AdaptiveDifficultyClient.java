package com.neuromuser.adaptivedifficulty.client;

import com.neuromuser.adaptivedifficulty.event.TieredReforgeData;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * Client-only hooks. Kept out of the common entrypoint so a dedicated server
 * never loads client tooltip classes.
 */
public final class AdaptiveDifficultyClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        ItemTooltipCallback.EVENT.register((stack, tooltipContext, tooltipType, lines) -> {
            int count = TieredReforgeData.getCount(stack);
            if (count <= 0) {
                return;
            }

            lines.add(Text.translatable(
                    "tooltip.adaptive-difficulty.reforge_count",
                    count,
                    TieredReforgeData.MAX_PITY_COUNT
            ).formatted(Formatting.GRAY));
        });
    }
}
