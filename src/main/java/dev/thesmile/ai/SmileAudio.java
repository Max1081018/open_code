package dev.thesmile.ai;

import dev.thesmile.SmileConfig;
import dev.thesmile.registry.ModSounds;
import net.minecraft.block.BlockState;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;

/**
 * Footsteps that belong to the ground they are on.
 * <p>
 * The important part is not the sample, it is the placement: a step on stone in a
 * cave sounds nothing like a step on grass at night, and a step on the roof has to
 * come from the roof. Volume falls off with distance from the player, so a sound
 * that is meant to be far away actually is.
 */
public final class SmileAudio {
    private SmileAudio() {
    }

    /** The sound the world itself would make if something walked on that block. */
    public static SoundEvent stepSoundFor(ServerWorld world, BlockPos floor) {
        BlockState state = world.getBlockState(floor);
        BlockSoundGroup group = state.getSoundGroup();
        SoundEvent step = group.getStepSound();
        return step == null ? ModSounds.BLACK_STEP : step;
    }

    /**
     * The footstep of whatever is underfoot at this point (it looks a few blocks
     * down for the floor), or the fallback over open air.
     */
    public static SoundEvent groundStep(ServerWorld world, Vec3d at, SoundEvent fallback) {
        BlockPos.Mutable pos = BlockPos.ofFloored(at.x, at.y - 0.3, at.z).mutableCopy();
        for (int i = 0; i < 4; i++) {
            BlockState state = world.getBlockState(pos);
            if (!state.isAir() && state.getFluidState().isEmpty()) {
                return state.getSoundGroup().getStepSound();
            }
            pos.move(0, -1, 0);
        }
        return fallback;
    }

    /**
     * A short sequence of footsteps from a chosen direction, quiet enough that the
     * player has to stop and listen to be sure about it.
     */
    public static void sequence(ServerWorld world, ServerPlayerEntity player, Vec3d origin,
                                int count, double spacing, float baseVolume) {
        Random random = world.getRandom();
        BlockPos floor = BlockPos.ofFloored(origin).down();
        SoundEvent sound = stepSoundFor(world, floor);
        for (int i = 0; i < count; i++) {
            Vec3d point = origin.add((random.nextDouble() - 0.5) * 1.4, 0.0,
                    (random.nextDouble() - 0.5) * 1.4);
            // The footsteps approach or recede depending on the intent.
            Vec3d moved = point.add(directionToPlayer(player, point).multiply(spacing * i));
            double distance = moved.distanceTo(player.getEyePos());
            float volume = distanceVolume(baseVolume, distance);
            if (volume <= 0.02f) {
                continue;
            }
            SmileIllusions.playAt(world, moved, sound, volume,
                    0.92f + random.nextFloat() * 0.12f);
        }
    }

    /** One step. Sometimes one is all there is. */
    public static void single(ServerWorld world, ServerPlayerEntity player, Vec3d origin,
                              float volume, float pitch) {
        double distance = origin.distanceTo(player.getEyePos());
        float scaled = distanceVolume(volume, distance);
        if (scaled <= 0.02f) {
            return;
        }
        SmileIllusions.playAt(world, origin, stepSoundFor(world, BlockPos.ofFloored(origin).down()),
                scaled, pitch);
    }

    /** Footsteps on a roof above the player's head. */
    public static void onRoof(ServerWorld world, ServerPlayerEntity player, int count) {
        BlockPos head = player.getBlockPos().up(2);
        for (int dy = 2; dy <= 7; dy++) {
            BlockPos above = player.getBlockPos().up(dy);
            if (world.getBlockState(above).isSolidBlock(world, above)) {
                BlockPos surface = above.up();
                sequence(world, player, Vec3d.ofCenter(surface).add(0.0, 0.6, 0.0),
                        count, 0.7, 0.55f);
                return;
            }
        }
        // No roof found: still make the sound, from just above the head.
        sequence(world, player, Vec3d.ofCenter(head).add(0.0, 1.6, 0.0), count, 0.6, 0.4f);
    }

    /** Something digging somewhere it should not be. */
    public static void digging(ServerWorld world, ServerPlayerEntity player, Vec3d origin) {
        Random random = world.getRandom();
        SoundCategory category = SoundCategory.BLOCKS;
        double distance = origin.distanceTo(player.getEyePos());
        float volume = distanceVolume(0.7f, distance);
        if (volume <= 0.02f) {
            return;
        }
        world.playSound(null, origin.x, origin.y, origin.z,
                net.minecraft.sound.SoundEvents.BLOCK_STONE_BREAK, category, volume,
                0.55f + random.nextFloat() * 0.1f);
        for (int i = 0; i < 2 + random.nextInt(2); i++) {
            Vec3d pos = origin.add((random.nextDouble() - 0.5) * 2.0,
                    (random.nextDouble() - 0.5) * 1.2,
                    (random.nextDouble() - 0.5) * 2.0);
            SmileIllusions.playAt(world, pos, stepSoundFor(world, BlockPos.ofFloored(pos).down()),
                    0.32f * SmileConfig.INSTANCE.volume, 0.5f + random.nextFloat() * 0.2f);
        }
    }

    /** A block being put down by nobody. */
    public static void placing(ServerWorld world, ServerPlayerEntity player, Vec3d origin) {
        Random random = world.getRandom();
        float volume = distanceVolume(0.6f, origin.distanceTo(player.getEyePos()));
        if (volume <= 0.02f) {
            return;
        }
        world.playSound(null, origin.x, origin.y, origin.z,
                net.minecraft.sound.SoundEvents.BLOCK_STONE_PLACE, SoundCategory.BLOCKS,
                volume, 0.6f + random.nextFloat() * 0.1f);
    }

    /** The air pressure of something being close, scaled by actual closeness. */
    public static void presence(ServerWorld world, ServerPlayerEntity player, Vec3d origin) {
        float volume = distanceVolume(0.5f, origin.distanceTo(player.getEyePos()));
        if (volume <= 0.02f) {
            return;
        }
        world.playSound(null, origin.x, origin.y, origin.z, ModSounds.PRESENCE,
                SoundCategory.AMBIENT, volume, 0.55f);
    }

    /** Falls off to nothing at 32 blocks, which is roughly when a step stops existing. */
    public static float distanceVolume(float base, double distance) {
        double falloff = Math.max(0.0, 1.0 - distance / 32.0);
        return (float) (base * falloff * falloff * SmileConfig.INSTANCE.volume);
    }

    private static Vec3d directionToPlayer(ServerPlayerEntity player, Vec3d from) {
        Vec3d delta = player.getEyePos().subtract(from);
        double length = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        if (length < 0.01) {
            return Vec3d.ZERO;
        }
        return new Vec3d(delta.x / length, 0.0, delta.z / length);
    }
}
