package com.neuromuser.adaptivedifficulty.event;

import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

/**
 * Pity curves and rarity floors for player anvil/reforge rolls.
 *
 * <p>TierZ stores reforge weights as integers. The pity path scales the whole
 * weight list by {@link #WEIGHT_SCALE} so fractions such as {@code +0.25} per
 * reroll can be represented without rounding every roll up to a full weight
 * point. Unique is handled separately: it is an exact share of the final
 * total, not another relative weight, so the one-level floor cannot amplify it.</p>
 *
 * <p>Profiles are chosen from the reforged item's registry id: netherite gear,
 * diamond gear, and everything else (iron and below, bows, tridents, etc.).</p>
 */
public enum TieredReforgeProfile {

    /**
     * Netherite gear has no relative rarity bonuses. A netherite ingot gives a
     * Rare floor and never allows a downgrade; the 8th successful reforge is a
     * guaranteed Unique. The counter stores prior successes, capped at 7.
     */
    NETHERITE(0.0, 0.0, 0, 0, 0.0, 0.0, 7, 8),

    /** Diamond gear is the main target of the pity system. */
    DIAMOND(0.50, 1.00, TieredReforgeData.MAX_PITY_COUNT, 35, 0.0012, 0.035,
            TieredReforgeData.MAX_PITY_COUNT, TieredReforgeData.MAX_PITY_COUNT),

    /** Everything else, kept for consistency at a gentler rate. */
    LOW(0.25, 0.50, TieredReforgeData.MAX_PITY_COUNT, 45, 0.00065, 0.0125,
            TieredReforgeData.MAX_PITY_COUNT, TieredReforgeData.MAX_PITY_COUNT);

    /** TierZ weights are integers; scale them for sub-point pity granularity. */
    public static final int WEIGHT_SCALE = 10;

    private final double epicPerReroll;
    private final double legendaryPerReroll;
    private final int bonusCap;
    private final int uniqueStart;
    private final double uniquePerReroll;
    private final double uniqueCap;
    private final int pityCap;
    private final int displayMax;

    TieredReforgeProfile(double epicPerReroll, double legendaryPerReroll,
                         int bonusCap, int uniqueStart, double uniquePerReroll,
                         double uniqueCap, int pityCap, int displayMax) {
        this.epicPerReroll = epicPerReroll;
        this.legendaryPerReroll = legendaryPerReroll;
        this.bonusCap = bonusCap;
        this.uniqueStart = uniqueStart;
        this.uniquePerReroll = uniquePerReroll;
        this.uniqueCap = uniqueCap;
        this.pityCap = pityCap;
        this.displayMax = displayMax;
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
     * by {@link #WEIGHT_SCALE}. Unique is intentionally not handled here: it
     * is applied as an exact final-sort share by
     * {@link TieredReforgeMath#applyAbsoluteUniquePreservingTotal}.
     */
    public int getScaledBonus(int rarityRank, int reforgeCount) {
        if (!hasRarityBonuses()) {
            return 0;
        }

        int effectiveCount = Math.max(0, Math.min(bonusCap, reforgeCount));
        double perReroll;

        if (rarityRank == TieredRarity.EPIC.getRank()) {
            perReroll = epicPerReroll;
        } else if (rarityRank == TieredRarity.LEGENDARY.getRank()) {
            perReroll = legendaryPerReroll;
        } else {
            return 0;
        }

        if (perReroll <= 0.0 || effectiveCount <= 0) {
            return 0;
        }
        return (int) Math.round(perReroll * effectiveCount * WEIGHT_SCALE);
    }

    /**
     * Exact Unique share for the next reforge. For netherite this is the
     * linear 8-reforge guarantee ({@code 0/7 ... 7/7}). For diamond and low
     * tiers the curve starts after {@link #getUniqueStart()} successes and is
     * capped so the floor cannot turn every item into a Unique generator.
     */
    public double getUniqueFraction(int reforgeCount) {
        int effectiveCount = Math.max(0, Math.min(pityCap, reforgeCount));
        if (this == NETHERITE) {
            return effectiveCount / 7.0;
        }
        if (effectiveCount < uniqueStart) {
            return 0.0;
        }
        return Math.min(uniqueCap, uniquePerReroll * (effectiveCount - uniqueStart));
    }

    /**
     * First-sort floor for this item. Netherite only gets its strict Rare floor
     * with a netherite ingot; other catalysts leave it unfloored. Diamond and
     * low tiers always have the one-level floor.
     *
     * <p>The netherite-ingot branch for diamond/low gear is retained for
     * completeness but is not reachable through TierZ's standard reforge
     * screen: {@code isReforgeReady} accepts only the item's repair material
     * (or a datapack base item). Do not advertise or test it as a supported
     * catalyst path.</p>
     *
     * @param currentRank current rarity rank, or -1 for an unmodified item
     * @param netheriteIngot whether slot 0 holds a netherite ingot
     * @return floor rank, or -1 for no floor
     */
    public int getFloorRank(int currentRank, boolean netheriteIngot) {
        if (this == NETHERITE) {
            return netheriteIngot
                    ? Math.max(TieredRarity.RARE.getRank(), currentRank)
                    : -1;
        }

        int floor = currentRank < 0
                ? TieredRarity.COMMON.getRank()
                : Math.max(TieredRarity.COMMON.getRank(), currentRank - 1);
        if (netheriteIngot) {
            floor = Math.max(floor, TieredRarity.RARE.getRank());
        }
        return floor;
    }

    /** Effective counter cap for this profile. */
    public int getPityCap() {
        return pityCap;
    }

    /** Denominator shown by the tooltip and the odds panel. */
    public int getDisplayMax() {
        return displayMax;
    }

    /** Unique threshold for the diamond/low curves (0 for netherite). */
    public int getUniqueStart() {
        return uniqueStart;
    }

    /** Whether Epic/Legendary relative bonuses are used for this profile. */
    public boolean hasRarityBonuses() {
        return epicPerReroll > 0.0 || legendaryPerReroll > 0.0;
    }
}
