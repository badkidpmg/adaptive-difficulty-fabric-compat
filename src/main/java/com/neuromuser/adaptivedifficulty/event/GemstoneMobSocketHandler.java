package com.neuromuser.adaptivedifficulty.event;

import com.neuromuser.adaptivedifficulty.AdaptiveDifficulty;
import com.neuromuser.adaptivedifficulty.Difficulty;
import com.neuromuser.adaptivedifficulty.DifficultyHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.PatrolEntity;
import net.minecraft.entity.mob.WitherSkeletonEntity;
import net.minecraft.entity.raid.RaiderEntity;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.BowItem;
import net.minecraft.item.CrossbowItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.SwordItem;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Optional Legendary Gemstones integration that sockets gems into the gear of
 * hostile mobs when they load near a player.
 *
 * <p>The Gemstones API is accessed reflectively so no Gemstones class is linked
 * when the mod is absent. Every entry point checks {@code isModLoaded} first.</p>
 *
 * <p>Only attribute-based gemstones are used. Event/on-hit gems in Legendary
 * Gemstones require a {@code ServerPlayerEntity} and would do nothing on a mob,
 * and axes/tridents are not part of Gemstones' combat categories.</p>
 */
public final class GemstoneMobSocketHandler {

    private static final String GEMSTONES_MOD_ID = "gemstones";
    private static final String SLOT_HELPER_CLASS =
            "name.modid.core.api.modifiers.helpers.GemstoneSlotHelper";

    /** Mob must load within this distance of a non-spectator player to be eligible. */
    private static final double PLAYER_RANGE = 128.0;

    // Socket chance by difficulty. Peaceful/Easy intentionally stay at zero.
    private static final float SOCKET_CHANCE_NORMAL = 0.05f;
    private static final float SOCKET_CHANCE_HARD = 0.10f;
    private static final float SOCKET_CHANCE_NIGHTMARE = 0.15f;

    // Chance that the second socketed item is used at Nightmare difficulty.
    private static final float NIGHTMARE_SECOND_ITEM_CHANCE = 0.25f;
    private static final float NIGHTMARE_ELITE_SECOND_ITEM_CHANCE = 0.40f;

    /** A mob never gets more than this many socketed items, regardless of gear. */
    private static final int MAX_SOCKETED_ITEMS = 2;

    // Quality weights. Legendary Gemstones has no POLISHED tier; its legacy
    // "*_gemstone_polished" item ids are aliases for REFINED.
    private static final float HARD_REFINED_CHANCE = 0.35f;
    private static final float NIGHTMARE_FLAWLESS_CHANCE = 0.40f;
    private static final float NIGHTMARE_ELITE_RADIANT_CHANCE = 0.15f;

    /**
     * Mob-useful gems per gear category. Every entry maps to
     * {@code <type>_gemstone_<quality>} in the Gemstones item registry.
     */
    private static final String[] SWORD_GEMS = {"opal"};
    private static final String[] RANGED_GEMS = {"pyrite", "zircon", "opal"};
    private static final String[] ARMOR_GEMS = {"ruby", "topaz", "pyrite", "celestine", "opal"};

    /** Socket states that do not represent a real gem. */
    private static final Set<String> EMPTY_SOCKET_STATES = Set.of("EMPTY", "LOCKED", "UNDEFINED");

    private static final List<EquipmentSlot> ARMOR_SLOTS = List.of(
            EquipmentSlot.HEAD,
            EquipmentSlot.CHEST,
            EquipmentSlot.LEGS,
            EquipmentSlot.FEET
    );

    private static final List<EquipmentSlot> ALL_EQUIPMENT_SLOTS = List.of(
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
    private static Method getGemstonesMethod;
    private static Method getFirstEmptySlotIndexMethod;
    private static Method setGemstoneByIndexMethod;
    private static Method gemstoneTypeAccessor;

    private GemstoneMobSocketHandler() {
    }

    public static void onEntityLoad(Entity entity, ServerWorld world) {
        if (!FabricLoader.getInstance().isModLoaded(GEMSTONES_MOD_ID)) {
            return;
        }

        if (!(entity instanceof HostileEntity mob) || !mob.isAlive()) {
            return;
        }

        ServerPlayerEntity nearestPlayer = findNearestPlayer(world, mob);
        if (nearestPlayer == null) {
            return;
        }

        Difficulty difficulty = DifficultyHelper.getDifficulty(nearestPlayer);
        float baseChance = getBaseChance(difficulty);
        if (baseChance <= 0.0f) {
            return;
        }

        float chance = baseChance * KillRateTracker.getMultiplier(nearestPlayer);
        Random random = new Random(mob.getUuid().getMostSignificantBits()
                ^ mob.getUuid().getLeastSignificantBits());
        if (random.nextFloat() >= chance) {
            return;
        }

        if (!resolveApi()) {
            return;
        }

        // A mob that already carries a gem (for example a player-dropped sword it
        // picked up) is left alone, so reloading chunks cannot stack gems.
        if (hasAnySocketedGem(mob)) {
            return;
        }

        List<SocketTarget> targets = collectTargets(mob, random);
        if (targets.isEmpty()) {
            return;
        }

        boolean elite = isElite(mob);
        int socketCount = Math.min(getSocketCount(random, difficulty, elite), targets.size());
        Set<String> usedGemTypes = new HashSet<>();
        boolean radiantUsed = false;

        for (int i = 0; i < socketCount; i++) {
            SocketTarget target = targets.get(i);
            String gemType = pickGemType(target.gemPool(), usedGemTypes, random);
            if (gemType == null) {
                continue;
            }

            GemQuality quality = pickQuality(difficulty, elite, radiantUsed, random);
            if (quality == GemQuality.RADIANT) {
                radiantUsed = true;
            }

            if (applyGem(target.stack(), gemType, quality)) {
                usedGemTypes.add(gemType);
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

    private static List<SocketTarget> collectTargets(HostileEntity mob, Random random) {
        List<SocketTarget> targets = new ArrayList<>();

        // The mainhand goes first when it is a weapon Gemstones treats as combat gear.
        ItemStack mainHand = mob.getEquippedStack(EquipmentSlot.MAINHAND);
        String[] weaponPool = getWeaponPool(mainHand);
        if (weaponPool != null) {
            targets.add(new SocketTarget(mainHand, weaponPool));
        }

        List<EquipmentSlot> armorSlots = new ArrayList<>(ARMOR_SLOTS);
        Collections.shuffle(armorSlots, random);
        for (EquipmentSlot slot : armorSlots) {
            ItemStack stack = mob.getEquippedStack(slot);
            if (stack.getItem() instanceof ArmorItem) {
                targets.add(new SocketTarget(stack, ARMOR_GEMS));
            }
        }

        return targets;
    }

    private static String[] getWeaponPool(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }

        if (stack.getItem() instanceof SwordItem) {
            return SWORD_GEMS;
        }

        if (stack.getItem() instanceof BowItem || stack.getItem() instanceof CrossbowItem) {
            return RANGED_GEMS;
        }

        // Axes are Gemstones' TOOLS category and tridents have no category, so
        // neither gets gems in this integration.
        return null;
    }

    private static boolean hasAnySocketedGem(LivingEntity mob) {
        for (EquipmentSlot slot : ALL_EQUIPMENT_SLOTS) {
            if (hasGem(mob.getEquippedStack(slot))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasGem(ItemStack stack) {
        if (stack == null || stack.isEmpty() || getGemstonesMethod == null) {
            return false;
        }

        try {
            Object[] gems = (Object[]) getGemstonesMethod.invoke(null, stack);
            if (gems == null || gems.length == 0) {
                return false;
            }

            if (gemstoneTypeAccessor == null) {
                gemstoneTypeAccessor = gems.getClass().getComponentType().getMethod("gemstoneType");
            }

            for (Object gem : gems) {
                if (gem == null) {
                    continue;
                }

                Object gemstoneType = gemstoneTypeAccessor.invoke(gem);
                if (!isEmptySocketState(gemstoneType)) {
                    return true;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException exception) {
            // Failing open here could stack gems on reload, so treat an
            // unreadable socket as already filled.
            logApiFailure("inspect existing sockets", exception);
            return true;
        }

        return false;
    }

    private static boolean isEmptySocketState(Object gemstoneType) {
        if (gemstoneType == null) {
            return true;
        }
        String name = gemstoneType instanceof Enum<?> value
                ? value.name()
                : gemstoneType.toString();
        return EMPTY_SOCKET_STATES.contains(name);
    }

    private static int getSocketCount(Random random, Difficulty difficulty, boolean elite) {
        if (difficulty != Difficulty.NIGHTMARE) {
            return 1;
        }

        float secondItemChance = elite
                ? NIGHTMARE_ELITE_SECOND_ITEM_CHANCE
                : NIGHTMARE_SECOND_ITEM_CHANCE;
        return random.nextFloat() < secondItemChance ? MAX_SOCKETED_ITEMS : 1;
    }

    private static String pickGemType(String[] pool, Set<String> usedTypes, Random random) {
        List<String> available = new ArrayList<>(pool.length);
        for (String gemType : pool) {
            if (!usedTypes.contains(gemType)) {
                available.add(gemType);
            }
        }

        if (available.isEmpty()) {
            return null;
        }

        return available.get(random.nextInt(available.size()));
    }

    private static GemQuality pickQuality(Difficulty difficulty, boolean elite,
                                          boolean radiantUsed, Random random) {
        return switch (difficulty) {
            case PEACEFUL, EASY -> GemQuality.CRUDE;
            case NORMAL -> GemQuality.CRUDE;
            case HARD -> random.nextFloat() < HARD_REFINED_CHANCE
                    ? GemQuality.REFINED
                    : GemQuality.CRUDE;
            case NIGHTMARE -> {
                if (elite) {
                    if (!radiantUsed && random.nextFloat() < NIGHTMARE_ELITE_RADIANT_CHANCE) {
                        yield GemQuality.RADIANT;
                    }
                    yield GemQuality.FLAWLESS;
                }

                yield random.nextFloat() < NIGHTMARE_FLAWLESS_CHANCE
                        ? GemQuality.FLAWLESS
                        : GemQuality.REFINED;
            }
        };
    }

    private static float getBaseChance(Difficulty difficulty) {
        return switch (difficulty) {
            case PEACEFUL, EASY -> 0.0f;
            case NORMAL -> SOCKET_CHANCE_NORMAL;
            case HARD -> SOCKET_CHANCE_HARD;
            case NIGHTMARE -> SOCKET_CHANCE_NIGHTMARE;
        };
    }

    private static boolean isElite(HostileEntity mob) {
        if (mob instanceof RaiderEntity raider && raider.isCaptain()) {
            return true;
        }

        if (mob instanceof PatrolEntity patrol && patrol.isPatrolLeader()) {
            return true;
        }

        return mob instanceof WitherSkeletonEntity;
    }

    private static boolean applyGem(ItemStack stack, String gemType, GemQuality quality) {
        Item gemItem = resolveGemItem(gemType, quality);
        if (gemItem == null) {
            return false;
        }

        try {
            Integer slotIndex = (Integer) getFirstEmptySlotIndexMethod.invoke(null, stack);
            if (slotIndex == null) {
                return false;
            }

            setGemstoneByIndexMethod.invoke(null, stack, slotIndex, gemItem);
            return true;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            logApiFailure("socket a gemstone", exception);
            return false;
        }
    }

    private static Item resolveGemItem(String gemType, GemQuality quality) {
        String path = gemType + "_gemstone_" + quality.getPath();
        Item item = Registries.ITEM.get(Identifier.of(GEMSTONES_MOD_ID, path));
        return item == null || item == Items.AIR ? null : item;
    }

    private static boolean resolveApi() {
        if (apiResolved) {
            return !apiUnavailable;
        }
        apiResolved = true;

        try {
            Class<?> slotHelper = Class.forName(SLOT_HELPER_CLASS);
            getGemstonesMethod = slotHelper.getMethod("getGemstones", ItemStack.class);
            getFirstEmptySlotIndexMethod = slotHelper.getMethod("getFirstEmptySlotIndex", ItemStack.class);
            setGemstoneByIndexMethod = findSetGemstoneMethod(slotHelper);

            if (setGemstoneByIndexMethod == null) {
                apiUnavailable = true;
                AdaptiveDifficulty.LOGGER.warn(
                        "Legendary Gemstones socket API not found - mob gemstone socketing disabled");
            }
        } catch (ClassNotFoundException | NoSuchMethodException | LinkageError exception) {
            apiUnavailable = true;
            AdaptiveDifficulty.LOGGER.warn(
                    "Legendary Gemstones socket API not found - mob gemstone socketing disabled", exception);
        }

        return !apiUnavailable;
    }

    private static Method findSetGemstoneMethod(Class<?> slotHelper) {
        for (Method method : slotHelper.getMethods()) {
            if (!method.getName().equals("setGemstoneByIndex") || method.getParameterCount() != 3) {
                continue;
            }

            Class<?>[] parameterTypes = method.getParameterTypes();
            if (parameterTypes[0] == ItemStack.class && parameterTypes[1] == int.class) {
                return method;
            }
        }

        return null;
    }

    private static void logApiFailure(String action, Throwable throwable) {
        if (runtimeFailureLogged) {
            return;
        }
        runtimeFailureLogged = true;
        AdaptiveDifficulty.LOGGER.warn(
                "Legendary Gemstones integration could not {}; skipping (further failures will not be logged)",
                action, throwable);
    }

    private record SocketTarget(ItemStack stack, String[] gemPool) {
    }

    private enum GemQuality {
        CRUDE("crude"),
        REFINED("refined"),
        FLAWLESS("flawless"),
        RADIANT("radiant");

        private final String path;

        GemQuality(String path) {
            this.path = path;
        }

        public String getPath() {
            return path;
        }
    }
}
