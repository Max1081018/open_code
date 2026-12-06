package dev.thesmile.ai;

import dev.thesmile.Safe;
import dev.thesmile.SmileConfig;
import dev.thesmile.registry.ModSounds;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.LeverBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Things that happen near the player when there is no body there to do them.
 * <p>
 * One footstep is nothing. Four of them, evenly spaced, from behind the same tree,
 * is something. A door opening in a house you are standing in the doorway of is
 * worse. None of this is ever the entity itself - that is the point.
 * <p>
 * Sounds are queued rather than played immediately, because a footstep is a
 * rhythm, not a noise.
 */
public final class SmileIllusions {
    private static final int MAX_QUEUED = 64;

    private static final Map<World, List<Queued>> QUEUED = new HashMap<>();
    private static final Map<World, List<Toggle>> TOGGLES = new HashMap<>();

    private record Queued(long due, Vec3d pos, SoundEvent event, float volume, float pitch, SoundCategory category) {
    }

    private record Toggle(long due, BlockPos pos) {
    }

    private record Later(long due, Runnable action) {
    }

    private static final Map<World, List<Later>> LATER = new HashMap<>();

    private SmileIllusions() {
    }

    /** Called once per world tick by the director. */
    public static void tick(ServerWorld world) {
        long now = world.getTime();

        List<Queued> sounds = QUEUED.get(world);
        if (sounds != null && !sounds.isEmpty()) {
            Iterator<Queued> iterator = sounds.iterator();
            while (iterator.hasNext()) {
                Queued queued = iterator.next();
                if (queued.due() <= now) {
                    world.playSound(null, queued.pos().x, queued.pos().y, queued.pos().z,
                            queued.event(), queued.category(), queued.volume(), queued.pitch());
                    iterator.remove();
                }
            }
        }

        List<Later> later = LATER.get(world);
        if (later != null && !later.isEmpty()) {
            // Copy first: an action may schedule another.
            List<Later> due = new ArrayList<>();
            Iterator<Later> iterator = later.iterator();
            while (iterator.hasNext()) {
                Later entry = iterator.next();
                if (entry.due() <= now) {
                    due.add(entry);
                    iterator.remove();
                }
            }
            for (Later entry : due) {
                Safe.run("delayed action", entry.action());
            }
        }

        List<Toggle> toggles = TOGGLES.get(world);
        if (toggles != null && !toggles.isEmpty()) {
            Iterator<Toggle> iterator = toggles.iterator();
            while (iterator.hasNext()) {
                Toggle toggle = iterator.next();
                if (toggle.due() <= now) {
                    applyToggle(world, toggle.pos());
                    iterator.remove();
                }
            }
        }
    }

    /** Sounds scheduled but not yet played. Used by the tests. */
    public static int pending(World world) {
        List<Queued> list = QUEUED.get(world);
        return list == null ? 0 : list.size();
    }

    /** For the tests: the sounds waiting to play, soonest first, as (event id, position). */
    public static List<Map.Entry<String, Vec3d>> queuedSounds(World world) {
        List<Map.Entry<String, Vec3d>> out = new ArrayList<>();
        List<Queued> list = QUEUED.get(world);
        if (list != null) {
            List<Queued> sorted = new ArrayList<>(list);
            sorted.sort((a, b) -> Long.compare(a.due(), b.due()));
            for (Queued queued : sorted) {
                out.add(Map.entry(queued.event().getId().toString(), queued.pos()));
            }
        }
        return out;
    }

    public static void clear(World world) {
        QUEUED.remove(world);
        TOGGLES.remove(world);
    }

    // ------------------------------------------------------------- scheduling

    private static void queue(ServerWorld world, long delay, Vec3d pos, SoundEvent event,
                              float volume, float pitch, SoundCategory category) {
        List<Queued> list = QUEUED.computeIfAbsent(world, key -> new ArrayList<>());
        if (list.size() >= MAX_QUEUED) {
            return;
        }
        list.add(new Queued(world.getTime() + Math.max(1L, delay), pos, event, volume, pitch, category));
    }

    // ----------------------------------------------------------------- sounds

    /** A short run of footsteps from one place behind the player. */
    public static void footsteps(ServerWorld world, ServerPlayerEntity player, int count) {
        footsteps(world, player, count, ModSounds.BLACK_STEP);
    }

    /**
     * Footsteps that walk up behind the player and stop: each one a little
     * closer than the last, and the last one much closer than it should be.
     */
    public static void footsteps(ServerWorld world, ServerPlayerEntity player, int count, SoundEvent sound) {
        float volume = SmileConfig.INSTANCE.volume;
        net.minecraft.util.math.random.Random random = world.getRandom();
        double start = 9.0 + random.nextDouble() * 4.0;
        double side = (random.nextDouble() - 0.5) * 4.0;
        for (int i = 0; i < count; i++) {
            double distance = start - (start - 2.5) * i / Math.max(1, count - 1);
            Vec3d pos = SmileSenses.behind(player, distance, side, random);
            // The ground's own step, like any mob walking there; the white one is lighter on its feet.
            float pitch = (sound == ModSounds.WHITE_STEP ? 1.0f : 0.82f) + random.nextFloat() * 0.1f;
            queue(world, 4L + i * 11L + random.nextInt(4), pos, SmileAudio.groundStep(world, pos, sound),
                    (0.22f + 0.2f * i / Math.max(1, count - 1)) * volume, pitch, SoundCategory.HOSTILE);
        }
    }

    /** One sound, queued, at a point. */
    public static void soundAt(ServerWorld world, Vec3d pos, SoundEvent sound, float volume, float pitch, int delay) {
        queue(world, delay, pos, sound, volume * SmileConfig.INSTANCE.volume, pitch, SoundCategory.AMBIENT);
    }

    /** One sound, queued, at a point, in a chosen volume category (steps go with the player's own). */
    public static void soundAt(ServerWorld world, Vec3d pos, SoundEvent sound, float volume, float pitch, int delay,
                               SoundCategory category) {
        queue(world, delay, pos, sound, volume * SmileConfig.INSTANCE.volume, pitch, category);
    }

    /** The legacy scattered steps: a few, from one spot, not approaching. */
    public static void scatteredSteps(ServerWorld world, ServerPlayerEntity player, int count) {
        float volume = SmileConfig.INSTANCE.volume;
        net.minecraft.util.math.random.Random random = world.getRandom();
        Vec3d origin = SmileSenses.behind(player, 5.0 + random.nextDouble() * 7.0,
                (random.nextDouble() - 0.5) * 8.0, random);
        for (int i = 0; i < count; i++) {
            Vec3d jitter = origin.add((random.nextDouble() - 0.5) * 2.6, 0.0, (random.nextDouble() - 0.5) * 2.6);
            queue(world, 5L + i * 9L + random.nextInt(5), jitter,
                    SmileAudio.groundStep(world, jitter, ModSounds.BLACK_STEP),
                    0.30f * volume, 0.76f + random.nextFloat() * 0.08f, SoundCategory.AMBIENT);
        }
    }

    /** Something breathing, a few blocks behind. Never a voice. */
    public static void breath(ServerWorld world, ServerPlayerEntity player) {
        net.minecraft.util.math.random.Random random = world.getRandom();
        Vec3d pos = SmileSenses.behind(player, 2.5 + random.nextDouble() * 4.0,
                (random.nextDouble() - 0.5) * 6.0, random);
        queue(world, 8L + random.nextInt(20), pos, ModSounds.BLACK_BREATH,
                0.34f * SmileConfig.INSTANCE.volume, 0.9f + random.nextFloat() * 0.1f, SoundCategory.AMBIENT);
    }

    /** Runs something in this world after a delay (in ticks). Lost if the server stops first. */
    public static void later(ServerWorld world, long delay, Runnable action) {
        List<Later> list = LATER.computeIfAbsent(world, key -> new ArrayList<>());
        if (list.size() < MAX_QUEUED) {
            list.add(new Later(world.getTime() + Math.max(1L, delay), action));
        }
    }

    public static void distant(ServerWorld world, ServerPlayerEntity player) {
        net.minecraft.util.math.random.Random random = world.getRandom();
        double angle = random.nextDouble() * Math.PI * 2.0;
        double radius = 18.0 + random.nextDouble() * 16.0;
        Vec3d pos = new Vec3d(player.getX() + Math.cos(angle) * radius,
                player.getY() + (random.nextDouble() - 0.3) * 4.0,
                player.getZ() + Math.sin(angle) * radius);
        queue(world, 6L + random.nextInt(24), pos, ModSounds.AMB_DISTANT,
                0.40f * SmileConfig.INSTANCE.volume, 0.80f + random.nextFloat() * 0.16f, SoundCategory.AMBIENT);
    }

    // ----------------------------------------------------------- interference

    /**
     * Opens or closes something the player cannot see, close enough that they
     * will hear it and far enough that they will not see why.
     */
    public static boolean interfere(ServerWorld world, ServerPlayerEntity player) {
        List<BlockPos> candidates = new ArrayList<>();
        for (BlockPos pos : BlockPos.iterateOutwards(player.getBlockPos(), 12, 3, 12)) {
            BlockState state = world.getBlockState(pos);
            if (!isToggleable(state)) {
                continue;
            }
            Vec3d center = Vec3d.ofCenter(pos);
            if (SmileSenses.inViewCone(player, center, 0.45)) {
                continue;
            }
            if (SmileSenses.clearLine(world, player.getEyePos(), center, null)) {
                continue;
            }
            candidates.add(pos.toImmutable());
        }
        if (candidates.isEmpty()) {
            return false;
        }

        BlockPos chosen = candidates.get(world.getRandom().nextInt(candidates.size()));
        List<Toggle> list = TOGGLES.computeIfAbsent(world, key -> new ArrayList<>());
        if (list.size() >= 8) {
            return false;
        }
        list.add(new Toggle(world.getTime() + 20L + world.getRandom().nextInt(50), chosen));
        return true;
    }

    private static boolean isToggleable(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof LeverBlock) {
            return state.contains(Properties.POWERED);
        }
        if (block instanceof DoorBlock || block instanceof TrapdoorBlock || block instanceof FenceGateBlock) {
            return state.contains(Properties.OPEN);
        }
        return false;
    }

    private static void applyToggle(ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        Block block = state.getBlock();

        if (block instanceof DoorBlock door && state.contains(Properties.OPEN)) {
            door.setOpen(null, world, state, pos, !state.get(Properties.OPEN));
            return;
        }
        if (block instanceof TrapdoorBlock && state.contains(Properties.OPEN)) {
            boolean open = state.get(Properties.OPEN);
            world.setBlockState(pos, state.with(Properties.OPEN, !open), Block.NOTIFY_ALL);
            world.playSound(null, pos, open ? SoundEvents.BLOCK_WOODEN_TRAPDOOR_CLOSE : SoundEvents.BLOCK_WOODEN_TRAPDOOR_OPEN,
                    SoundCategory.BLOCKS, 0.8f, 1.0f);
            return;
        }
        if (block instanceof FenceGateBlock && state.contains(Properties.OPEN)) {
            boolean open = state.get(Properties.OPEN);
            world.setBlockState(pos, state.with(Properties.OPEN, !open), Block.NOTIFY_ALL);
            world.playSound(null, pos, open ? SoundEvents.BLOCK_FENCE_GATE_CLOSE : SoundEvents.BLOCK_FENCE_GATE_OPEN,
                    SoundCategory.BLOCKS, 0.8f, 1.0f);
            return;
        }
        if (block instanceof LeverBlock && state.contains(Properties.POWERED)) {
            boolean powered = state.get(Properties.POWERED);
            world.setBlockState(pos, state.with(Properties.POWERED, !powered), Block.NOTIFY_ALL);
            world.playSound(null, pos, SoundEvents.BLOCK_LEVER_CLICK, SoundCategory.BLOCKS, 0.5f, powered ? 0.6f : 0.55f);
        }
    }

    /** Directly schedules one sound, used by the tests. */
    public static void playAt(ServerWorld world, Vec3d pos, SoundEvent event, float volume, float pitch) {
        queue(world, 1L, pos, event, volume, pitch, SoundCategory.AMBIENT);
    }

    @Nullable
    public static World worldOf(ServerPlayerEntity player) {
        return player.getEntityWorld();
    }
}
