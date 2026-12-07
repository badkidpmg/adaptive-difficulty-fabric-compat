package com.neuromuser.adaptivedifficulty.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/**
 * Client-only hooks. Kept out of the common entrypoint so a dedicated server
 * never loads client reflection or screen classes.
 */
public final class AdaptiveDifficultyClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        if (!FabricLoader.getInstance().isModLoaded("tiered")) {
            return;
        }

        // The panel is always visible on TierZ's reforge screen. This key moves
        // it to the other side when a recipe viewer (EMI/JEI/REI) occupies the
        // preferred side. The screen itself handles the press because vanilla
        // keybinds are not delivered while a screen is open.
        KeyBinding switchSide = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.adaptive-difficulty.switch_reforge_panel_side",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_O,
                "category.adaptive-difficulty"
        ));

        ReforgeOddsPanel.register(switchSide);
    }
}
