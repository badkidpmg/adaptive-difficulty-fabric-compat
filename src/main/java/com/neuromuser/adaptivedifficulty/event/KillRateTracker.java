package com.neuromuser.adaptivedifficulty.event;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Tracks hostile kills made while a player stays in one place, so stationary
 * farms can be dampened without punishing normal moving combat.
 *
 * <p>A multiplier below 1.0 requires both:</p>
 * <ul>
 *   <li>more than {@link #FREE_KILLS} direct hostile player kills in the last
 *       {@link #WINDOW_MILLIS} milliseconds; and</li>
 *   <li>every counted kill was made within {@link #STATIONARY_RADIUS} blocks
 *       (horizontal) of the player's current position.</li>
 * </ul>
 *
 * <p>Walking away from the kill spot immediately restores the multiplier to
 * 1.0, including the first kill at the new location. Fully automated kills
 * (fall, lava, entity cramming, pets) do not count; they also cannot drop
 * geodes because the geode handler requires a direct player kill.</p>
 *
 * <p>The state is intentionally in-memory: it only needs to cover the last
 * minute of play and is cleared when the server stops. All calls happen on the
 * server thread.</p>
 */
public final class KillRateTracker {

    /** Sliding window used to count recent hostile kills. */
    private static final long WINDOW_MILLIS = 60_000L;
    /** Kills inside the window that are not penalized. */
    private static final int FREE_KILLS = 15;
    /** Horizontal radius that still counts as staying in one place. */
    private static final double STATIONARY_RADIUS = 4.0;
    /** Multiplier lost per kill above {@link #FREE_KILLS}. */
    private static final double PENALTY_PER_KILL = 0.03;
    /** Farms keep working, but at no less than a quarter of the normal rate. */
    private static final double MIN_MULTIPLIER = 0.25;
    /** Stale-entry sweep cadence, to keep the map from growing forever. */
    private static final int SWEEP_INTERVAL_TICKS = 20;

    private static final Map<UUID, Deque<Kill>> KILLS = new HashMap<>();
    private static int sweepTicker;

    private KillRateTracker() {
    }

    /**
     * @return a multiplier in [{@link #MIN_MULTIPLIER}, 1.0] applied on top of
     *         difficulty-scaled reward chances. Moving players always get 1.0.
     */
    public static float getMultiplier(PlayerEntity player) {
        Deque<Kill> kills = KILLS.get(player.getUuid());
        if (kills == null) {
            return 1.0f;
        }

        prune(kills, System.currentTimeMillis());
        if (kills.size() <= FREE_KILLS) {
            return 1.0f;
        }
        if (!allWithinRadius(kills, player)) {
            return 1.0f;
        }

        int excessKills = kills.size() - FREE_KILLS;
        double multiplier = 1.0 - PENALTY_PER_KILL * excessKills;
        return (float) Math.max(MIN_MULTIPLIER, multiplier);
    }

    /**
     * @return direct hostile player kills currently inside the window, after
     *         pruning. Used by the {@code /adaptive damping} diagnostic.
     */
    public static int getRecentKills(PlayerEntity player) {
        Deque<Kill> kills = KILLS.get(player.getUuid());
        if (kills == null) {
            return 0;
        }
        prune(kills, System.currentTimeMillis());
        return kills.size();
    }

    /**
     * Records a hostile mob kill. Only direct player kills count, so pet
     * kills, environmental deaths and automated damage traps do not build
     * heat. The killer's position is recorded, not the mob's, so the
     * stationary check measures player movement.
     */
    public static void onLivingEntityDeath(LivingEntity entity, DamageSource source) {
        if (!(entity instanceof HostileEntity)) {
            return;
        }

        if (!(source.getAttacker() instanceof ServerPlayerEntity killer)) {
            return;
        }

        long now = System.currentTimeMillis();
        Deque<Kill> kills = KILLS.computeIfAbsent(killer.getUuid(), uuid -> new ArrayDeque<>());
        prune(kills, now);
        kills.addLast(new Kill(now, killer.getX(), killer.getZ()));
    }

    /**
     * Periodic sweep so players who stop farming (or log out) do not leave
     * entries behind indefinitely.
     */
    public static void tick(MinecraftServer server) {
        if (++sweepTicker < SWEEP_INTERVAL_TICKS) {
            return;
        }
        sweepTicker = 0;

        long now = System.currentTimeMillis();
        KILLS.values().forEach(kills -> prune(kills, now));
        KILLS.entrySet().removeIf(entry -> entry.getValue().isEmpty());
    }

    public static void clear() {
        KILLS.clear();
        sweepTicker = 0;
    }

    private static boolean allWithinRadius(Deque<Kill> kills, PlayerEntity player) {
        double limit = STATIONARY_RADIUS * STATIONARY_RADIUS;
        double playerX = player.getX();
        double playerZ = player.getZ();
        for (Kill kill : kills) {
            double dx = kill.x() - playerX;
            double dz = kill.z() - playerZ;
            if (dx * dx + dz * dz > limit) {
                return false;
            }
        }
        return true;
    }

    private static void prune(Deque<Kill> kills, long now) {
        long cutoff = now - WINDOW_MILLIS;
        while (!kills.isEmpty() && kills.peekFirst().time() < cutoff) {
            kills.pollFirst();
        }
    }

    private record Kill(long time, double x, double z) {
    }
}
