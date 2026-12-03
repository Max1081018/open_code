package dev.thesmile.story;

import dev.thesmile.ai.Chapter;
import dev.thesmile.ai.SmileDirector;
import dev.thesmile.ai.SmileState;
import dev.thesmile.block.ModBlocks;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.registry.ModEntities;
import dev.thesmile.registry.ModSounds;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The two rituals.
 * <p>
 * The first one is a summoning, but it is really a separation: one body, two
 * heads, then one of them leaves. The second one is the one the book did not
 * describe accurately, and it is the one that completes White Smile. Both run as
 * a timed sequence of real events in the world, not as a spawn of two mobs.
 */
public final class SmileRitualManager {
    private record Action(long due, String label, Runnable step) {
    }

    private static final Map<World, List<Action>> ACTIONS = new HashMap<>();

    private SmileRitualManager() {
    }

    public static void init() {
        // Registration happens in ModItems; this exists so the manager is loaded
        // next to the block that uses it.
    }

    public static void tick(ServerWorld world) {
        List<Action> actions = ACTIONS.get(world);
        if (actions == null || actions.isEmpty()) {
            return;
        }
        long now = world.getTime();
        List<Action> due = new ArrayList<>();
        for (Action action : actions) {
            if (action.due() <= now) {
                due.add(action);
            }
        }
        actions.removeAll(due);
        for (Action action : due) {
            try {
                action.step().run();
            } catch (RuntimeException exception) {
                dev.thesmile.TheSmile.LOGGER.warn("[THE SMILE] a ritual step failed", exception);
            }
        }
    }

    private static void schedule(ServerWorld world, int delay, String label, Runnable step) {
        List<Action> actions = ACTIONS.computeIfAbsent(world, key -> new ArrayList<>());
        if (actions.size() > 24) {
            return;
        }
        actions.add(new Action(world.getTime() + Math.max(1, delay), label, step));
    }

    public static void clear(World world) {
        ACTIONS.remove(world);
    }

    public static int pending(World world) {
        List<Action> actions = ACTIONS.get(world);
        return actions == null ? 0 : actions.size();
    }

    // ---------------------------------------------------------------- the altar

    /** Runs when a player uses a ritual altar. Returns true when it did something. */
    public static boolean useAltar(ServerWorld world, ServerPlayerEntity player, BlockPos pos) {
        SmileStory story = SmileDirector.story(player);
        Chapter chapter = Chapter.byId((byte) story.chapter);

        if (chapter == Chapter.RITUAL) {
            if (!SmileQuests.has(player, SmileQuests.FIRST_RITUAL)) {
                SmileDialogueManager.narrate(world, player,
                        "The altar stays cold. It is still missing: "
                                + SmileQuests.progress(player, SmileQuests.FIRST_RITUAL),
                        10);
                return true;
            }
            SmileQuests.consume(player, SmileQuests.FIRST_RITUAL);
            story.ritualComplete = true;
            firstSummoning(world, player, pos);
            return true;
        }

        if (chapter == Chapter.CAVE) {
            if (!SmileQuests.has(player, SmileQuests.SECOND_RITUAL)) {
                SmileDialogueManager.say(world, player,
                        "Not yet. I need: " + SmileQuests.progress(player, SmileQuests.SECOND_RITUAL), 10);
                return true;
            }
            SmileQuests.consume(player, SmileQuests.SECOND_RITUAL);
            story.secondDone = true;
            secondSummoning(world, player, pos);
            return true;
        }

        SmileDialogueManager.narrate(world, player, "Nothing happens. It is not the right time.", 10);
        return true;
    }

    // ------------------------------------------------------------- first ritual

    private static void firstSummoning(ServerWorld world, ServerPlayerEntity player, BlockPos pos) {
        Vec3d center = Vec3d.ofCenter(pos).add(0.0, 1.0, 0.0);
        float yaw = yawToward(player, center);

        SmileEntity black = ModEntities.SMILE.create(world);
        WhiteSmileEntity white = ModEntities.WHITE_SMILE.create(world);
        if (black == null || white == null) {
            return;
        }

        black.refreshPositionAndAngles(center.x + 0.45, center.y, center.z, yaw, 0.0f);
        white.refreshPositionAndAngles(center.x - 0.45, center.y, center.z, yaw, 0.0f);
        black.brain().setFocus(player);
        black.brain().forceState(world, SmileState.DECEIVE);
        white.brain().setFocus(player);

        world.spawnEntity(black);
        world.spawnEntity(white);

        world.playSound(null, center.x, center.y, center.z, ModSounds.RITUAL_START,
                SoundCategory.AMBIENT, 1.0f, 0.8f);
        world.playSound(null, center.x, center.y, center.z, ModSounds.RITUAL_HUM,
                SoundCategory.AMBIENT, 1.0f, 0.7f);
        world.spawnParticles(ParticleTypes.SOUL, center.x, center.y + 0.6, center.z,
                30, 0.6, 0.8, 0.6, 0.02);
        world.spawnParticles(ParticleTypes.END_ROD, center.x, center.y + 1.2, center.z,
                16, 0.5, 0.7, 0.5, 0.01);
        SmileDirector.glitch(player, 30);

        schedule(world, 40, "first-particles", () -> {
            if (white.isAlive()) {
                world.spawnParticles(ParticleTypes.SMOKE, white.getX(), white.getY() + 1.0, white.getZ(),
                        24, 0.35, 0.9, 0.35, 0.02);
            }
            if (black.isAlive()) {
                world.spawnParticles(ParticleTypes.SQUID_INK, black.getX(), black.getY() + 1.2, black.getZ(),
                        24, 0.35, 0.9, 0.35, 0.02);
            }
        });
        schedule(world, 70, "first-separate", () -> {
            if (white.isAlive()) {
                // The white head pulls away from the black body.
                white.refreshPositionAndAngles(center.x + 2.6, center.y, center.z + 2.6,
                        yaw, 0.0f);
                white.setVelocity(0.0, 0.0, 0.0);
                world.playSound(null, white.getX(), white.getY(), white.getZ(), ModSounds.WHITE_VANISH,
                        SoundCategory.HOSTILE, 0.8f, 0.8f);
            }
            if (black.isAlive()) {
                black.brain().forceState(world, SmileState.OBSERVE);
            }
        });
        schedule(world, 110, "first-black-gone", () -> {
            if (black.isAlive()) {
                black.vanish(world);
            }
        });
        schedule(world, 150, "first-advance", () -> {
            SmileChapterManager.advance(world, player, Chapter.FIRST_SUMMONING);
        });
        schedule(world, 190, "first-help", () -> {
            SmileChapterManager.advance(world, player, Chapter.WHITE_HELP);
        });
    }

    // ------------------------------------------------------------ second ritual

    private static void secondSummoning(ServerWorld world, ServerPlayerEntity player, BlockPos pos) {
        Vec3d center = Vec3d.ofCenter(pos).add(0.0, 1.0, 0.0);
        WhiteSmileEntity white = ModEntities.WHITE_SMILE.create(world);
        if (white == null) {
            return;
        }
        white.refreshPositionAndAngles(center.x, center.y, center.z, yawToward(player, center), 0.0f);
        white.brain().setFocus(player);
        world.spawnEntity(white);

        world.playSound(null, center.x, center.y, center.z, ModSounds.WHITE_SUMMON,
                SoundCategory.AMBIENT, 1.0f, 0.9f);
        world.playSound(null, center.x, center.y, center.z, ModSounds.RITUAL_HUM,
                SoundCategory.AMBIENT, 1.0f, 0.55f);
        world.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, center.x, center.y + 1.0, center.z,
                24, 0.4, 0.7, 0.4, 0.01);
        SmileDirector.glitch(player, 40);

        schedule(world, 20, "second-chapter", () -> SmileChapterManager.advance(world, player, Chapter.SECOND_SUMMONING));
        schedule(world, 60, "second-complete", () -> {
            if (!white.isAlive()) {
                return;
            }
            white.setPhase(WhitePhase.COMPLETE);
            world.spawnParticles(ParticleTypes.END_ROD, white.getX(), white.getY() + 1.2, white.getZ(),
                    40, 0.4, 0.9, 0.4, 0.02);
            world.playSound(null, white.getX(), white.getY(), white.getZ(), ModSounds.WHITE_STEP,
                    SoundCategory.HOSTILE, 0.9f, 0.7f);
        });
        schedule(world, 120, "second-speak", () -> {
            if (white.isAlive()) {
                SmileDialogueManager.say(world, player, "I am whole.", 0);
            }
        });
        schedule(world, 170, "second-vanish", () -> {
            if (white.isAlive()) {
                white.vanish(world);
            }
            SmileDialogueManager.narrate(world, player, "It has stopped talking. It is looking at you.", 30);
        });
        schedule(world, 240, "second-betray", () -> SmileChapterManager.advance(world, player, Chapter.BETRAYAL));
    }

    private static float yawToward(ServerPlayerEntity player, Vec3d pos) {
        double dx = player.getX() - pos.x;
        double dz = player.getZ() - pos.z;
        return (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) - 90.0f;
    }

    /** Places a ritual altar at a position, used by the cave generator. */
    public static void placeAltar(ServerWorld world, BlockPos pos) {
        world.setBlockState(pos, ModBlocks.RITUAL_ALTAR.getDefaultState(),
                net.minecraft.block.Block.NOTIFY_ALL);
        if (MathHelper.abs(pos.getX()) % 7 == 0) {
            // No-op, kept so the import is not removed if the altar gains a marker.
        }
    }
}
