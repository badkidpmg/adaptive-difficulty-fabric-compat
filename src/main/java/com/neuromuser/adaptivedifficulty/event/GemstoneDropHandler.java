package com.neuromuser.adaptivedifficulty.event;

import com.neuromuser.adaptivedifficulty.Difficulty;
import com.neuromuser.adaptivedifficulty.DifficultyHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;

/**
 * Optional Legendary Gemstones integration.
 *
 * <p>Gemstones items are resolved through the vanilla item registry so this class
 * never links against Legendary Gemstones classes. When the mod is absent, the
 * handler exits immediately and no geode logic runs.</p>
 *
 * <p>Only hostile mobs killed by a player are eligible. Environmental deaths,
 * passive mobs, and pet kills are ignored so passive mob farms cannot be used
 * as a geode source.</p>
 */
public final class GemstoneDropHandler {

    private static final String GEMSTONES_MOD_ID = "gemstones";
    private static final Identifier STONE_GEODE_ID = Identifier.of(GEMSTONES_MOD_ID, "stone_geode");
    private static final Identifier DEEPSLATE_GEODE_ID = Identifier.of(GEMSTONES_MOD_ID, "deepslate_geode");

    // Low difficulty (Peaceful/Easy) intentionally has no geode drops.
    private static final float STONE_GEODE_CHANCE_NORMAL = 0.03f;
    private static final float STONE_GEODE_CHANCE_HARD = 0.09f;
    private static final float STONE_GEODE_CHANCE_NIGHTMARE = 0.15f;

    private static final float DEEPSLATE_GEODE_CHANCE_NORMAL_DEEP = 0.02f;
    private static final float DEEPSLATE_GEODE_CHANCE_HARD_DEEP = 0.04f;
    private static final float DEEPSLATE_GEODE_CHANCE_NIGHTMARE = 0.05f;
    private static final float DEEPSLATE_GEODE_CHANCE_NIGHTMARE_DEEP = 0.07f;
    private static final float DEEPSLATE_GEODE_LOOTING_MULTIPLIER = 0.25f;
    private static final float MAX_DEEPSLATE_GEODE_CHANCE = 0.20f;

    // Amethyst shards are the reforge catalyst. A geode also drops a fixed
    // number of shards so combat remains a viable source of them instead of
    // forcing players to farm vanilla amethyst geodes.
    private static final int AMETHYST_SHARDS_NORMAL_STONE = 1;
    private static final int AMETHYST_SHARDS_HARD_STONE = 2;
    private static final int AMETHYST_SHARDS_NIGHTMARE_STONE = 3;
    private static final int AMETHYST_SHARDS_DEEPSLATE_BONUS = 1;

    private static final double DROP_HEIGHT_OFFSET = 0.25;

    private GemstoneDropHandler() {
    }

    public static void onLivingEntityDeath(LivingEntity entity, DamageSource source) {
        if (!FabricLoader.getInstance().isModLoaded(GEMSTONES_MOD_ID)) {
            return;
        }

        if (!(entity instanceof HostileEntity)) {
            return;
        }

        if (!(entity.getWorld() instanceof ServerWorld world)) {
            return;
        }

        if (!(source.getAttacker() instanceof ServerPlayerEntity killer)) {
            return;
        }

        // Difficulty is tracked per player, so the killer's current tier is the
        // adaptive difficulty applied to the encounter.
        Difficulty difficulty = DifficultyHelper.getDifficulty(killer);
        float farmMultiplier = KillRateTracker.getMultiplier(killer);
        float stoneChance = getStoneGeodeChance(difficulty) * farmMultiplier;
        float deepslateChance = getDeepslateGeodeChance(difficulty, entity.getY(), getLootingLevel(killer))
                * farmMultiplier;
        if (stoneChance <= 0.0f && deepslateChance <= 0.0f) {
            return;
        }

        Item stoneGeode = resolveGemstone(STONE_GEODE_ID);
        Item deepslateGeode = resolveGemstone(DEEPSLATE_GEODE_ID);
        if (stoneGeode == null && deepslateGeode == null) {
            return;
        }

        // Deepslate takes precedence when its roll succeeds; otherwise the
        // stone geode roll still has a chance to produce a drop.
        boolean deepslate = false;
        Item drop = null;
        if (deepslateGeode != null
                && deepslateChance > 0.0f
                && world.getRandom().nextFloat() < deepslateChance) {
            drop = deepslateGeode;
            deepslate = true;
        }
        if (drop == null
                && stoneGeode != null
                && stoneChance > 0.0f
                && world.getRandom().nextFloat() < stoneChance) {
            drop = stoneGeode;
        }
        if (drop == null) {
            return;
        }

        spawnDrop(world, entity, drop, 1);
        int shards = getAmethystShardCount(difficulty, deepslate);
        if (shards > 0) {
            spawnDrop(world, entity, Items.AMETHYST_SHARD, shards);
        }
    }

    /**
     * Extra amethyst shards dropped with a geode. Deepslate geodes carry one
     * additional shard because they are the rarer geode.
     */
    private static int getAmethystShardCount(Difficulty difficulty, boolean deepslate) {
        int shards = switch (difficulty) {
            case PEACEFUL, EASY -> 0;
            case NORMAL -> AMETHYST_SHARDS_NORMAL_STONE;
            case HARD -> AMETHYST_SHARDS_HARD_STONE;
            case NIGHTMARE -> AMETHYST_SHARDS_NIGHTMARE_STONE;
        };
        return shards <= 0 ? 0 : shards + (deepslate ? AMETHYST_SHARDS_DEEPSLATE_BONUS : 0);
    }

    private static void spawnDrop(ServerWorld world, LivingEntity entity, Item item, int count) {
        ItemEntity itemEntity = new ItemEntity(
                world,
                entity.getX(),
                entity.getY() + DROP_HEIGHT_OFFSET,
                entity.getZ(),
                new ItemStack(item, count)
        );
        itemEntity.setToDefaultPickupDelay();
        world.spawnEntity(itemEntity);
    }

    /**
     * Stone geodes scale from 3% on Normal to 15% on Nightmare.
     */
    private static float getStoneGeodeChance(Difficulty difficulty) {
        return switch (difficulty) {
            case PEACEFUL, EASY -> 0.0f;
            case NORMAL -> STONE_GEODE_CHANCE_NORMAL;
            case HARD -> STONE_GEODE_CHANCE_HARD;
            case NIGHTMARE -> STONE_GEODE_CHANCE_NIGHTMARE;
        };
    }

    /**
     * Deepslate geodes are available on Nightmare anywhere, or below y = 0 on
     * Normal and above. Looting adds a modest relative bonus per level.
     */
    private static float getDeepslateGeodeChance(Difficulty difficulty, double y, int lootingLevel) {
        boolean deepUnderground = y < 0.0;

        float chance = switch (difficulty) {
            case PEACEFUL, EASY -> 0.0f;
            case NORMAL -> deepUnderground ? DEEPSLATE_GEODE_CHANCE_NORMAL_DEEP : 0.0f;
            case HARD -> deepUnderground ? DEEPSLATE_GEODE_CHANCE_HARD_DEEP : 0.0f;
            case NIGHTMARE -> deepUnderground
                    ? DEEPSLATE_GEODE_CHANCE_NIGHTMARE_DEEP
                    : DEEPSLATE_GEODE_CHANCE_NIGHTMARE;
        };

        if (chance <= 0.0f) {
            return 0.0f;
        }

        float lootingMultiplier = 1.0f + DEEPSLATE_GEODE_LOOTING_MULTIPLIER * Math.max(0, lootingLevel);
        return Math.min(chance * lootingMultiplier, MAX_DEEPSLATE_GEODE_CHANCE);
    }

    private static int getLootingLevel(ServerPlayerEntity player) {
        return player.getServerWorld().getRegistryManager()
                .get(RegistryKeys.ENCHANTMENT)
                .getEntry(Enchantments.LOOTING)
                .map(enchantment -> EnchantmentHelper.getEquipmentLevel(enchantment, player))
                .orElse(0);
    }

    private static Item resolveGemstone(Identifier id) {
        Item item = Registries.ITEM.get(id);
        return item == null || item == Items.AIR ? null : item;
    }
}
