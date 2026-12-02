package dev.hollowing.dread;

import dev.hollowing.HollowingConfig;
import dev.hollowing.block.WardingCandleBlock;
import dev.hollowing.entity.HollowedEntity;
import dev.hollowing.net.DreadPayload;
import dev.hollowing.registry.ModBlocks;
import dev.hollowing.registry.ModEntities;
import dev.hollowing.registry.ModSounds;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Dread is the mod's sanity meter, kept on the server and pushed to clients.
 * <p>
 * It climbs in the dark, underground and while the Hollowed is near. It falls in
 * bright light, in warded areas and when you carry a hollow lantern. At 100 it comes
 * for you: a jumpscare, and then you are dropped back to 55 instead of 0, because it
 * is never really over.
 */
public final class DreadManager {
    public static final float MAX = 100.0f;
    public static final float JUMPSCARE_RESET = 55.0f;

    private static final Map<UUID, Float> DREAD = new HashMap<>();
    private static final Map<UUID, Boolean> WARDED = new HashMap<>();
    private static final Map<UUID, Integer> FLASH = new HashMap<>();
    private static final Map<UUID, Integer> SPIKE_COOLDOWN = new HashMap<>();

    private DreadManager() {
    }

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(DreadManager::onServerTick);

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID id = handler.getPlayer().getUuid();
            DREAD.remove(id);
            WARDED.remove(id);
            FLASH.remove(id);
            SPIKE_COOLDOWN.remove(id);
        });

        ServerTickEvents.END_WORLD_TICK.register(DreadManager::onWorldTick);
    }

    // ------------------------------------------------------------------ state

    public static float get(ServerPlayerEntity player) {
        return DREAD.getOrDefault(player.getUuid(), 0.0f);
    }

    public static void set(ServerPlayerEntity player, float value) {
        DREAD.put(player.getUuid(), MathHelper.clamp(value, 0.0f, MAX));
    }

    public static void addDread(ServerPlayerEntity player, float amount) {
        set(player, get(player) + amount);
    }

    public static void reset(ServerPlayerEntity player) {
        set(player, 0.0f);
        FLASH.remove(player.getUuid());
    }

    public static boolean isWarded(World world, BlockPos center) {
        int radius = (int) HollowingConfig.INSTANCE.candleWardRadius;
        for (BlockPos pos : BlockPos.iterateOutwards(center, radius, 6, radius)) {
            BlockState state = world.getBlockState(pos);
            if (state.isOf(ModBlocks.WARDING_CANDLE) && state.get(WardingCandleBlock.LIT)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasLantern(ServerPlayerEntity player) {
        return player.getMainHandStack().isOf(dev.hollowing.registry.ModItems.HOLLOW_LANTERN)
                || player.getOffHandStack().isOf(dev.hollowing.registry.ModItems.HOLLOW_LANTERN);
    }

    // --------------------------------------------------------------- per tick

    private static void onServerTick(MinecraftServer server) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            tickPlayer(player);
        }
    }

    private static void tickPlayer(ServerPlayerEntity player) {
        UUID id = player.getUuid();
        World world = player.getEntityWorld();
        BlockPos pos = player.getBlockPos();

        if (player.age % 20 == 0 && world instanceof ServerWorld serverWorld) {
            WARDED.put(id, isWarded(serverWorld, pos));
        }

        float dread = DREAD.getOrDefault(id, 0.0f);
        boolean warded = Boolean.TRUE.equals(WARDED.get(id));
        boolean lantern = hasLantern(player);
        int blockLight = world.getLightLevel(LightType.BLOCK, pos);

        float delta;
        if (warded) {
            delta = -0.35f;
        } else {
            delta = -HollowingConfig.INSTANCE.dreadDecay;
            if (blockLight < 5) {
                delta += HollowingConfig.INSTANCE.dreadGainInDarkness;
            }
            if (!world.isDay() && blockLight < 8) {
                delta += 0.02f;
            }
            if (player.getY() < 40.0) {
                delta += 0.02f;
            }
            if (player.getY() < 0.0) {
                delta += 0.03f;
            }
            if (isStalked(world, player)) {
                delta += HollowingConfig.INSTANCE.dreadGainWhenStalked;
            }
            if (player.isSneaking()) {
                delta -= 0.008f;
            }
        }

        if (lantern && dread > HollowingConfig.INSTANCE.lanternSoftCap) {
            delta = Math.min(delta, -0.04f);
        }

        dread = MathHelper.clamp(dread + delta, 0.0f, MAX);
        DREAD.put(id, dread);

        // ---- escalation ----
        if (dread >= 28.0f && player.age % 380 == 0 && randomSpike(id, 380)) {
            whisper(player);
        }
        if (dread >= 55.0f) {
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, 120, 0, false, false, true), player);
        }
        if (dread >= 78.0f && player.age % 200 == 0) {
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.NAUSEA, 120, 0, false, false, true), player);
        }
        if (dread >= 92.0f && player.age % 60 == 0) {
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 40, 0, false, false, true), player);
        }
        if (dread >= MAX) {
            jumpscare(player);
        }

        // ---- push state to the client ----
        int flash = Math.max(0, FLASH.getOrDefault(id, 0) - 1);
        if (flash > 0) {
            FLASH.put(id, flash);
        } else {
            FLASH.remove(id);
        }

        if (player.age % 5 == 0) {
            ServerPlayNetworking.send(player, new DreadPayload(dread, flash > 0));
        }
    }

    private static boolean randomSpike(UUID id, int chance) {
        int cooldown = SPIKE_COOLDOWN.getOrDefault(id, 0);
        if (cooldown > 0) {
            SPIKE_COOLDOWN.put(id, cooldown - 1);
            return false;
        }
        if (java.util.concurrent.ThreadLocalRandom.current().nextInt(chance) == 0) {
            SPIKE_COOLDOWN.put(id, 400);
            return true;
        }
        return false;
    }

    private static boolean isStalked(World world, ServerPlayerEntity player) {
        return !world.getEntitiesByClass(HollowedEntity.class, player.getBoundingBox().expand(26.0), Entity::isAlive).isEmpty();
    }

    private static void whisper(ServerPlayerEntity player) {
        World world = player.getEntityWorld();
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                ModSounds.WHISPER_1, SoundCategory.AMBIENT, 0.9f, 0.9f + player.getRandom().nextFloat() * 0.2f);
    }

    /**
     * The moment it reaches you. This is what everything else is building toward:
     * a sting, a screen of static, blindness, and then it is gone again.
     */
    public static void jumpscare(ServerPlayerEntity player) {
        World world = player.getEntityWorld();
        UUID id = player.getUuid();

        FLASH.put(id, 14);
        set(player, JUMPSCARE_RESET);

        player.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS, 70, 0, false, false, true), player);
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, 240, 0, false, false, true), player);
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.NAUSEA, 300, 1, false, false, true), player);

        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                ModSounds.STING, SoundCategory.HOSTILE, 2.0f, 1.0f);

        if (world instanceof ServerWorld serverWorld) {
            serverWorld.spawnParticles(ParticleTypes.LARGE_SMOKE,
                    player.getX(), player.getY() + 1.2, player.getZ(), 80, 1.6, 1.8, 1.6, 0.02);
        }

        ServerPlayNetworking.send(player, new DreadPayload(get(player), true));
    }

    // ------------------------------------------------------------- spawning

    private static void onWorldTick(ServerWorld world) {
        if (HollowingConfig.INSTANCE.disableSpawning) {
            return;
        }
        if (world.getTime() % 200 != 0) {
            return;
        }
        if (!world.isNight()) {
            return;
        }

        Random random = world.getRandom();
        for (ServerPlayerEntity player : world.getPlayers()) {
            if (player.isSpectator() || player.isCreative() || player.age < 600) {
                continue;
            }
            if (get(player) < 20.0f) {
                continue;
            }
            if (isWarded(world, player.getBlockPos())) {
                continue;
            }
            if (!world.getEntitiesByClass(HollowedEntity.class, player.getBoundingBox().expand(48.0), Entity::isAlive).isEmpty()) {
                continue;
            }
            if (random.nextInt(HollowingConfig.INSTANCE.stalkerSpawnChanceOneIn) != 0) {
                continue;
            }
            spawnStalker(world, player);
        }
    }

    public static boolean spawnStalker(ServerWorld world, ServerPlayerEntity player) {
        Random random = world.getRandom();
        for (int i = 0; i < 16; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = 20.0 + random.nextDouble() * 20.0;
            BlockPos base = BlockPos.ofFloored(
                    player.getX() + Math.cos(angle) * radius,
                    player.getY(),
                    player.getZ() + Math.sin(angle) * radius);
            BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, base);

            if (Math.abs(top.getY() - base.getY()) > 12) {
                continue;
            }
            if (world.getLightLevel(LightType.SKY, top) > 6) {
                continue;
            }
            if (!world.getBlockState(top.down()).isSolidBlock(world, top.down())) {
                continue;
            }
            if (!world.isAir(top)) {
                continue;
            }
            if (!world.getBlockState(top).isAir() && !world.getBlockState(top).isOf(Blocks.SHORT_GRASS)) {
                continue;
            }

            HollowedEntity stalker = ModEntities.HOLLOWED.create(world);
            if (stalker == null) {
                return false;
            }
            stalker.refreshPositionAndAngles(top.getX() + 0.5, top.getY(), top.getZ() + 0.5,
                    random.nextFloat() * 360.0f, 0.0f);
            stalker.setStalkerTarget(player);
            world.spawnEntity(stalker);

            world.playSound(null, player.getX(), player.getY(), player.getZ(),
                    ModSounds.WHISPER_2, SoundCategory.AMBIENT, 0.7f, 1.0f);
            return true;
        }
        return false;
    }

    @Nullable
    public static ServerPlayerEntity nearestPlayer(World world, Entity entity, double range) {
        if (!(world instanceof ServerWorld serverWorld)) {
            return null;
        }
        ServerPlayerEntity best = null;
        double bestDistance = range;
        for (ServerPlayerEntity player : serverWorld.getPlayers()) {
            double distance = Math.sqrt(player.squaredDistanceTo(entity));
            if (distance < bestDistance) {
                bestDistance = distance;
                best = player;
            }
        }
        return best;
    }
}
