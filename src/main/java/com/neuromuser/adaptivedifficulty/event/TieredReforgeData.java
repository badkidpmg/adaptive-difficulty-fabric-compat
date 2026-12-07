package com.neuromuser.adaptivedifficulty.event;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.ItemStack;

/**
 * Per-item reforge pity counter. The counter lives in the item's
 * {@code minecraft:custom_data} component so it survives closing the anvil,
 * chunk unloads and item transfers.
 *
 * <p>This storage cap only bounds the custom-data value. The active curve cap
 * comes from {@link TieredReforgeProfile#getPityCap()}: netherite stores at
 * most 15 prior successes (the 16th is guaranteed Unique), while diamond and
 * low-tier gear store at most 99 prior successes (the 100th is guaranteed
 * Unique). Counts above a profile cap are clamped at read time, so legacy
 * netherite counts of 15 or more (including the old 30) are immediately
 * guarantee-ready. A legacy count of 7 is now an ordinary 7/16 count because
 * the guarantee itself moved to the 16th success.</p>
 */
public final class TieredReforgeData {

    /** Custom-data key used by the tooltip and by {@code /data get}. */
    public static final String COUNT_KEY = "adaptive_difficulty_reforge_count";

    /** Maximum value the custom-data field can store. */
    public static final int MAX_PITY_COUNT = 100;

    private TieredReforgeData() {
    }

    /**
     * Returns the item's pity counter, clamped to {@code 0..MAX_PITY_COUNT}.
     * Missing or malformed custom data is treated as zero.
     */
    public static int getCount(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }

        NbtComponent customData = stack.get(DataComponentTypes.CUSTOM_DATA);
        if (customData == null) {
            return 0;
        }

        int count = customData.copyNbt().getInt(COUNT_KEY);
        return Math.max(0, Math.min(MAX_PITY_COUNT, count));
    }

    /**
     * Writes the pity counter. A value of zero removes the key so a plain item
     * and a reset item look the same in {@code /data get}.
     */
    public static void setCount(ItemStack stack, int count) {
        if (stack == null || stack.isEmpty()) {
            return;
        }

        int clamped = Math.max(0, Math.min(MAX_PITY_COUNT, count));
        NbtComponent.set(DataComponentTypes.CUSTOM_DATA, stack, nbt -> {
            if (clamped <= 0) {
                nbt.remove(COUNT_KEY);
            } else {
                nbt.putInt(COUNT_KEY, clamped);
            }
        });
    }
}
