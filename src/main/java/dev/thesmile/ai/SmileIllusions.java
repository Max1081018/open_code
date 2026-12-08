package dev.thesmile.ai;

import dev.thesmile.Safe;
import dev.thesmile.SmileConfig;
import dev.thesmile.registry.ModSounds;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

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

    private record Queued(long due, Vec3d pos, SoundEvent event, float volume, float pitch, SoundCategory category) {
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

    /** For the tests: how many worlds anything is still waiting in. */
    static int worldsHeld() {
        java.util.Set<World> held = new java.util.HashSet<>(QUEUED.keySet());
        held.addAll(LATER.keySet());
        return held.size();
    }

    /** Forgets everything waiting in a world that is being unloaded, so the world itself is not kept in memory. */
    public static void clear(World world) {
        QUEUED.remove(world);
        LATER.remove(world);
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

    /** Runs something in this world after a delay (in ticks). Lost if the server stops first. */
    public static void later(ServerWorld world, long delay, Runnable action) {
        List<Later> list = LATER.computeIfAbsent(world, key -> new ArrayList<>());
        if (list.size() < MAX_QUEUED) {
            list.add(new Later(world.getTime() + Math.max(1L, delay), action));
        }
    }

    /** Directly schedules one sound, used by the tests. */
    public static void playAt(ServerWorld world, Vec3d pos, SoundEvent event, float volume, float pitch) {
        queue(world, 1L, pos, event, volume, pitch, SoundCategory.AMBIENT);
    }
}
