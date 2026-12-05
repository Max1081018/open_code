package dev.thesmile.ai;

import dev.thesmile.SmileConfig;
import dev.thesmile.story.SmileStory;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;

/**
 * Red nights.
 * <p>
 * Once Black Smile has started warning, some nights the moon is wrong. The
 * picture and the fog go red as the light goes, encounters come about twice as
 * quickly, and the first time it happens Black Smile leaves a sign about it. Which nights is fixed by
 * the world seed and the day number, so every player in a world shares them;
 * never two in a row, about one night in four. Mornings are always ordinary.
 * Nothing in the world is changed and no mob is made stronger: it is the same
 * world, only closer.
 */
public final class RedNight {
    /** The earliest red night comes after this many in-game days. */
    static final long FIRST_DAY = 2;

    private RedNight() {
    }

    /** Is this (world, day) one of the red ones? Pure, so the tests can check the pattern. */
    public static boolean redDay(long seed, long day) {
        if (day < FIRST_DAY) {
            return false;
        }
        return roll(seed, day) && !roll(seed, day - 1);
    }

    private static boolean roll(long seed, long day) {
        long h = seed * 0x9E3779B97F4A7C15L + day * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return Math.floorMod(h, 4L) == 0;
    }

    /** Night, by the clock: from dusk until just before sunrise. */
    public static boolean night(long timeOfDay) {
        long t = Math.floorMod(timeOfDay, 24000L);
        return t >= 12800L && t < 23200L;
    }

    /** Is it a red night for this player right now? */
    public static boolean active(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        if (!SmileConfig.INSTANCE.redNights || world.getRegistryKey() != World.OVERWORLD) {
            return false;
        }
        if (HorrorStage.of(story).ordinal() < HorrorStage.WARNINGS.ordinal()) {
            return false;
        }
        long time = world.getTimeOfDay();
        // The night belongs to the day it began on.
        long day = Math.floorDiv(time - 12800L, 24000L);
        return night(time) && redDay(world.getSeed(), day);
    }

    /**
     * Once per red night. Nothing is said in chat: the sky says it. The very
     * first red night, Black Smile leaves a sign nearby.
     */
    public static void announce(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        long day = Math.floorDiv(world.getTimeOfDay() - 12800L, 24000L);
        if (story.redNightAnnounced == day) {
            return;
        }
        boolean first = story.redNightAnnounced < 0;
        story.redNightAnnounced = day;
        if (first && SmileWriting.signAllowed(story, world.getTime())) {
            SmileWriting.leave(world, player, story, SmileSigns.Voice.BLACK, "NOT TONIGHT. STAY INSIDE", 12);
        }
    }
}
