package com.neuromuser.adaptivedifficulty.event;

import com.neuromuser.adaptivedifficulty.AdaptiveDifficulty;
import com.neuromuser.adaptivedifficulty.Difficulty;
import com.neuromuser.adaptivedifficulty.DifficultyHelper;
import com.neuromuser.adaptivedifficulty.mixin.MobEntityAccessor;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Optional TierZ integration that gives hostile mobs difficulty-scaled
 * modifiers and raises the drop chance of the modified gear.
 *
 * <p>TierZ's API is accessed reflectively so no TierZ class is linked when the
 * mod is absent. The TierZ mixins that read the thread-local context are gated
 * by {@code AdaptiveMixinPlugin}.</p>
 */
public final class TieredMobGearHandler {

    private static final String TIERED_MOD_ID = "tiered";
    private static final String MODIFIER_UTILS_CLASS = "draylar.tiered.api.ModifierUtils";
    private static final String CONFIG_INIT_CLASS = "draylar.tiered.config.ConfigInit";

    /** Mob must load within this distance of a non-spectator player to be eligible. */
    private static final double PLAYER_RANGE = 128.0;

    // Chance that a mob receives any difficulty-scaled TierZ modifiers.
    private static final float MODIFIER_CHANCE_NORMAL = 0.50f;
    private static final float MODIFIER_CHANCE_HARD = 0.75f;
    private static final float MODIFIER_CHANCE_NIGHTMARE = 1.0f;

    // Maximum number of modified equipment pieces per mob.
    private static final int MAX_PIECES_NORMAL = 1;
    private static final int MAX_PIECES_HARD = 1;
    private static final int MAX_PIECES_NIGHTMARE = 2;

    // Minimum drop chance for a modified piece, if the mob can drop it at all.
    private static final float DROP_CHANCE_NORMAL = 0.10f;
    private static final float DROP_CHANCE_HARD = 0.20f;
    private static final float DROP_CHANCE_NIGHTMARE = 0.30f;

    private static final List<EquipmentSlot> EQUIPMENT_SLOTS = List.of(
            EquipmentSlot.MAINHAND,
            EquipmentSlot.OFFHAND,
            EquipmentSlot.HEAD,
            EquipmentSlot.CHEST,
            EquipmentSlot.LEGS,
            EquipmentSlot.FEET
    );

    private static boolean apiResolved;
    private static boolean apiUnavailable;
    private static boolean runtimeFailureLogged;
    private static Method setItemStackAttributeMethod;
    private static Method getAttributeIdMethod;
    private static Field tieredPendingField;
    private static boolean configFailureLogged;

    private TieredMobGearHandler() {
    }

    public static void onEntityLoad(Entity entity, ServerWorld world) {
        if (!FabricLoader.getInstance().isModLoaded(TIERED_MOD_ID)) {
            return;
        }

        if (!(entity instanceof HostileEntity mob) || !mob.isAlive()) {
            return;
        }

        if (!resolveApi()) {
            return;
        }

        // Re-read the config on every load so toggling TierZ's
        // entityItemModifier option takes effect without a restart. When it is
        // off, TierZ itself does not add mob modifiers, so there is nothing to
        // suppress and nothing to scale.
        if (!refreshEntityItemModifierConfig()) {
            return;
        }

        // Take control of TierZ's built-in 100% mob equipment pass. This makes
        // the difficulty chance below meaningful instead of every mob already
        // carrying a vanilla modifier.
        suppressTieredPending(mob);

        ServerPlayerEntity nearestPlayer = findNearestPlayer(world, mob);
        if (nearestPlayer == null) {
            return;
        }

        Difficulty difficulty = DifficultyHelper.getDifficulty(nearestPlayer);
        float chance = getModifierChance(difficulty);
        if (chance <= 0.0f) {
            return;
        }

        // A mob that already carries a TierZ modifier is left alone, so
        // reloading chunks cannot add more pieces.
        if (hasAnyTieredAttribute(mob)) {
            return;
        }

        List<EquipmentSlot> candidates = collectCandidates(mob);
        if (candidates.isEmpty()) {
            return;
        }

        Random random = new Random(mob.getUuid().getMostSignificantBits()
                ^ mob.getUuid().getLeastSignificantBits());
        if (random.nextFloat() >= chance) {
            return;
        }

        Collections.shuffle(candidates, random);
        int maxPieces = getMaxPieces(difficulty);
        float rarityBuff = difficulty.getTieredzRarityBuff();
        float dropChance = getDropChance(difficulty);

        int applied = 0;
        for (EquipmentSlot slot : candidates) {
            if (applied >= maxPieces) {
                break;
            }

            ItemStack stack = mob.getEquippedStack(slot);
            if (applyTier(stack, rarityBuff)) {
                applied++;
                raiseDropChance(mob, slot, dropChance);
            }
        }
    }

    private static ServerPlayerEntity findNearestPlayer(ServerWorld world, HostileEntity mob) {
        ServerPlayerEntity nearest = null;
        double nearestDistanceSq = PLAYER_RANGE * PLAYER_RANGE;

        for (ServerPlayerEntity player : world.getPlayers()) {
            if (player.isSpectator() || !player.isAlive()) {
                continue;
            }

            double distanceSq = player.squaredDistanceTo(mob);
            if (distanceSq <= nearestDistanceSq) {
                nearestDistanceSq = distanceSq;
                nearest = player;
            }
        }

        return nearest;
    }

    private static List<EquipmentSlot> collectCandidates(MobEntity mob) {
        List<EquipmentSlot> candidates = new ArrayList<>();
        for (EquipmentSlot slot : EQUIPMENT_SLOTS) {
            if (!mob.getEquippedStack(slot).isEmpty()) {
                candidates.add(slot);
            }
        }
        return candidates;
    }

    private static boolean hasAnyTieredAttribute(MobEntity mob) {
        for (EquipmentSlot slot : EQUIPMENT_SLOTS) {
            if (hasTieredAttribute(mob.getEquippedStack(slot))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasTieredAttribute(ItemStack stack) {
        if (stack == null || stack.isEmpty() || getAttributeIdMethod == null) {
            return false;
        }

        try {
            return getAttributeIdMethod.invoke(null, stack) != null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            // Fail closed: treating an unreadable stack as already modified
            // prevents adding duplicate modifiers on reload.
            logApiFailure("inspect existing TierZ modifiers", exception);
            return true;
        }
    }

    private static boolean applyTier(ItemStack stack, float rarityBuff) {
        if (stack.isEmpty() || hasTieredAttribute(stack)) {
            return false;
        }

        try {
            TieredContext.setMobBuff(rarityBuff);
            setItemStackAttributeMethod.invoke(null, null, stack, false);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            logApiFailure("apply a TierZ modifier to mob gear", exception);
            return false;
        } finally {
            TieredContext.clearMobBuff();
        }

        return hasTieredAttribute(stack);
    }

    private static void raiseDropChance(MobEntity mob, EquipmentSlot slot, float chance) {
        try {
            float current = ((MobEntityAccessor) mob).invokeGetDropChance(slot);
            if (current <= 0.0f || current >= chance) {
                return;
            }
            mob.setEquipmentDropChance(slot, chance);
        } catch (RuntimeException | LinkageError exception) {
            logApiFailure("raise mob equipment drop chance", exception);
        }
    }

    private static void suppressTieredPending(HostileEntity mob) {
        if (tieredPendingField == null) {
            return;
        }

        try {
            tieredPendingField.setBoolean(mob, false);
        } catch (IllegalAccessException | RuntimeException | LinkageError exception) {
            logApiFailure("clear TierZ's pending mob equipment pass", exception);
        }
    }

    private static float getModifierChance(Difficulty difficulty) {
        return switch (difficulty) {
            case PEACEFUL, EASY -> 0.0f;
            case NORMAL -> MODIFIER_CHANCE_NORMAL;
            case HARD -> MODIFIER_CHANCE_HARD;
            case NIGHTMARE -> MODIFIER_CHANCE_NIGHTMARE;
        };
    }

    private static int getMaxPieces(Difficulty difficulty) {
        return switch (difficulty) {
            case PEACEFUL, EASY -> 0;
            case NORMAL -> MAX_PIECES_NORMAL;
            case HARD -> MAX_PIECES_HARD;
            case NIGHTMARE -> MAX_PIECES_NIGHTMARE;
        };
    }

    private static float getDropChance(Difficulty difficulty) {
        return switch (difficulty) {
            case PEACEFUL, EASY -> 0.0f;
            case NORMAL -> DROP_CHANCE_NORMAL;
            case HARD -> DROP_CHANCE_HARD;
            case NIGHTMARE -> DROP_CHANCE_NIGHTMARE;
        };
    }

    private static boolean resolveApi() {
        if (apiResolved) {
            return !apiUnavailable;
        }
        apiResolved = true;

        try {
            Class<?> modifierUtils = Class.forName(MODIFIER_UTILS_CLASS);
            setItemStackAttributeMethod = modifierUtils.getMethod(
                    "setItemStackAttribute", PlayerEntity.class, ItemStack.class, boolean.class);
            getAttributeIdMethod = modifierUtils.getMethod("getAttributeId", ItemStack.class);
        } catch (ClassNotFoundException | NoSuchMethodException
                 | LinkageError | RuntimeException exception) {
            apiUnavailable = true;
            AdaptiveDifficulty.LOGGER.warn(
                    "TierZ 1.3.9+ mob equipment API not found - difficulty-scaled mob gear disabled",
                    exception);
            return false;
        }

        // TierZ 1.3.9 delays the mob equipment pass to the first tick via
        // this mixin-added field. Clearing it gives this handler control.
        // The field is @Unique, so Mixin renames it at load time; find it
        // by the original name fragment instead of guessing the prefix.
        try {
            tieredPendingField = findTieredPendingField();
        } catch (RuntimeException | LinkageError exception) {
            tieredPendingField = null;
            AdaptiveDifficulty.LOGGER.warn(
                    "TierZ's pending mob equipment field could not be inspected - "
                            + "its built-in mob pass cannot be suppressed",
                    exception);
        }
        if (tieredPendingField == null) {
            AdaptiveDifficulty.LOGGER.warn(
                    "TierZ's pending mob equipment field was not found - its built-in "
                            + "mob pass cannot be suppressed; difficulty gear will still apply");
        }

        return true;
    }

    private static Field findTieredPendingField() {
        for (Field field : MobEntity.class.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers())
                    && field.getType() == boolean.class
                    && field.getName().contains("tieredPending")) {
                field.setAccessible(true);
                return field;
            }
        }
        return null;
    }

    private static boolean refreshEntityItemModifierConfig() {
        try {
            Class<?> configInit = Class.forName(CONFIG_INIT_CLASS);
            Field configField = configInit.getField("CONFIG");
            Object config = configField.get(null);
            if (config == null) {
                return true;
            }
            Field enabledField = config.getClass().getField("entityItemModifier");
            return enabledField.getBoolean(config);
        } catch (ClassNotFoundException | NoSuchFieldException | IllegalAccessException
                 | LinkageError | RuntimeException exception) {
            if (!configFailureLogged) {
                configFailureLogged = true;
                AdaptiveDifficulty.LOGGER.warn(
                        "TierZ config could not be read - assuming entityItemModifier is enabled",
                        exception);
            }
            return true;
        }
    }

    private static void logApiFailure(String action, Throwable throwable) {
        if (runtimeFailureLogged) {
            return;
        }
        runtimeFailureLogged = true;
        AdaptiveDifficulty.LOGGER.warn(
                "TierZ integration could not {}; skipping (further failures will not be logged)",
                action, throwable);
    }
}
