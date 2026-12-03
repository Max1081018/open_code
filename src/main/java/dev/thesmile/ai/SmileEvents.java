package dev.thesmile.ai;

import dev.thesmile.SmileConfig;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.registry.ModEntities;
import net.minecraft.block.BlockState;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The encounters.
 * <p>
 * Every one of these is a small, scripted piece of theatre with its own
 * conditions and its own cooldown, chosen from what is actually true about the
 * player right now: underground, indoors, at night, alone, already watched. A
 * silhouette on a mountain is a different event from a footstep on the roof, and
 * neither is allowed to happen twice in a row.
 * <p>
 * Most of these do not contain the entity at all.
 */
public final class SmileEvents {
    public enum Kind {
        /** A body, at the edge of sight, that is not there when you look again. */
        SILHOUETTE(1200, 4),
        /** Something standing at the far end of the tunnel you are in. */
        TUNNEL(900, 5),
        /** Somebody walking on the roof of the house you are inside. */
        ROOF(720, 4),
        /** Digging, from a direction with no tunnel in it. */
        DIG(600, 4),
        /** A door, opening, where nobody is standing. */
        DOOR(480, 3),
        /** Two red eyes outside a window at night. */
        WINDOW(1200, 3),
        /** A sign in a cave, written by somebody who lives there. */
        SIGN(1500, 2),
        /** One line of chat. */
        CHAT(2400, 1),
        /** Dust in the air where nothing is standing. */
        PARTICLE(360, 3),
        /** The pressure of something close, without a sound of footsteps. */
        PRESENCE(420, 3),
        /** After the second ritual: Black Smile leaves a warning you can read. */
        WARNING(900, 2);

        private final int cooldownTicks;
        private final int weight;

        Kind(int cooldownTicks, int weight) {
            this.cooldownTicks = cooldownTicks;
            this.weight = weight;
        }

        public int cooldownTicks() {
            return this.cooldownTicks;
        }

        public int weight() {
            return this.weight;
        }
    }

    private static final Map<UUID, Map<Kind, Long>> LAST = new HashMap<>();

    @Nullable
    private static Kind lastKind;
    private static int performed;

    private SmileEvents() {
    }

    /** What happened last, for commands and the QA harness. */
    @Nullable
    public static Kind lastKind() {
        return lastKind;
    }

    public static int performed() {
        return performed;
    }

    /**
     * Picks and performs one event, or nothing at all. The vast majority of calls
     * do nothing: the pacing comes from the director, not from this class.
     */
    @Nullable
    public static Kind roll(ServerWorld world, ServerPlayerEntity player, int sightings,
                            @Nullable SmilePlaces places, long now, boolean allowBodies) {
        if (!SmileConfig.INSTANCE.enabled || player.isSpectator() || player.isCreative()
                || !player.isAlive()) {
            return null;
        }

        BlockPos pos = player.getBlockPos();
        boolean underground = SmileSenses.isUnderground(world, pos);
        boolean sheltered = SmileSenses.isSheltered(world, pos);
        boolean dark = SmileSenses.isDark(world, pos);
        boolean night = !world.isDay();
        boolean alone = SmileSenses.isAlone(world, player, 40.0);

        Map<Kind, Long> history = LAST.computeIfAbsent(player.getUuid(), id -> new EnumMap<>(Kind.class));
        List<Kind> eligible = new ArrayList<>();
        for (Kind kind : Kind.values()) {
            Long last = history.get(kind);
            if (last != null && now - last < kind.cooldownTicks()) {
                continue;
            }
            if (kind == lastKind && kind != Kind.CHAT) {
                // Never the same trick twice in a row.
                continue;
            }
            if (!allowed(kind, underground, sheltered, dark, night, alone, allowBodies)) {
                continue;
            }
            eligible.add(kind);
        }
        if (eligible.isEmpty()) {
            return null;
        }

        int total = 0;
        for (Kind kind : eligible) {
            total += kind.weight();
        }
        int pick = world.getRandom().nextInt(total);
        Kind chosen = eligible.get(0);
        for (Kind kind : eligible) {
            pick -= kind.weight();
            if (pick < 0) {
                chosen = kind;
                break;
            }
        }

        if (!perform(world, player, sightings, places, chosen)) {
            return null;
        }
        history.put(chosen, now);
        lastKind = chosen;
        performed++;
        return chosen;
    }

    private static boolean allowed(Kind kind, boolean underground, boolean sheltered,
                                   boolean dark, boolean night, boolean alone, boolean allowBodies) {
        return switch (kind) {
            case SILHOUETTE -> allowBodies && (night || underground) && dark;
            case TUNNEL -> allowBodies && underground;
            case ROOF -> sheltered;
            case DIG -> underground && dark;
            case DOOR -> sheltered || night;
            case WINDOW -> night && (sheltered || dark);
            case SIGN -> underground;
            case CHAT -> dark && alone;
            case PARTICLE -> dark;
            case PRESENCE -> dark || night;
            case WARNING -> allowBodies && (night || underground);
        };
    }

    private static boolean perform(ServerWorld world, ServerPlayerEntity player, int sightings,
                                   @Nullable SmilePlaces places, Kind kind) {
        Random random = world.getRandom();
        return switch (kind) {
            case SILHOUETTE -> appearance(world, player, 26.0, 40.0, 60 + random.nextInt(50));
            case TUNNEL -> appearance(world, player, 18.0, 30.0, 50 + random.nextInt(40));
            case ROOF -> {
                SmileAudio.onRoof(world, player, 3 + random.nextInt(4));
                yield true;
            }
            case DIG -> {
                Vec3d origin = hiddenOrigin(world, player, 9.0, 20.0);
                SmileAudio.digging(world, player, origin);
                yield true;
            }
            case DOOR -> SmileIllusions.interfere(world, player);
            case WINDOW -> {
                Vec3d origin = hiddenOrigin(world, player, 8.0, 15.0).add(0.0, 1.1, 0.0);
                world.spawnParticles(ParticleTypes.SMOKE, origin.x, origin.y, origin.z,
                        5, 0.08, 0.06, 0.08, 0.002);
                SmileIllusions.playAt(world, origin, dev.thesmile.registry.ModSounds.PRESENCE,
                        0.28f * SmileConfig.INSTANCE.volume, 0.5f);
                yield true;
            }
            case SIGN -> SmileSigns.placeNear(world, player, random) != null;
            case CHAT -> SmileChat.maybeSend(world, player, sightings, world.getTime(), random);
            case PARTICLE -> {
                Vec3d origin = hiddenOrigin(world, player, 7.0, 13.0).add(0.0, 0.9, 0.0);
                world.spawnParticles(ParticleTypes.SMOKE, origin.x, origin.y, origin.z,
                        7, 0.16, 0.22, 0.16, 0.004);
                yield true;
            }
            case PRESENCE -> {
                SmileAudio.presence(world, player, hiddenOrigin(world, player, 6.0, 11.0));
                yield true;
            }
            case WARNING -> {
                boolean sign = SmileSigns.placeWarning(world, player, random) != null;
                boolean body = appearance(world, player, 14.0, 24.0, 120 + random.nextInt(60));
                world.playSound(null, player.getX(), player.getY(), player.getZ(),
                        dev.thesmile.registry.ModSounds.BLACK_WARN, SoundCategory.HOSTILE,
                        0.5f * SmileConfig.INSTANCE.volume, 0.7f);
                yield sign || body;
            }
        };
    }

    /** Runs one named event regardless of pacing. Commands and tests only. */
    public static boolean force(ServerWorld world, ServerPlayerEntity player, Kind kind) {
        boolean done = perform(world, player, 5, null, kind);
        if (done) {
            lastKind = kind;
            performed++;
        }
        return done;
    }

    /** A body that is standing there, watching, and then simply is not. */
    private static boolean appearance(ServerWorld world, ServerPlayerEntity player,
                                      double min, double max, int lifetime) {
        SmileEntity smile = ModEntities.SMILE.create(world);
        if (smile == null) {
            return false;
        }
        BlockPos spot = findInSight(world, player, min, max);
        if (spot == null) {
            return false;
        }
        smile.refreshPositionAndAngles(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5,
                yawToward(player, spot), 0.0f);
        smile.brain().setFocus(player);
        smile.setSmileState(SmileState.OBSERVE);
        smile.setStandingStill(true);
        smile.vanishAfter(lifetime);
        world.spawnEntity(smile);
        world.playSound(null, spot.getX() + 0.5, spot.getY() + 1.0, spot.getZ() + 0.5,
                dev.thesmile.registry.ModSounds.OBSERVE_START, SoundCategory.HOSTILE,
                0.30f * SmileConfig.INSTANCE.volume, 0.85f);
        return true;
    }

    /**
     * A standable place the player is meant to be able to see, so the encounter is
     * an appearance rather than a sound.
     */
    private static int diagUnloaded;
    private static int diagNotStandable;
    private static int diagCone;
    private static int diagLine;
    private static int diagTried;
    @Nullable
    private static String diagBlocker;

    public static String diagnostics() {
        return "tried=" + diagTried + " unloaded=" + diagUnloaded + " notStandable=" + diagNotStandable
                + " cone=" + diagCone + " line=" + diagLine + " first=" + diagBlocker;
    }

    @Nullable
    private static BlockPos findInSight(ServerWorld world, ServerPlayerEntity player,
                                       double min, double max) {
        diagUnloaded = 0;
        diagNotStandable = 0;
        diagCone = 0;
        diagLine = 0;
        diagTried = 0;
        diagBlocker = null;
        Random random = world.getRandom();
        Vec3d eye = player.getEyePos();
        Vec3d flatLook = new Vec3d(player.getRotationVec(1.0f).x, 0.0, player.getRotationVec(1.0f).z);

        // Straight ahead first: if there is somewhere to stand in the direction the
        // player is already looking, that is where it should be seen, not at a
        // random angle that happens to be behind a tree.
        if (flatLook.lengthSquared() > 0.01) {
            Vec3d forward = flatLook.normalize();
            for (double radius = max; radius >= min; radius -= 1.0) {
                int x = net.minecraft.util.math.MathHelper.floor(player.getX() + forward.x * radius);
                int z = net.minecraft.util.math.MathHelper.floor(player.getZ() + forward.z * radius);
                diagTried++;
                if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                    diagUnloaded++;
                    continue;
                }
                int surface = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
                for (int dy = -3; dy <= 3; dy++) {
                    BlockPos feet = new BlockPos(x, player.getBlockY() + dy, z);
                    if (feet.getY() > surface + 2 || !SmileSenses.isStandable(world, feet)) {
                        diagNotStandable++;
                        continue;
                    }
                    Vec3d center = new Vec3d(x + 0.5, feet.getY() + 1.4, z + 0.5);
                    if (eye.distanceTo(center) < min || !SmileSenses.inViewCone(player, center, 0.75)) {
                        diagCone++;
                        continue;
                    }
                    if (!SmileSenses.clearLine(world, eye, center, null)) {
                        diagLine++;
                        if (diagBlocker == null) {
                            diagBlocker = "feet=" + feet.toShortString() + " center=" + center
                                    + " eye=" + eye + " blockedBy="
                                    + SmileSenses.firstBlocking(world, eye, center);
                        }
                        continue;
                    }
                    return feet;
                }
            }
        }

        for (int attempt = 0; attempt < 40; attempt++) {
            Vec3d look = player.getRotationVec(1.0f);
            double spread = 0.75;
            double angle = Math.atan2(look.z, look.x)
                    + (random.nextDouble() - 0.5) * spread * 2.0;
            double radius = min + random.nextDouble() * Math.max(0.6, max - min);
            int x = net.minecraft.util.math.MathHelper.floor(player.getX() + Math.cos(angle) * radius);
            int z = net.minecraft.util.math.MathHelper.floor(player.getZ() + Math.sin(angle) * radius);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            // Caves are the point, so the search starts at the player's own depth
            // and only falls back to the surface height when nothing is down there.
            int surface = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
            int baseY = player.getBlockY();
            for (int dy = -8; dy <= 8; dy++) {
                BlockPos feet = new BlockPos(x, baseY + dy, z);
                if (!SmileSenses.isStandable(world, feet)) {
                    continue;
                }
                Vec3d center = new Vec3d(x + 0.5, feet.getY() + 1.4, z + 0.5);
                if (eye.distanceTo(center) < min) {
                    continue;
                }
                if (!SmileSenses.inViewCone(player, center, 0.80)) {
                    continue;
                }
                if (!SmileSenses.clearLine(world, eye, center, null)) {
                    continue;
                }
                return feet;
            }
            for (int dy = -10; dy <= 4; dy++) {
                BlockPos feet = new BlockPos(x, surface + dy, z);
                if (!SmileSenses.isStandable(world, feet)) {
                    continue;
                }
                Vec3d center = new Vec3d(x + 0.5, feet.getY() + 1.4, z + 0.5);
                if (eye.distanceTo(center) < min || !SmileSenses.inViewCone(player, center, 0.80)
                        || !SmileSenses.clearLine(world, eye, center, null)) {
                    continue;
                }
                return feet;
            }
        }
        return null;
    }

    private static float yawToward(ServerPlayerEntity player, BlockPos pos) {
        double dx = player.getX() - (pos.getX() + 0.5);
        double dz = player.getZ() - (pos.getZ() + 0.5);
        return (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) - 90.0f;
    }

    /** A point behind the player that is not visible from where they stand. */
    private static Vec3d hiddenOrigin(ServerWorld world, ServerPlayerEntity player,
                                      double min, double max) {
        Random random = world.getRandom();
        for (int attempt = 0; attempt < 12; attempt++) {
            Vec3d origin = SmileSenses.behind(player, min + random.nextDouble() * (max - min),
                    (random.nextDouble() - 0.5) * 6.0, random);
            if (SmileSenses.inViewCone(player, origin, 0.4)) {
                continue;
            }
            return origin;
        }
        return SmileSenses.behind(player, max, 0.0, random);
    }
}
