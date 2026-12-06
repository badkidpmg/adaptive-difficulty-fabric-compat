package com.neuromuser.adaptivedifficulty.event;

import net.minecraft.util.Identifier;

/**
 * TierZ rarity ladder. TierZ stores the rarity in the attribute id
 * ({@code tiered:epic_armor_1}) and also exposes a weight; the id is preferred
 * and the weight is only a fallback for custom datapack attributes.
 */
public enum TieredRarity {
    COMMON(0),
    UNCOMMON(1),
    RARE(2),
    EPIC(3),
    LEGENDARY(4),
    UNIQUE(5);

    private final int rank;

    TieredRarity(int rank) {
        this.rank = rank;
    }

    public int getRank() {
        return rank;
    }

    /** Returns the rarity for a rank, clamped to the valid ladder. */
    public static TieredRarity byRank(int rank) {
        TieredRarity[] values = values();
        return values[Math.max(0, Math.min(values.length - 1, rank))];
    }

    /** Translation key used by the client reforge odds panel. */
    public String getTranslationKey() {
        return "rarity.adaptive-difficulty." + name().toLowerCase(java.util.Locale.ROOT);
    }

    public static int rankOf(Identifier id, int weight) {
        if (id != null) {
            String path = id.getPath();
            if (path.startsWith("unique")) {
                return UNIQUE.rank;
            }
            if (path.startsWith("legendary")) {
                return LEGENDARY.rank;
            }
            if (path.startsWith("epic")) {
                return EPIC.rank;
            }
            if (path.startsWith("rare")) {
                return RARE.rank;
            }
            if (path.startsWith("uncommon")) {
                return UNCOMMON.rank;
            }
            if (path.startsWith("common")) {
                return COMMON.rank;
            }
        }

        if (weight <= 0) {
            return COMMON.rank;
        }
        if (weight <= 3) {
            return LEGENDARY.rank;
        }
        if (weight <= 8) {
            return EPIC.rank;
        }
        if (weight <= 15) {
            return RARE.rank;
        }
        if (weight <= 35) {
            return UNCOMMON.rank;
        }
        return COMMON.rank;
    }
}
