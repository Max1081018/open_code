package dev.thesmile.ai;

import dev.thesmile.ai.SmileSigns.Voice;
import dev.thesmile.story.SmileStory;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import org.jetbrains.annotations.Nullable;

/**
 * The welcome sign: a few seconds after you join a world, a sign stands a few
 * blocks in front of you, in White Smile's small handwriting. It is how you
 * know the mod is running, and it is the first lie it tells you: read it, look
 * away, look back, and it may not say the same thing any more.
 * <p>
 * It goes only where there is open floor you can see from where you stand, it
 * never replaces anything but a tuft of grass or a dusting of snow (which come
 * back with it), and it takes itself away after three minutes (it is recorded in
 * {@link SmileTraces} like every other change they make).
 */
public final class SmileWelcome {
    /** How long after joining before it appears: long enough for the world around you to load. */
    public static final long DELAY = 60L;
    /** If there is nowhere to put it for this long (swimming, falling, in a hole), it gives up. */
    public static final long GIVE_UP = 20L * 30L;
    /** How long it stands there. */
    public static final long LIFETIME = 20L * 60L * 3L;

    private SmileWelcome() {
    }

    /** What it says: a welcome the first time, and a welcome back after that that knows your name. */
    public static String message(SmileStory story, String name) {
        String who = name.length() > 15 ? name.substring(0, 15) : name;
        if (story.daysLived == 0 && story.playTicks < 20L * 60L * 5L) {
            return "welcome|to the smile|:)";
        }
        if (story.whiteArrived) {
            return "welcome back|" + who + "|i waited";
        }
        return "welcome back|" + who + "|:)";
    }

    /** What it says when they left and came back before the last one was taken away. */
    public static String again(SmileStory story) {
        return story.whiteArrived ? "you came|back|i knew" : "back|so soon|:)";
    }

    /**
     * The last welcome sign, if it is still standing in this world: they left
     * and came back within a few minutes. Null if it is gone or elsewhere.
     */
    @Nullable
    public static BlockPos standing(ServerWorld world, SmileStory story) {
        if (story.welcomeDim == null || !story.welcomeDim.equals(world.getRegistryKey().getValue().toString())) {
            return null;
        }
        BlockPos pos = new BlockPos(story.welcomeX, story.welcomeY, story.welcomeZ);
        if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4) || !SmileTraces.isTraced(world, pos)
                || !(world.getBlockEntity(pos) instanceof SignBlockEntity)) {
            return null;
        }
        return pos;
    }

    /** Remembers where the welcome sign went. */
    public static void remember(ServerWorld world, SmileStory story, BlockPos pos) {
        story.welcomeDim = world.getRegistryKey().getValue().toString();
        story.welcomeX = pos.getX();
        story.welcomeY = pos.getY();
        story.welcomeZ = pos.getZ();
    }

    /**
     * What the sign says once they have read it and looked away, or null if this
     * time it stays as it is. The first welcome always changes; after that,
     * about one visit in three.
     */
    @Nullable
    public static String turned(SmileStory story, Random random) {
        if (story.daysLived == 0 && story.playTicks < 20L * 60L * 10L) {
            return "now you|can't leave|:)";
        }
        if (random.nextInt(3) != 0) {
            return null;
        }
        if (story.whiteArrived) {
            return random.nextBoolean() ? "look behind|you|:)" : "i was here|before you|came back";
        }
        return random.nextBoolean() ? "i watched you|sleep|:)" : "you left|me alone|for so long";
    }

    /** Watching the welcome sign: has it been read, and have they looked away since. */
    public static final class Watch {
        public final BlockPos pos;
        public int seen;
        public int away;
        public boolean done;

        public Watch(BlockPos pos) {
            this.pos = pos;
        }
    }

    /**
     * Called every {@code step} ticks while the welcome sign stands. Once the
     * player has looked at it for two seconds and then away for three, the
     * words change (if {@link #turned} says they do this time). Returns true on
     * the tick they changed.
     */
    public static boolean update(ServerWorld world, ServerPlayerEntity player, SmileStory story, Watch watch,
                                 int step) {
        if (watch.done) {
            return false;
        }
        Vec3d at = Vec3d.ofCenter(watch.pos).add(0.0, 0.25, 0.0);
        if (!SmileTraces.isTraced(world, watch.pos) || player.squaredDistanceTo(at) > 24.0 * 24.0) {
            watch.done = true;
            return false;
        }
        boolean looking = SmileSenses.inViewCone(player, at, 0.6)
                && SmileSenses.clearLine(world, player.getEyePos(), at, player);
        if (looking) {
            watch.seen += step;
            watch.away = 0;
            return false;
        }
        if (watch.seen < 40) {
            return false;
        }
        watch.away += step;
        if (watch.away < 60) {
            return false;
        }
        watch.done = true;
        String words = turned(story, world.getRandom());
        return words != null && SmileSigns.rewrite(world, watch.pos, Voice.WHITE, words, true);
    }

    /**
     * Puts the sign in front of the player, facing them, where they can see it.
     * Returns where it went, or null if there was nowhere to put it.
     */
    @Nullable
    public static BlockPos place(ServerWorld world, ServerPlayerEntity player, String message) {
        Vec3d forward = Vec3d.fromPolar(0.0f, player.getYaw());
        Vec3d right = new Vec3d(-forward.z, 0.0, forward.x);
        Vec3d eye = player.getEyePos();
        BlockPos feet = player.getBlockPos();
        for (int distance : new int[]{3, 4, 2, 5}) {
            for (int side : new int[]{0, 1, -1}) {
                for (int dy : new int[]{0, 1, -1, 2, -2, -3}) {
                    Vec3d at = player.getPos().add(forward.multiply(distance)).add(right.multiply(side));
                    BlockPos pos = BlockPos.ofFloored(at.x, player.getY() + dy, at.z);
                    if (pos.equals(feet) || pos.equals(feet.up()) || !SmileSigns.fits(world, pos)) {
                        continue;
                    }
                    if (!SmileSenses.clearLine(world, eye, Vec3d.ofCenter(pos).add(0.0, 0.25, 0.0), player)) {
                        continue;
                    }
                    if (SmileSigns.place(world, pos, player.getPos(), Voice.WHITE, message, LIFETIME, true)) {
                        return pos;
                    }
                }
            }
        }
        return null;
    }
}
