package com.neuromuser.adaptivedifficulty.client;

import com.neuromuser.adaptivedifficulty.event.TieredReforgeData;
import com.neuromuser.adaptivedifficulty.event.TieredReforgeProfile;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;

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

        // Generic escape hatch for HUD/recipe-viewer panels (EMI, REI, JEI,
        // etc.) that share the reforge screen. This is deliberately a toggle,
        // not an EMI-specific offset: users can hide the panel when another
        // mod occupies that space and show it again when they are done.
        if (FabricLoader.getInstance().isModLoaded("tiered")) {
            KeyBinding togglePanel = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                    "key.adaptive-difficulty.toggle_reforge_panel",
                    InputUtil.Type.KEYSYM,
                    GLFW.GLFW_KEY_O,
                    "category.adaptive-difficulty"
            ));

            ClientTickEvents.END_CLIENT_TICK.register(client -> {
                while (togglePanel.wasPressed()) {
                    boolean shown = ReforgeOddsPanel.toggle();
                    if (client.player != null) {
                        client.player.sendMessage(Text.translatable(shown
                                ? "message.adaptive-difficulty.panel_shown"
                                : "message.adaptive-difficulty.panel_hidden"), true);
                    }
                }
            });
        }
    }
}
