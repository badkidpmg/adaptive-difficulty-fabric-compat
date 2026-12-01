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
 * Tracks how quickly each player is killing hostile mobs so farm-heavy play can
 * be dampened without punishing normal combat.
 *
 * <p>The state is intentionally in-memory: it only needs to cover the last few
 * seconds of play and is cleared when the server stops. All calls happen on the
 * server thread.</p>
 */
public final class KillRateTracker {

    /** Sliding window used to count recent hostile kills. */
    private static final long WINDOW_MILLIS = 30_000L;
    /** Kills inside the window that are not penalized. */
    private static final int FREE_KILLS = 5;
    /** Multiplier lost per kill above {@link #FREE_KILLS}. */
    private static final double PENALTY_PER_KILL = 0.05;
    /** Farms keep working, but at no less than a quarter of the normal rate. */
    private static final double MIN_MULTIPLIER = 0.25;
    /** Stale-entry sweep cadence, to keep the map from growing forever. */
    private static final int SWEEP_INTERVAL_TICKS = 20;

    private static final Map<UUID, Deque<Long>> KILLS = new HashMap<>();
    private static int sweepTicker;

    private KillRateTracker() {
    }

    /**
     * @return a multiplier in [{@link #MIN_MULTIPLIER}, 1.0] applied on top of
     *         difficulty-scaled reward chances.
     */
    public static float getMultiplier(PlayerEntity player) {
        Deque<Long> kills = KILLS.get(player.getUuid());
        if (kills == null) {
            return 1.0f;
        }

        prune(kills, System.currentTimeMillis());
        int excessKills = Math.max(0, kills.size() - FREE_KILLS);
        double multiplier = 1.0 - PENALTY_PER_KILL * excessKills;
        return (float) Math.max(MIN_MULTIPLIER, multiplier);
    }

    /**
     * Records a hostile mob kill. Only direct player kills count, so pet kills,
     * environmental deaths and automated damage traps do not build heat.
     */
    public static void onLivingEntityDeath(LivingEntity entity, DamageSource source) {
        if (!(entity instanceof HostileEntity)) {
            return;
        }

        if (!(source.getAttacker() instanceof ServerPlayerEntity killer)) {
            return;
        }

        long now = System.currentTimeMillis();
        Deque<Long> kills = KILLS.computeIfAbsent(killer.getUuid(), uuid -> new ArrayDeque<>());
        prune(kills, now);
        kills.addLast(now);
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

    private static void prune(Deque<Long> kills, long now) {
        long cutoff = now - WINDOW_MILLIS;
        while (!kills.isEmpty() && kills.peekFirst() < cutoff) {
            kills.pollFirst();
        }
    }
}
