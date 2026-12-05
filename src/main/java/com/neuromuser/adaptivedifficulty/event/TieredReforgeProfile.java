package com.neuromuser.adaptivedifficulty.event;

import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

/**
 * Pity curves for player anvil/reforge rolls.
 *
 * <p>TierZ stores reforge weights as integers. The pity path scales the whole
 * weight list by {@link #WEIGHT_SCALE} so fractions such as {@code +0.25} per
 * reroll can be represented without rounding every roll up to a full weight
 * point.</p>
 *
 * <p>Profiles are chosen from the reforged item's registry id: netherite gear,
 * diamond gear, and everything else (iron and below, bows, tridents, etc.).</p>
 */
public enum TieredReforgeProfile {

    /** Netherite floor stays Epic + no downgrade; pity is deliberately mild. */
    NETHERITE(0.0, 0.10, 0.10, 50),

    /** Diamond gear is the main target of the pity system. */
    DIAMOND(0.50, 1.00, 0.25, 35),

    /** Everything else, kept for consistency at a gentler rate. */
    LOW(0.25, 0.50, 0.10, 45);

    /** TierZ weights are integers; scale them for sub-point pity granularity. */
    public static final int WEIGHT_SCALE = 10;

    private final double epicPerReroll;
    private final double legendaryPerReroll;
    private final double uniquePerReroll;
    private final int uniqueStart;

    TieredReforgeProfile(double epicPerReroll, double legendaryPerReroll,
                         double uniquePerReroll, int uniqueStart) {
        this.epicPerReroll = epicPerReroll;
        this.legendaryPerReroll = legendaryPerReroll;
        this.uniquePerReroll = uniquePerReroll;
        this.uniqueStart = uniqueStart;
    }

    /**
     * Classifies the item being reforged. Only vanilla netherite_* and
     * diamond_* item ids are special-cased; modded gear falls back to LOW.
     */
    public static TieredReforgeProfile forItem(Item item) {
        if (item == null) {
            return LOW;
        }

        Identifier id = Registries.ITEM.getId(item);
        String path = id == null ? "" : id.getPath();
        if (path.startsWith("netherite_")) {
            return NETHERITE;
        }
        if (path.startsWith("diamond_")) {
            return DIAMOND;
        }
        return LOW;
    }

    /**
     * Extra weight for one attribute of the given rarity, already multiplied
     * by {@link #WEIGHT_SCALE}. The unique bonus only starts after
     * {@link #getUniqueStart()} rerolls.
     */
    public int getScaledBonus(int rarityRank, int reforgeCount) {
        int effectiveCount = Math.max(0, Math.min(TieredReforgeData.MAX_PITY_COUNT, reforgeCount));
        double perReroll;

        if (rarityRank == TieredRarity.EPIC.getRank()) {
            perReroll = epicPerReroll;
        } else if (rarityRank == TieredRarity.LEGENDARY.getRank()) {
            perReroll = legendaryPerReroll;
        } else if (rarityRank == TieredRarity.UNIQUE.getRank()) {
            perReroll = uniquePerReroll;
            effectiveCount = Math.max(0, effectiveCount - uniqueStart);
        } else {
            return 0;
        }

        if (perReroll <= 0.0 || effectiveCount <= 0) {
            return 0;
        }
        return (int) Math.round(perReroll * effectiveCount * WEIGHT_SCALE);
    }

    public int getUniqueStart() {
        return uniqueStart;
    }
}
