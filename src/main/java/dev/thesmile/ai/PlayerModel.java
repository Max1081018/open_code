package dev.thesmile.ai;

import net.minecraft.block.BlockState;

import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.LightType;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What both of them have worked out about one player, from watching.
 * <p>
 * Not a story flag and not saved: it is rebuilt every session from what the
 * player actually does. Where they are heading and how fast; how often they spin
 * round to check behind them (and so whether creeping up from behind still
 * works); whether they are busy enough not to notice anything; whether they are
 * standing in light; and what is sneaking up on them that they have not seen.
 */
public final class PlayerModel {
    private static final Map<UUID, PlayerModel> MODELS = new HashMap<>();

    /** Held items that count as carrying light. */
    private static final Set<Item> LIGHTS = Set.of(Items.TORCH, Items.SOUL_TORCH, Items.LANTERN,
            Items.SOUL_LANTERN, Items.GLOWSTONE, Items.JACK_O_LANTERN, Items.SHROOMLIGHT, Items.SEA_LANTERN,
            Items.REDSTONE_TORCH, Items.GLOW_BERRIES, Items.LAVA_BUCKET, Items.CAMPFIRE, Items.SOUL_CAMPFIRE);

    private static final int SAMPLES = 8;
    private final Vec3d[] positions = new Vec3d[SAMPLES];
    private final long[] times = new long[SAMPLES];
    private int head;
    private int filled;

    private float lastYaw = Float.NaN;
    private long lastYawAt;
    /** Each fast turn of more than ~110 degrees adds one; it decays by itself. */
    private float paranoia;
    private int turnArounds;
    private long lastTurnAt = Long.MIN_VALUE / 2;
    private long stillSince;
    private long lastMinedAt = Long.MIN_VALUE / 2;
    /** The last block they broke, so the digging in the rock can sound like theirs. */
    @Nullable
    private BlockState lastMined;
    /** Blocks broken in the current run of digging (a pause of ten seconds ends a run). */
    private int minedRun;

    /** Package-private so the test harness can feed one a made-up path. */
    PlayerModel() {
    }

    public static PlayerModel of(ServerPlayerEntity player) {
        return MODELS.computeIfAbsent(player.getUuid(), id -> new PlayerModel());
    }

    public static void forget(UUID id) {
        MODELS.remove(id);
    }

    // ------------------------------------------------------------ watching

    /** Called every tick; samples position every five ticks and yaw every tick. */
    public void observe(ServerPlayerEntity player, long now) {
        this.observe(player.getPos(), player.getYaw(), now);
    }

    /** The same, from raw values (the test harness feeds it a path). */
    public void observe(Vec3d position, float yaw, long now) {
        if (this.filled == 0 || now - this.times[(this.head + SAMPLES - 1) % SAMPLES] >= 5) {
            Vec3d previous = this.filled == 0 ? null : this.positions[(this.head + SAMPLES - 1) % SAMPLES];
            this.positions[this.head] = position;
            this.times[this.head] = now;
            this.head = (this.head + 1) % SAMPLES;
            this.filled = Math.min(SAMPLES, this.filled + 1);
            if (previous == null || previous.squaredDistanceTo(position) > 0.04) {
                this.stillSince = now;
            }
        }
        // A spin of more than ~110 degrees inside half a second is somebody
        // checking behind them.
        if (!Float.isNaN(this.lastYaw)) {
            float turned = Math.abs(MathHelper.wrapDegrees(yaw - this.lastYaw));
            if (turned > 110.0f && now - this.lastYawAt <= 10) {
                if (now - this.lastTurnAt > 20) {
                    this.turnArounds++;
                    this.paranoia = Math.min(10.0f, this.paranoia + 1.0f);
                    this.lastTurnAt = now;
                }
                this.lastYaw = yaw;
                this.lastYawAt = now;
            } else if (now - this.lastYawAt > 10) {
                this.lastYaw = yaw;
                this.lastYawAt = now;
            }
        } else {
            this.lastYaw = yaw;
            this.lastYawAt = now;
        }
        // Paranoia fades: about one point per minute of calm.
        this.paranoia = Math.max(0.0f, this.paranoia - 1.0f / 1200.0f);
    }

    public void noteMined(long now) {
        this.noteMined(now, null);
    }

    public void noteMined(long now, @Nullable BlockState state) {
        this.minedRun = now - this.lastMinedAt > 200 ? 1 : this.minedRun + 1;
        this.lastMinedAt = now;
        if (state != null) {
            this.lastMined = state;
        }
    }

    /** What they broke last, if they broke anything in the last minute. */
    @Nullable
    public BlockState minedRecently(long now) {
        return now - this.lastMinedAt <= 1200 ? this.lastMined : null;
    }

    /** How many blocks in a row they have broken, pausing less than ten seconds between. */
    public int minedRun(long now) {
        return now - this.lastMinedAt > 200 ? 0 : this.minedRun;
    }

    /** World time of the last time they spun round. */
    public long lastTurnAt() {
        return this.lastTurnAt;
    }

    // ------------------------------------------------------------ conclusions

    /** Blocks per tick, averaged over the last couple of seconds. */
    public Vec3d velocity() {
        if (this.filled < 2) {
            return Vec3d.ZERO;
        }
        int newest = (this.head + SAMPLES - 1) % SAMPLES;
        int oldest = this.filled < SAMPLES ? 0 : this.head;
        long dt = this.times[newest] - this.times[oldest];
        if (dt <= 0) {
            return Vec3d.ZERO;
        }
        Vec3d moved = this.positions[newest].subtract(this.positions[oldest]);
        return new Vec3d(moved.x / dt, 0.0, moved.z / dt);
    }

    /** Where they will be in this many ticks if they keep going (at most three seconds ahead). */
    public Vec3d predict(Vec3d from, int ticks) {
        return from.add(this.velocity().multiply(Math.min(60, ticks)));
    }

    public boolean moving() {
        return this.velocity().horizontalLengthSquared() > 0.0025; // ~1 block a second
    }

    /** How long they have stood still, in ticks. */
    public long stillFor(long now) {
        return now - this.stillSince;
    }

    public int turnArounds() {
        return this.turnArounds;
    }

    /** 0 calm .. 10 checking behind them constantly. */
    public float paranoia() {
        return this.paranoia;
    }

    /** They have checked behind them in the last few seconds. */
    public boolean turnedRecently(long now, long within) {
        return now - this.lastTurnAt <= within;
    }

    /**
     * Too busy to notice: in a chest or furnace, asleep, digging, or staring at
     * the ground.
     */
    public boolean busy(ServerPlayerEntity player, long now) {
        return player.currentScreenHandler != player.playerScreenHandler
                || player.isSleeping()
                || now - this.lastMinedAt < 30
                || player.getPitch() > 55.0f;
    }

    /** Standing in real light, or carrying some. */
    public static boolean lit(ServerWorld world, ServerPlayerEntity player) {
        if (LIGHTS.contains(player.getMainHandStack().getItem()) || LIGHTS.contains(player.getOffHandStack().getItem())) {
            return true;
        }
        return world.getLightLevel(LightType.BLOCK, player.getBlockPos().up()) >= 11;
    }

    /** A point at the player's back, this far behind them, on their level. */
    public static Vec3d behind(ServerPlayerEntity player, double distance) {
        Vec3d look = player.getRotationVec(1.0f);
        Vec3d flat = new Vec3d(look.x, 0.0, look.z);
        if (flat.lengthSquared() < 1.0e-4) {
            flat = new Vec3d(0.0, 0.0, 1.0);
        }
        return player.getPos().subtract(flat.normalize().multiply(distance));
    }

    /** At the edge of their sight: this far away, this many degrees to one side. */
    public static Vec3d corner(ServerPlayerEntity player, double distance, double degrees) {
        Vec3d look = player.getRotationVec(1.0f);
        double yaw = Math.atan2(look.z, look.x) + Math.toRadians(degrees);
        return player.getPos().add(Math.cos(yaw) * distance, 0.0, Math.sin(yaw) * distance);
    }

    /** Is this point outside where they are looking (more than ~70 degrees off)? */
    public static boolean outOfView(ServerPlayerEntity player, Vec3d point) {
        Vec3d look = player.getRotationVec(1.0f);
        Vec3d to = point.subtract(player.getEyePos());
        if (to.lengthSquared() < 1.0e-4) {
            return false;
        }
        return look.dotProduct(to.normalize()) < 0.35;
    }

    /**
     * The most urgent thing coming for the player that they have not seen: a
     * lit creeper anywhere close, or a hostile mob behind them that is after
     * them. Null when there is nothing.
     */
    @Nullable
    public static MobEntity threat(ServerWorld world, ServerPlayerEntity player) {
        MobEntity best = null;
        double bestScore = 0.0;
        for (HostileEntity mob : world.getEntitiesByClass(HostileEntity.class,
                player.getBoundingBox().expand(12.0), Entity::isAlive)) {
            double distance = mob.distanceTo(player);
            double score;
            if (mob instanceof CreeperEntity creeper && (creeper.getFuseSpeed() > 0 || creeper.isIgnited())
                    && distance < 8.0) {
                score = 100.0 - distance;
            } else if ((mob.getTarget() == player || distance < 5.0) && outOfView(player, mob.getEyePos())) {
                score = 50.0 - distance;
            } else {
                continue;
            }
            if (score > bestScore) {
                bestScore = score;
                best = mob;
            }
        }
        return best;
    }
}
