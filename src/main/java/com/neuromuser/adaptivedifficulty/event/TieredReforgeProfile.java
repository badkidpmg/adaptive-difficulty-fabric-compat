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
     * Rare floor and never allows a downgrade; the 16th successful reforge is a
     * guaranteed Unique. The Unique chance follows a power-1.27 ramp that is
     * roughly 0.6x as fast as the old linear 8-success curve, while the hard
     * guarantee still lands on the 16th success. The counter stores prior
     * successes, capped at 15.
     */
    NETHERITE(0.0, 0.0, 0, 0.0, 1.27, 15, 15, 16),

    /**
     * Diamond gear is the main target of the pity system. Unique starts at a
     * small base chance and ramps steeply to a guaranteed Unique on the 100th
     * successful reforge (99 prior successes).
     */
    DIAMOND(0.50, 1.00, 99, 0.005, 5.0, 99, 99, 100),

    /**
     * Everything else. Unique starts lower and ramps more slowly, but shares
     * the 100-success guarantee so every repairable item has an endgame.
     */
    LOW(0.25, 0.50, 99, 0.001, 6.0, 99, 99, 100);

    /** TierZ weights are integers; scale them for sub-point pity granularity. */
    public static final int WEIGHT_SCALE = 10;

    /** Epic/Legendary base-weight multiplier at zero prior successes. */
    public static final double EARLY_JUMP_FACTOR_START = 0.25;
    /** Prior successes over which the early jump suppression returns to normal. */
    public static final int EARLY_JUMP_RAMP = 8;
    /** Downgrade weight multiplier at and after {@link #DOWNGRADE_RAMP}. */
    public static final double DOWNGRADE_FACTOR_MIN = 0.05;
    /** Prior successes over which the downgrade suppression reaches its floor. */
    public static final int DOWNGRADE_RAMP = 40;

    private final double epicPerReroll;
    private final double legendaryPerReroll;
    private final int bonusCap;
    private final double uniqueBase;
    private final double uniqueExponent;
    private final int uniqueGuarantee;
    private final int pityCap;
    private final int displayMax;

    TieredReforgeProfile(double epicPerReroll, double legendaryPerReroll,
                         int bonusCap, double uniqueBase, double uniqueExponent,
                         int uniqueGuarantee, int pityCap, int displayMax) {
        this.epicPerReroll = epicPerReroll;
        this.legendaryPerReroll = legendaryPerReroll;
        this.bonusCap = bonusCap;
        this.uniqueBase = uniqueBase;
        this.uniqueExponent = uniqueExponent;
        this.uniqueGuarantee = uniqueGuarantee;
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
     * Exact Unique share for the next reforge.
     *
     * <p>Netherite follows a power-1.27 ramp over 15 prior successes so the
     * 16th success is guaranteed Unique; its effective pace is about 0.6x the
     * old 8-success curve. Diamond and low tiers start at a small base chance
     * and follow a polynomial ramp to a guaranteed Unique on the 100th
     * successful reforge. The base chance means a fresh item can roll Unique;
     * it is deliberately small so the early game is not flooded with Unique
     * gear.</p>
     */
    public double getUniqueFraction(int reforgeCount) {
        int effectiveCount = Math.max(0, Math.min(pityCap, reforgeCount));
        if (effectiveCount >= uniqueGuarantee) {
            return 1.0;
        }
        double progress = (double) effectiveCount / uniqueGuarantee;
        return Math.min(1.0,
                uniqueBase + (1.0 - uniqueBase) * Math.pow(progress, uniqueExponent));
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

    /**
     * Multiplier for Epic/Legendary weights that are above the item's current
     * rarity. Fresh items therefore cannot jump to Epic or Legendary as
     * easily: the factor starts at {@link #EARLY_JUMP_FACTOR_START} and is
     * fully restored after {@link #EARLY_JUMP_RAMP} prior successes.
     *
     * @param reforgeCount prior successful reforges
     */
    public double getEarlyJumpFactor(int reforgeCount) {
        int effectiveCount = Math.max(0, reforgeCount);
        if (effectiveCount >= EARLY_JUMP_RAMP) {
            return 1.0;
        }
        double progress = (double) effectiveCount / EARLY_JUMP_RAMP;
        return EARLY_JUMP_FACTOR_START
                + (1.0 - EARLY_JUMP_FACTOR_START) * progress;
    }

    /**
     * Multiplier for weights below the item's current rarity. The one-level
     * floor stays in place, but the chance to actually lose a level shrinks
     * quickly as the pity counter grows: it falls linearly from {@code 1.0} to
     * {@link #DOWNGRADE_FACTOR_MIN} over {@link #DOWNGRADE_RAMP} prior
     * successes.
     *
     * @param reforgeCount prior successful reforges
     */
    public double getDowngradeFactor(int reforgeCount) {
        int effectiveCount = Math.max(0, reforgeCount);
        if (effectiveCount >= DOWNGRADE_RAMP) {
            return DOWNGRADE_FACTOR_MIN;
        }
        double progress = (double) effectiveCount / DOWNGRADE_RAMP;
        return Math.max(DOWNGRADE_FACTOR_MIN,
                1.0 - (1.0 - DOWNGRADE_FACTOR_MIN) * progress);
    }

    /** Effective counter cap for this profile. */
    public int getPityCap() {
        return pityCap;
    }

    /** Denominator shown by the tooltip and the odds panel. */
    public int getDisplayMax() {
        return displayMax;
    }

    /** Prior successes at which the next reforge is guaranteed Unique. */
    public int getUniqueGuarantee() {
        return uniqueGuarantee;
    }

    /** Whether Epic/Legendary relative bonuses are used for this profile. */
    public boolean hasRarityBonuses() {
        return epicPerReroll > 0.0 || legendaryPerReroll > 0.0;
    }
}
