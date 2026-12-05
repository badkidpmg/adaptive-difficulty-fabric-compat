        package com.neuromuser.adaptivedifficulty;

        import com.neuromuser.adaptivedifficulty.command.AdaptiveCommand;
        import com.neuromuser.adaptivedifficulty.event.ExperienceHandler;
        import com.neuromuser.adaptivedifficulty.event.GemstoneDropHandler;
        import com.neuromuser.adaptivedifficulty.event.GemstoneMobSocketHandler;
        import com.neuromuser.adaptivedifficulty.event.KillRateTracker;
        import com.neuromuser.adaptivedifficulty.event.TieredMobGearHandler;
        import com.neuromuser.adaptivedifficulty.mixin.LivingEntityAccessor;
        import net.fabricmc.api.ModInitializer;
        import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
        import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
        import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
        import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
        import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
        import net.fabricmc.loader.api.FabricLoader;
        import org.slf4j.Logger;
        import org.slf4j.LoggerFactory;

        public class AdaptiveDifficulty implements ModInitializer {
                public static final String MOD_ID = "adaptivedifficulty";
                public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

                @Override
                public void onInitialize() {
                        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> AdaptiveCommand.register(dispatcher));

                        ServerTickEvents.START_SERVER_TICK.register(server -> server.getPlayerManager().getPlayerList().forEach(PlayerTickHandler::onPlayerTick));

                        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
                                int xp = ((LivingEntityAccessor) entity).invokeGetXpToDrop();
                                ExperienceHandler.onEntityDropExperience(entity, xp);
                        });

                        if (FabricLoader.getInstance().isModLoaded("gemstones")) {
                                ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
                                        // Roll rewards before recording this kill so a kill never
                                        // penalizes its own drop.
                                        GemstoneDropHandler.onLivingEntityDeath(entity, damageSource);
                                        KillRateTracker.onLivingEntityDeath(entity, damageSource);
                                });
                                ServerEntityEvents.ENTITY_LOAD.register(GemstoneMobSocketHandler::onEntityLoad);
                                ServerTickEvents.END_SERVER_TICK.register(KillRateTracker::tick);
                                ServerLifecycleEvents.SERVER_STOPPED.register(server -> KillRateTracker.clear());
                                LOGGER.info("Legendary Gemstones detected - enabling difficulty-scaled geode drops and mob gemstone socketing");
                        }
                        if (FabricLoader.getInstance().isModLoaded("tiered")) {
                                ServerEntityEvents.ENTITY_LOAD.register(TieredMobGearHandler::onEntityLoad);
                                LOGGER.info("TierZ detected - enabling difficulty-scaled hostile mob gear");
                        }
                        LOGGER.info("Adaptive Difficulty initialized with {} difficulty levels", Difficulty.values().length);
                }
        }