package com.neuromuser.adaptivedifficulty.event;

/**
 * Thread-local state used to tell the TierZ weight mixin whether the current
 * random attribute roll is a player reforge, a mob gear roll, or something
 * else that should keep TierZ's default weights.
 */
public final class TieredContext {

    private static final ThreadLocal<Boolean> REFORGE = new ThreadLocal<>();
    private static final ThreadLocal<Integer> MIN_RARITY = new ThreadLocal<>();
    private static final ThreadLocal<Float> MOB_BUFF = new ThreadLocal<>();

    private TieredContext() {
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
