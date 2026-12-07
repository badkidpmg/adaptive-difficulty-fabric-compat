package com.neuromuser.adaptivedifficulty.client;

import com.neuromuser.adaptivedifficulty.event.TieredRarity;
import com.neuromuser.adaptivedifficulty.event.TieredReforgeData;
import com.neuromuser.adaptivedifficulty.event.TieredReforgeMath;
import com.neuromuser.adaptivedifficulty.event.TieredReforgeProfile;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.text.OrderedText;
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
 *
 * <p>The panel is always visible on the reforge screen. The rebindable panel
 * key switches it between the left and right sides instead of hiding it, which
 * is the generic escape hatch for recipe-viewer panels (EMI, JEI, REI, ...)
 * that occupy one side of the screen.</p>
 */
public final class ReforgeOddsPanel {

    private static final String REFORGE_SCREEN_CLASS = "draylar.tiered.reforge.ReforgeScreen";
    private static final int SCREEN_WIDTH = 176;
    private static final int SCREEN_HEIGHT = 166;

    private static final int PANEL_WIDTH = 132;
    private static final int PADDING = 6;
    private static final int LINE = 10;
    private static final int ROW = 12;
    private static final int SECTION_GAP = 2;

    /** Ignore key repeats and rapid double-taps while the side animation runs. */
    private static final long SIDE_SWITCH_DEBOUNCE_MILLIS = 150L;

    private static final Set<Screen> REGISTERED =
            Collections.newSetFromMap(new WeakHashMap<>());

    private static boolean onRight = true;
    private static long lastSideSwitch;

    private ReforgeOddsPanel() {
    }

    /** Moves the panel to the other side of the anvil. */
    public static void switchSide() {
        onRight = !onRight;
    }

    public static boolean isOnRight() {
        return onRight;
    }

    public static void register(KeyBinding sideKey) {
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

            // Keybinds are not delivered to open screens, so the side switch
            // must be handled by the screen itself. Comparing against the
            // bound key keeps the Controls entry rebindable.
            ScreenKeyboardEvents.allowKeyPress(screen).register(
                    (keyScreen, key, scancode, modifiers) -> {
                        if (isTextInputFocused(keyScreen)) {
                            return true;
                        }
                        InputUtil.Key bound = KeyBindingHelper.getBoundKeyOf(sideKey);
                        if (bound.getCategory() == InputUtil.Type.KEYSYM
                                && bound.getCode() == key) {
                            return !trySwitchSide();
                        }
                        return true;
                    });

            ScreenMouseEvents.allowMouseClick(screen).register(
                    (clickScreen, mouseX, mouseY, button) -> {
                        if (isTextInputFocused(clickScreen)) {
                            return true;
                        }
                        InputUtil.Key bound = KeyBindingHelper.getBoundKeyOf(sideKey);
                        if (bound.getCategory() == InputUtil.Type.MOUSE
                                && bound.getCode() == button) {
                            return !trySwitchSide();
                        }
                        return true;
                    });
        });
    }

    private static boolean trySwitchSide() {
        long now = System.currentTimeMillis();
        if (now - lastSideSwitch < SIDE_SWITCH_DEBOUNCE_MILLIS) {
            return false;
        }
        lastSideSwitch = now;
        switchSide();
        return true;
    }

    private static boolean isTextInputFocused(Screen screen) {
        return screen.getFocused() instanceof TextFieldWidget;
    }

    private static void render(MinecraftClient client, DrawContext context, Screen screen) {
        if (!(screen instanceof HandledScreen<?> handled)) {
            return;
        }

        ScreenHandler handler = handled.getScreenHandler();
        ItemStack item = handler.getSlot(1).getStack();
        ItemStack catalyst = handler.getSlot(0).getStack();

        List<TextLine> before = new ArrayList<>();
        List<RarityRow> rows = new ArrayList<>();
        List<TextLine> after = new ArrayList<>();

        before.add(new TextLine(
                Text.translatable("panel.adaptive-difficulty.reforge_odds"),
                0xFFFFFFFF, SECTION_GAP));

        if (item.isEmpty()) {
            before.add(new TextLine(
                    Text.translatable("panel.adaptive-difficulty.place_item"),
                    0xFFB0B0B0, 0));
            drawPanel(client, context, screen, before, rows, after);
            return;
        }

        if (!TieredClientReflection.isAvailable()) {
            before.add(new TextLine(
                    Text.translatable("panel.adaptive-difficulty.unavailable"),
                    0xFFB0B0B0, 0));
            drawPanel(client, context, screen, before, rows, after);
            return;
        }

        if (TieredClientReflection.isUnique(item)) {
            before.add(new TextLine(
                    Text.translatable("panel.adaptive-difficulty.locked"),
                    0xFFB0B0B0, SECTION_GAP));
            before.add(new TextLine(
                    Text.translatable("panel.adaptive-difficulty.locked_hint"),
                    0xFFB0B0B0, 0));
            drawPanel(client, context, screen, before, rows, after);
            return;
        }

        List<TieredClientReflection.PoolEntry> pool =
                TieredClientReflection.getAttributePool(item.getItem());
        if (pool.isEmpty()) {
            before.add(new TextLine(
                    Text.translatable("panel.adaptive-difficulty.no_pool"),
                    0xFFB0B0B0, 0));
            drawPanel(client, context, screen, before, rows, after);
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

        before.add(new TextLine(
                Text.translatable("panel.adaptive-difficulty.prior",
                        count, profile.getDisplayMax()),
                0xFFE0E0E0, 0));

        Text catalystText = netheriteIngot
                ? Text.translatable("panel.adaptive-difficulty.catalyst_netherite")
                : Text.translatable("panel.adaptive-difficulty.catalyst_other");
        before.add(new TextLine(catalystText, 0xFFB0B0B0, 0));

        Text floorText = floor < 0
                ? Text.translatable("panel.adaptive-difficulty.no_floor")
                : Text.translatable("panel.adaptive-difficulty.floor",
                        Text.translatable(TieredRarity.byRank(floor).getTranslationKey()));
        before.add(new TextLine(floorText, 0xFFB0B0B0, SECTION_GAP));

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
            before.add(new TextLine(
                    Text.translatable("panel.adaptive-difficulty.no_pool"),
                    0xFFB0B0B0, 0));
            drawPanel(client, context, screen, before, rows, after);
            return;
        }

        for (int rank = 0; rank <= TieredRarity.UNIQUE.getRank(); rank++) {
            double probability = Math.max(0.0, Math.min(1.0, odds[rank]));
            rows.add(new RarityRow(rank, probability));
        }

        Text status = statusLine(profile, count);
        if (status != null) {
            after.add(new TextLine(status, 0xFFD0D0D0, 4));
        }
        after.add(new TextLine(
                Text.translatable("panel.adaptive-difficulty.approximate"),
                0xFF808080, 0));
        after.add(new TextLine(
                Text.translatable("panel.adaptive-difficulty.approximate_hint"),
                0xFF808080, 0));

        drawPanel(client, context, screen, before, rows, after);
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

    private static void drawPanel(MinecraftClient client, DrawContext context, Screen screen,
                                  List<TextLine> before, List<RarityRow> rows,
                                  List<TextLine> after) {
        int innerWidth = PANEL_WIDTH - PADDING * 2;
        int height = PADDING * 2;
        for (TextLine line : before) {
            height += lineHeight(client, line.text(), innerWidth) + line.gapAfter();
        }
        height += rows.size() * ROW;
        for (TextLine line : after) {
            height += lineHeight(client, line.text(), innerWidth) + line.gapAfter();
        }

        int guiLeft = (screen.width - SCREEN_WIDTH) / 2;
        int guiTop = (screen.height - SCREEN_HEIGHT) / 2;
        int left = panelLeft(screen, guiLeft);
        int top = Math.max(2, guiTop);
        if (top + height > screen.height - 2) {
            top = Math.max(2, screen.height - height - 2);
        }

        context.fill(left, top, left + PANEL_WIDTH, top + height, 0xD0101010);
        context.drawBorder(left, top, PANEL_WIDTH, height, 0xFF505050);

        int x = left + PADDING;
        int y = top + PADDING;
        for (TextLine line : before) {
            y = drawWrapped(client, context, line.text(), x, y, innerWidth, line.color());
            y += line.gapAfter();
        }

        for (RarityRow row : rows) {
            drawRarityRow(client, context, left, x, y, innerWidth, row);
            y += ROW;
        }

        for (TextLine line : after) {
            y = drawWrapped(client, context, line.text(), x, y, innerWidth, line.color());
            y += line.gapAfter();
        }
    }

    private static int panelLeft(Screen screen, int guiLeft) {
        int right = guiLeft + SCREEN_WIDTH + 6;
        int left = guiLeft - PANEL_WIDTH - 6;
        int preferred = onRight ? right : left;
        int alternate = onRight ? left : right;

        int result = preferred;
        if (result < 2 || result + PANEL_WIDTH > screen.width - 2) {
            result = alternate;
        }
        if (result < 2) {
            result = 2;
        }
        if (result + PANEL_WIDTH > screen.width - 2) {
            result = Math.max(2, screen.width - PANEL_WIDTH - 2);
        }
        return result;
    }

    private static int drawWrapped(MinecraftClient client, DrawContext context, Text text,
                                   int x, int y, int width, int color) {
        List<OrderedText> lines = client.textRenderer.wrapLines(text, width);
        if (lines.isEmpty()) {
            return y;
        }
        for (OrderedText line : lines) {
            context.drawText(client.textRenderer, line, x, y, color, true);
            y += LINE;
        }
        return y;
    }

    private static int lineHeight(MinecraftClient client, Text text, int width) {
        return Math.max(1, client.textRenderer.wrapLines(text, width).size()) * LINE;
    }

    private static void drawRarityRow(MinecraftClient client, DrawContext context,
                                      int left, int x, int y, int innerWidth,
                                      RarityRow row) {
        int color = rarityColor(row.rank());
        double probability = Math.max(0.0, Math.min(1.0, row.probability()));

        context.drawTextWithShadow(client.textRenderer,
                Text.translatable(TieredRarity.byRank(row.rank()).getTranslationKey()),
                x, y, color);

        String percent = String.format(Locale.ROOT, "%.1f%%", probability * 100.0);
        int percentWidth = client.textRenderer.getWidth(percent);
        context.drawTextWithShadow(client.textRenderer, percent,
                left + PANEL_WIDTH - PADDING - percentWidth, y, 0xFFFFFFFF);

        int barWidth = (int) Math.round(probability * innerWidth);
        if (barWidth > 0) {
            context.fill(x, y + 9, x + barWidth, y + 10, color);
        }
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

    private record TextLine(Text text, int color, int gapAfter) {
    }

    private record RarityRow(int rank, double probability) {
    }
}
