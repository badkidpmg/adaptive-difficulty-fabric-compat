package com.neuromuser.adaptivedifficulty.client;

import net.fabricmc.api.ClientModInitializer;

/**
 * Client-only hooks. Kept out of the common entrypoint so a dedicated server
 * never loads client reflection or screen classes.
 */
public final class AdaptiveDifficultyClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        ReforgeOddsPanel.register();
    }
}
