package com.neuromuser.adaptivedifficulty.client;

import com.neuromuser.adaptivedifficulty.event.TieredRarity;
import com.neuromuser.adaptivedifficulty.event.TieredReforgeData;
import com.neuromuser.adaptivedifficulty.event.TieredReforgeMath;
import com.neuromuser.adaptivedifficulty.event.TieredReforgeProfile;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Draws a reforge odds side panel on TierZ's reforge screen only.
 *
 * <p>The panel is intentionally client-side and reflection-only. It models the
 * default TierZ weights with no luck or LevelZ bonuses, so the percentages are
 * labelled approximate. The actual server roll is still authoritative.</p>
 */
public final class ReforgeOddsPanel {

    private static final String REFORGE_SCREEN_CLASS = "draylar.tiered.reforge.ReforgeScreen";
    private static final int SCREEN_WIDTH = 176;
    private static final int SCREEN_HEIGHT = 166;

    private static final int PANEL_WIDTH = 132;
    private static final int PANEL_HEIGHT = 154;
    private static final int PADDING = 6;
    private static final int LINE = 10;
    private static final int ROW = 12;

    private static final Set<Screen> REGISTERED =
            Collections.newSetFromMap(new WeakHashMap<>());

    private static boolean visible = true;

    private ReforgeOddsPanel() {
    }

    /** Toggles the side panel and returns its new visibility. */
    public static boolean toggle() {
        visible = !visible;
        return visible;
    }

    public static boolean isVisible() {
        return visible;
    }

    public static void register() {
        if (!FabricLoader.getInstance().isModLoaded("tiered")) {
            return;
        }

        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (!REFORGE_SCREEN_CLASS.equals(screen.getClass().getName())) {
                return;
            }
            if (!REGISTERED.add(screen)) {
                return;
            }

            ScreenEvents.afterRender(screen).register(
                    (renderedScreen, context, mouseX, mouseY, tickDelta) ->
                            render(client, context, renderedScreen));
        });
    }

    private static void render(MinecraftClient client, DrawContext context, Screen screen) {
        if (!visible || !(screen instanceof HandledScreen<?> handled)) {
            return;
        }

        ScreenHandler handler = handled.getScreenHandler();
        ItemStack item = handler.getSlot(1).getStack();
        ItemStack catalyst = handler.getSlot(0).getStack();

        int guiLeft = (screen.width - SCREEN_WIDTH) / 2;
        int guiTop = (screen.height - SCREEN_HEIGHT) / 2;
        int left = guiLeft + SCREEN_WIDTH + 6;
        if (left + PANEL_WIDTH > screen.width - 2) {
            left = guiLeft - PANEL_WIDTH - 6;
        }
        if (left < 2) {
            left = Math.max(2, screen.width - PANEL_WIDTH - 2);
        }
        int top = Math.max(2, guiTop);

        context.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, 0xD0101010);
        context.drawBorder(left, top, PANEL_WIDTH, PANEL_HEIGHT, 0xFF505050);

        int x = left + PADDING;
        int y = top + PADDING;

        context.drawTextWithShadow(client.textRenderer,
                Text.translatable("panel.adaptive-difficulty.reforge_odds"),
                x, y, 0xFFFFFFFF);
        y += LINE + 2;

        if (item.isEmpty()) {
            drawMessage(client, context, x, y,
                    "panel.adaptive-difficulty.place_item");
            return;
        }

        if (!TieredClientReflection.isAvailable()) {
            drawMessage(client, context, x, y,
                    "panel.adaptive-difficulty.unavailable");
            return;
        }

        if (TieredClientReflection.isUnique(item)) {
            drawMessage(client, context, x, y,
                    "panel.adaptive-difficulty.locked");
            y += LINE;
            drawMessage(client, context, x, y,
                    "panel.adaptive-difficulty.locked_hint");
            return;
        }

        List<TieredClientReflection.PoolEntry> pool =
                TieredClientReflection.getAttributePool(item.getItem());
        if (pool.isEmpty()) {
            drawMessage(client, context, x, y,
                    "panel.adaptive-difficulty.no_pool");
            return;
        }

        TieredReforgeProfile profile = TieredReforgeProfile.forItem(item.getItem());
        int count = Math.min(profile.getPityCap(), TieredReforgeData.getCount(item));
        int currentRank = TieredClientReflection.getCurrentRank(item);
        // TierZ only accepts a netherite ingot as a catalyst for netherite
        // gear; the profile's ingot branch is unreachable for diamond/low.
        boolean netheriteIngot = profile == TieredReforgeProfile.NETHERITE
                && catalyst.isOf(Items.NETHERITE_INGOT);
        int floor = profile.getFloorRank(currentRank, netheriteIngot);

        context.drawTextWithShadow(client.textRenderer,
                Text.translatable("panel.adaptive-difficulty.prior",
                        count, profile.getDisplayMax()),
                x, y, 0xFFE0E0E0);
        y += LINE;

        Text catalystText = netheriteIngot
                ? Text.translatable("panel.adaptive-difficulty.catalyst_netherite")
                : Text.translatable("panel.adaptive-difficulty.catalyst_other");
        context.drawTextWithShadow(client.textRenderer, catalystText, x, y, 0xFFB0B0B0);
        y += LINE;

        Text floorText = floor < 0
                ? Text.translatable("panel.adaptive-difficulty.no_floor")
                : Text.translatable("panel.adaptive-difficulty.floor",
                        Text.translatable(TieredRarity.byRank(floor).getTranslationKey()));
        context.drawTextWithShadow(client.textRenderer, floorText, x, y, 0xFFB0B0B0);
        y += LINE + 2;

        List<Integer> weights = new ArrayList<>(pool.size());
        int[] ranks = new int[pool.size()];
        for (int i = 0; i < pool.size(); i++) {
            TieredClientReflection.PoolEntry entry = pool.get(i);
            // TierZ's reforge pass: max(1, baseWeight + 1) per valid attribute.
            weights.add(Math.max(1, entry.weight() + 1));
            ranks[i] = TieredRarity.rankOf(entry.id(), entry.weight());
        }

        double[] odds = TieredReforgeMath.simulateNextReforge(
                weights, ranks, profile, count, currentRank, floor,
                TieredClientReflection.getReforgeModifier());

        if (odds == null) {
            drawMessage(client, context, x, y,
                    "panel.adaptive-difficulty.no_pool");
            return;
        }

        for (int rank = 0; rank <= TieredRarity.UNIQUE.getRank(); rank++) {
            int color = rarityColor(rank);
            double probability = Math.max(0.0, Math.min(1.0, odds[rank]));

            context.drawTextWithShadow(client.textRenderer,
                    Text.translatable(TieredRarity.byRank(rank).getTranslationKey()),
                    x, y, color);

            String percent = String.format(Locale.ROOT, "%.1f%%", probability * 100.0);
            int percentWidth = client.textRenderer.getWidth(percent);
            context.drawTextWithShadow(client.textRenderer, percent,
                    left + PANEL_WIDTH - PADDING - percentWidth, y, 0xFFFFFFFF);

            int barWidth = (int) Math.round(probability * (PANEL_WIDTH - PADDING * 2));
            if (barWidth > 0) {
                context.fill(x, y + 9, x + barWidth, y + 10, color);
            }
            y += ROW;
        }

        Text status = statusLine(profile, count);
        if (status != null) {
            context.drawTextWithShadow(client.textRenderer, status, x, y, 0xFFD0D0D0);
        }

        context.drawTextWithShadow(client.textRenderer,
                Text.translatable("panel.adaptive-difficulty.approximate"),
                x, top + PANEL_HEIGHT - PADDING - 8, 0xFF808080);
    }

    private static Text statusLine(TieredReforgeProfile profile, int count) {
        // include the guaranteed success itself: count 0 on netherite needs
        // 8 more successes, count 7 needs the next one.
        int remaining = profile.getUniqueGuarantee() - count + 1;
        if (remaining <= 1) {
            return Text.translatable("panel.adaptive-difficulty.guaranteed_next");
        }
        return Text.translatable("panel.adaptive-difficulty.guarantee", remaining);
    }

    private static void drawMessage(MinecraftClient client, DrawContext context,
                                    int x, int y, String key) {
        context.drawTextWithShadow(client.textRenderer, Text.translatable(key),
                x, y, 0xFFB0B0B0);
    }

    private static int rarityColor(int rank) {
        return switch (rank) {
            case 0 -> 0xFFB0B0B0;
            case 1 -> 0xFF55FF55;
            case 2 -> 0xFF55AAFF;
            case 3 -> 0xFFAA55FF;
            case 4 -> 0xFFFFAA00;
            default -> 0xFFFF55FF;
        };
    }
}
