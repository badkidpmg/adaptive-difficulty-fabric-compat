package com.neuromuser.adaptivedifficulty.event;

import net.minecraft.item.ItemStack;

/**
 * Thread-local state used to tell the TierZ weight mixin whether the current
 * random attribute roll is a player reforge, a mob gear roll, or something
 * else that should keep TierZ's default weights.
 *
 * <p>The reforge stack is captured by {@code TieredReforgeMixin} for the
 * duration of a single anvil reforge so the attribute mixin can read the
 * item's pity counter and profile without linking against TierZ.</p>
 */
public final class TieredContext {

    private static final ThreadLocal<Boolean> REFORGE = new ThreadLocal<>();
    private static final ThreadLocal<Integer> MIN_RARITY = new ThreadLocal<>();
    private static final ThreadLocal<Float> MOB_BUFF = new ThreadLocal<>();
    private static final ThreadLocal<ItemStack> REFORGE_STACK = new ThreadLocal<>();
    private static final ThreadLocal<Integer> REFORGE_CATALYST_COUNT = new ThreadLocal<>();
    private static final ThreadLocal<Integer> REFORGE_CURRENT_RANK = new ThreadLocal<>();

    private TieredContext() {
    }

    public static void beginReforge(ItemStack stack, int catalystCount, int currentRank) {
        REFORGE_STACK.set(stack);
        REFORGE_CATALYST_COUNT.set(catalystCount);
        REFORGE_CURRENT_RANK.set(currentRank);
    }

    /**
     * Prior successful reforges for the current item, capped by its profile.
     * Old counters (for example a netherite item with 30) are clamped to the
     * profile cap so they are immediately guarantee-ready.
     */
    public static int getReforgePityCount() {
        ItemStack stack = REFORGE_STACK.get();
        if (stack == null) {
            return 0;
        }
        try {
            TieredReforgeProfile profile = TieredReforgeProfile.forItem(stack.getItem());
            return Math.min(profile.getPityCap(), TieredReforgeData.getCount(stack));
        } catch (RuntimeException | LinkageError exception) {
            return 0;
        }
    }

    /** Current rarity rank captured before the reforge, or -1 if unmodified. */
    public static int getReforgeCurrentRank() {
        Integer value = REFORGE_CURRENT_RANK.get();
        return value == null ? -1 : value;
    }

    public static TieredReforgeProfile getReforgeProfile() {
        ItemStack stack = REFORGE_STACK.get();
        if (stack == null) {
            return null;
        }
        try {
            return TieredReforgeProfile.forItem(stack.getItem());
        } catch (RuntimeException | LinkageError exception) {
            return null;
        }
    }

    public static int getReforgeCatalystCount() {
        Integer value = REFORGE_CATALYST_COUNT.get();
        return value == null ? -1 : value;
    }

    public static void clearReforge() {
        REFORGE_STACK.remove();
        REFORGE_CATALYST_COUNT.remove();
        REFORGE_CURRENT_RANK.remove();
    }

    public static void beginAttributeSelection(boolean reforge) {
        REFORGE.set(reforge);
    }

    public static void endAttributeSelection() {
        REFORGE.remove();
    }

    public static boolean isReforge() {
        return Boolean.TRUE.equals(REFORGE.get());
    }

    public static void setMinRarity(int rank) {
        MIN_RARITY.set(rank);
    }

    public static int getMinRarity() {
        Integer value = MIN_RARITY.get();
        return value == null ? -1 : value;
    }

    public static void clearMinRarity() {
        MIN_RARITY.remove();
    }

    public static void setMobBuff(float buff) {
        MOB_BUFF.set(buff);
    }

    public static float getMobBuff() {
        Float value = MOB_BUFF.get();
        return value == null ? 1.0f : value;
    }

    public static void clearMobBuff() {
        MOB_BUFF.remove();
    }
}
