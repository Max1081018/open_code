package dev.thesmile.ai;

import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/**
 * Everything it is allowed to know about you comes through here. There is no
 * "teleport to player" and no omniscience: if this class cannot see you, it does
 * not know where you are.
 */
public final class SmileSenses {
    private SmileSenses() {
    }

    public static double distance(Entity a, Entity b) {
        return Math.sqrt(a.squaredDistanceTo(b));
    }

    /** Is the point inside the player's field of view at all? */
    public static boolean inViewCone(ServerPlayerEntity player, Vec3d point, double threshold) {
        Vec3d eye = player.getEyePos();
        Vec3d direction = point.subtract(eye);
        double length = direction.length();
        if (length < 0.05) {
            return true;
        }
        return player.getRotationVec(1.0f).dotProduct(direction.normalize()) > threshold;
    }

    /** The player is looking straight at it, with a clear line between them. */
    public static boolean isObservedBy(ServerPlayerEntity player, Entity entity) {
        if (player.getEntityWorld() != entity.getEntityWorld()) {
            return false;
        }
        Vec3d eye = player.getEyePos();
        Vec3d center = entity.getBoundingBox().getCenter();
        double distance = eye.distanceTo(center);
        if (distance > 64.0) {
            return false;
        }
        Vec3d direction = center.subtract(eye).normalize();
        double threshold = distance < 5.0 ? 0.25 : distance < 12.0 ? 0.5 : 0.82;
        return player.getRotationVec(1.0f).dotProduct(direction) > threshold && player.canSee(entity);
    }

    /** It can see the player: right direction and an unobstructed line. */
    public static boolean entitySees(Entity entity, ServerPlayerEntity player) {
        Vec3d from = new Vec3d(entity.getX(), entity.getEyeY(), entity.getZ());
        return clearLine(entity.getWorld(), from, player.getEyePos(), entity);
    }

    /**
     * Marches the line instead of casting a ray, so it works with or without a
     * context entity and never needs a shape context to be on the server.
     */
    public static boolean clearLine(World world, Vec3d from, Vec3d to, @Nullable Entity context) {
        Vec3d delta = to.subtract(from);
        double distance = delta.length();
        if (distance < 0.001) {
            return true;
        }
        Vec3d step = delta.multiply(1.0 / distance);
        for (double travelled = 0.0; travelled < distance; travelled += 0.4) {
            BlockPos pos = BlockPos.ofFloored(from.add(step.multiply(travelled)));
            if (!world.getBlockState(pos).getCollisionShape(world, pos).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** The first block that blocks a line, or null if the line is clear. */
    @Nullable
    public static BlockPos firstBlocking(World world, Vec3d from, Vec3d to) {
        Vec3d delta = to.subtract(from);
        double distance = delta.length();
        if (distance < 0.001) {
            return null;
        }
        Vec3d step = delta.multiply(1.0 / distance);
        for (double travelled = 0.0; travelled < distance; travelled += 0.4) {
            BlockPos pos = BlockPos.ofFloored(from.add(step.multiply(travelled)));
            if (!world.getBlockState(pos).getCollisionShape(world, pos).isEmpty()) {
                return pos.toImmutable();
            }
        }
        return null;
    }

    /** A roof over the player's head. People feel safe in here. They are not. */
    public static boolean isSheltered(World world, BlockPos pos) {
        for (int dy = 2; dy <= 8; dy++) {
            BlockPos above = pos.up(dy);
            if (world.getBlockState(above).isSolidBlock(world, above)) {
                return true;
            }
        }
        return world.getLightLevel(LightType.SKY, pos.up(4)) < 8;
    }

    public static int blockLight(World world, BlockPos pos) {
        return world.getLightLevel(LightType.BLOCK, pos);
    }

    public static boolean isDark(World world, BlockPos pos) {
        return world.getLightLevel(LightType.BLOCK, pos) < 8;
    }

    /**
     * Genuinely below the surface: low sky light, low block light, below sea level.
     * A player standing in a lit tunnel is underground; a player on a mountain is not.
     */
    public static boolean isUnderground(World world, BlockPos pos) {
        if (pos.getY() > 58) {
            return false;
        }
        if (world.getLightLevel(LightType.SKY, pos.up()) > 4) {
            return false;
        }
        return world.getLightLevel(LightType.BLOCK, pos) < 10;
    }

    /** Night, or underground. Daylight is still a place it does not like. */
    public static boolean isNightOrDeep(World world, BlockPos pos) {
        return !world.isDay() || pos.getY() < 52;
    }

    /** How much noise the player is making right now, 0..1. */
    public static float noise(ServerPlayerEntity player) {
        Vec3d velocity = player.getVelocity();
        double speed = Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
        float noise = (float) Math.min(1.0, speed * 3.0);
        if (player.isSneaking()) {
            noise *= 0.15f;
        } else if (player.isSprinting()) {
            noise = Math.min(1.0f, noise + 0.3f);
        }
        if (player.isOnGround()) {
            noise *= 0.8f;
        }
        return noise;
    }

    public static boolean isAlone(ServerWorld world, ServerPlayerEntity player, double range) {
        for (ServerPlayerEntity other : world.getPlayers()) {
            if (other == player || !other.isAlive() || other.isSpectator()) {
                continue;
            }
            if (other.squaredDistanceTo(player) <= range * range) {
                return false;
            }
        }
        return true;
    }

    public static boolean isStandable(World world, BlockPos pos) {
        if (pos.getY() < world.getBottomY() + 2 || pos.getY() > world.getTopY() - 2) {
            return false;
        }
        BlockPos below = pos.down();
        if (!world.getBlockState(below).isSolidBlock(world, below)) {
            return false;
        }
        if (!world.getFluidState(pos).isEmpty() || !world.getFluidState(pos.up()).isEmpty()) {
            return false;
        }
        return world.getBlockState(pos).getCollisionShape(world, pos).isEmpty()
                && world.getBlockState(pos.up()).getCollisionShape(world, pos.up()).isEmpty();
    }

    /**
     * A place it can stand and watch from: far enough to be a shape rather than a
     * face, with a clear line to the player, and outside where the player is
     * currently looking.
     */
    @Nullable
    public static BlockPos findVantage(ServerWorld world, ServerPlayerEntity player, Entity self,
                                       double minDistance, double maxDistance) {
        Random random = world.getRandom();
        Vec3d eye = player.getEyePos();
        for (int attempt = 0; attempt < 32; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = minDistance + random.nextDouble() * Math.max(0.6, maxDistance - minDistance);
            int x = MathHelper.floor(player.getX() + Math.cos(angle) * radius);
            int z = MathHelper.floor(player.getZ() + Math.sin(angle) * radius);
            if (world.isChunkLoaded(x >> 4, z >> 4) == false) {
                continue;
            }
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (Math.abs(y - player.getY()) > 14) {
                continue;
            }
            BlockPos feet = new BlockPos(x, y, z);
            if (!isStandable(world, feet)) {
                continue;
            }
            Vec3d candidate = new Vec3d(x + 0.5, y + 1.2, z + 0.5);
            if (inViewCone(player, candidate, 0.6)) {
                continue;
            }
            if (!clearLine(world, eye, candidate, self)) {
                continue;
            }
            return feet;
        }
        return null;
    }

    /**
     * A place the player cannot see: for leaving, for arriving, for the moments
     * where it should already have been standing there.
     */
    @Nullable
    public static BlockPos findHiddenSpot(ServerWorld world, ServerPlayerEntity player, Entity self,
                                          double minDistance, double maxDistance) {
        Random random = world.getRandom();
        Vec3d eye = player.getEyePos();
        for (int attempt = 0; attempt < 32; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = minDistance + random.nextDouble() * Math.max(0.6, maxDistance - minDistance);
            int x = MathHelper.floor(player.getX() + Math.cos(angle) * radius);
            int z = MathHelper.floor(player.getZ() + Math.sin(angle) * radius);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (Math.abs(y - player.getY()) > 16) {
                continue;
            }
            BlockPos feet = new BlockPos(x, y, z);
            if (!isStandable(world, feet)) {
                continue;
            }
            Vec3d candidate = new Vec3d(x + 0.5, y + 1.2, z + 0.5);
            if (inViewCone(player, candidate, 0.35)) {
                continue;
            }
            if (clearLine(world, eye, candidate, self)) {
                continue;
            }
            return feet;
        }
        return null;
    }

    /** A point that sits between it and the player, at a chosen distance. */
    public static Vec3d between(Entity self, ServerPlayerEntity player, double distanceFromPlayer) {
        Vec3d toSelf = new Vec3d(self.getX() - player.getX(), 0.0, self.getZ() - player.getZ());
        if (toSelf.lengthSquared() < 0.01) {
            toSelf = new Vec3d(1.0, 0.0, 0.0);
        }
        Vec3d direction = toSelf.normalize();
        return new Vec3d(player.getX() + direction.x * distanceFromPlayer,
                player.getY(), player.getZ() + direction.z * distanceFromPlayer);
    }

    /** A point behind the player, where a sound would come from. */
    public static Vec3d behind(ServerPlayerEntity player, double distance, double sideways, Random random) {
        Vec3d look = player.getRotationVec(1.0f);
        Vec3d flat = new Vec3d(look.x, 0.0, look.z);
        if (flat.lengthSquared() < 0.01) {
            flat = new Vec3d(0.0, 0.0, 1.0);
        }
        flat = flat.normalize();
        Vec3d side = new Vec3d(-flat.z, 0.0, flat.x);
        double jitter = (random.nextDouble() - 0.5) * 0.9;
        Vec3d offset = flat.multiply(-distance)
                .add(side.multiply(sideways + jitter));
        return new Vec3d(player.getX() + offset.x, player.getY() + 0.2, player.getZ() + offset.z);
    }
}
