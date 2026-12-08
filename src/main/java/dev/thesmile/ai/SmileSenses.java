package dev.thesmile.ai;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;
import net.minecraft.util.shape.VoxelShape;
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
     * Genuinely below the surface: below sea level, with a thick roof of terrain
     * overhead (or no sky light reaching in), and not brightly lit. A player in a
     * cave whose only opening is a ladder shaft is underground even though sky
     * light leaks down the shaft; a player at the bottom of an open ravine is not.
     */
    public static boolean isUnderground(World world, BlockPos pos) {
        if (pos.getY() > 58) {
            return false;
        }
        int surface = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
        boolean roofed = surface - pos.getY() > 10;
        if (!roofed && world.getLightLevel(LightType.SKY, pos.up()) > 4) {
            return false;
        }
        return world.getLightLevel(LightType.BLOCK, pos) < 10;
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

    /**
     * Is every chunk within this many blocks of a position loaded? Reading a block
     * in a chunk that is not loaded makes the server load it from disk there and
     * then, which is a stutter on a phone.
     */
    public static boolean areaLoaded(World world, BlockPos center, int radius) {
        for (int cx = (center.getX() - radius) >> 4; cx <= (center.getX() + radius) >> 4; cx++) {
            for (int cz = (center.getZ() - radius) >> 4; cz <= (center.getZ() + radius) >> 4; cz++) {
                if (!world.isChunkLoaded(cx, cz)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Room for a body with its feet in this block: something to stand on, open
     * at body and head height, no water or lava, and nothing that would burn it,
     * hold it or carry it off. A carpet or thin snow under its feet is fine.
     */
    public static boolean isStandable(World world, BlockPos pos) {
        if (pos.getY() < world.getBottomY() + 2 || pos.getY() > world.getTopY() - 2) {
            return false;
        }
        if (!isOpen(world, pos.up())) {
            return false;
        }
        BlockState feet = world.getBlockState(pos);
        if (isThinCover(world, pos, feet)) {
            return true;
        }
        return isOpen(world, pos) && isFloor(world, pos.down());
    }

    /** Nothing solid here, no fluid, and nothing a body should not stand in. */
    public static boolean isOpen(World world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.getCollisionShape(world, pos).isEmpty() && state.getFluidState().isEmpty()
                && !state.isIn(BlockTags.FIRE) && !state.isIn(BlockTags.PORTALS)
                && !state.isOf(Blocks.COBWEB) && !state.isOf(Blocks.SWEET_BERRY_BUSH)
                && !state.isOf(Blocks.POWDER_SNOW) && !state.isOf(Blocks.WITHER_ROSE);
    }

    /**
     * Something to stand on top of: a full block, or the top of a path, farmland,
     * a slab or a stair. Leaves, fences, panes and the like do not count.
     */
    public static boolean isFloor(World world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (state.isIn(BlockTags.LEAVES)) {
            return false;
        }
        return state.isSolidBlock(world, pos) || state.isSideSolidFullSquare(world, pos, Direction.UP)
                || state.isIn(BlockTags.SLABS) || state.isIn(BlockTags.STAIRS)
                || state.isOf(Blocks.DIRT_PATH) || state.isOf(Blocks.FARMLAND)
                || state.isOf(Blocks.SOUL_SAND) || state.isOf(Blocks.MUD);
    }

    /** A carpet or a thin layer of snow, lying on something solid: you stand on top of it. */
    private static boolean isThinCover(World world, BlockPos pos, BlockState state) {
        if (!state.isIn(BlockTags.WOOL_CARPETS) && !state.isOf(Blocks.MOSS_CARPET) && !state.isOf(Blocks.SNOW)) {
            return false;
        }
        if (!state.getFluidState().isEmpty()) {
            return false;
        }
        VoxelShape shape = state.getCollisionShape(world, pos);
        return (shape.isEmpty() || shape.getMax(Direction.Axis.Y) <= 0.2) && isFloor(world, pos.down());
    }

    /** The height a body standing with its feet in this block actually stands at. */
    public static double standingY(World world, BlockPos feet) {
        VoxelShape shape = world.getBlockState(feet).getCollisionShape(world, feet);
        return feet.getY() + (shape.isEmpty() ? 0.0 : Math.max(0.0, Math.min(1.0, shape.getMax(Direction.Axis.Y))));
    }

    /**
     * The floor nearest to a height in one column. On the surface this is the
     * top of the terrain; underground (or when {@code underground} is set) it
     * scans the column around the reference height instead, so a cave, a mine
     * or a tunnel gets the same treatment as a forest.
     */
    @Nullable
    public static BlockPos floorAt(ServerWorld world, int x, int z, int referenceY, boolean underground) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            return null;
        }
        if (!underground) {
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (Math.abs(y - referenceY) <= 14) {
                BlockPos feet = new BlockPos(x, y, z);
                if (isStandable(world, feet)) {
                    return feet;
                }
            }
        }
        for (int offset = 0; offset <= 6; offset++) {
            for (int sign = -1; sign <= 1; sign += 2) {
                BlockPos feet = new BlockPos(x, referenceY + offset * sign, z);
                if (isStandable(world, feet)) {
                    return feet;
                }
                if (offset == 0) {
                    break;
                }
            }
        }
        return null;
    }

    /** Should searches around this player look in their cave rather than on the surface? */
    public static boolean searchBelow(ServerWorld world, ServerPlayerEntity player) {
        BlockPos pos = player.getBlockPos();
        int top = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
        return top - pos.getY() > 4 || isUnderground(world, pos);
    }

    /**
     * A place it can stand and watch from: far enough to be a shape rather than a
     * face, with a clear line to the player, and outside where the player is
     * currently looking.
     */
    @Nullable
    public static BlockPos findVantage(ServerWorld world, ServerPlayerEntity player, Entity self,
                                       double minDistance, double maxDistance) {
        return findSpot(world, player, minDistance, maxDistance, 0.6, true);
    }

    /**
     * A place the player cannot see: for leaving, for arriving, for the moments
     * where it should already have been standing there.
     */
    @Nullable
    public static BlockPos findHiddenSpot(ServerWorld world, ServerPlayerEntity player, Entity self,
                                          double minDistance, double maxDistance) {
        return findSpot(world, player, minDistance, maxDistance, 0.35, false);
    }

    /** A spot in plain sight, inside the player's view: for being seen on purpose. */
    @Nullable
    public static BlockPos findVisibleSpot(ServerWorld world, ServerPlayerEntity player,
                                           double minDistance, double maxDistance) {
        Random random = world.getRandom();
        boolean below = searchBelow(world, player);
        Vec3d eye = player.getEyePos();
        Vec3d look = player.getRotationVec(1.0f);
        double yaw = Math.atan2(look.z, look.x);
        for (int attempt = 0; attempt < 32; attempt++) {
            double angle = yaw + (random.nextDouble() - 0.5) * 0.9;
            double radius = minDistance + random.nextDouble() * Math.max(0.6, maxDistance - minDistance);
            int x = MathHelper.floor(player.getX() + Math.cos(angle) * radius);
            int z = MathHelper.floor(player.getZ() + Math.sin(angle) * radius);
            BlockPos feet = floorAt(world, x, z, player.getBlockY(), below);
            if (feet == null) {
                continue;
            }
            Vec3d candidate = new Vec3d(x + 0.5, feet.getY() + 1.2, z + 0.5);
            if (clearLine(world, eye, candidate, null)) {
                return feet;
            }
        }
        return null;
    }

    private static BlockPos findSpot(ServerWorld world, ServerPlayerEntity player, double minDistance,
                                     double maxDistance, double cone, boolean wantLine) {
        Random random = world.getRandom();
        boolean below = searchBelow(world, player);
        Vec3d eye = player.getEyePos();
        // Random first, so it is never in the same place twice...
        for (int attempt = 0; attempt < 40; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = minDistance + random.nextDouble() * Math.max(0.6, maxDistance - minDistance);
            BlockPos feet = spotAt(world, player, eye, angle, radius, below, cone, wantLine);
            if (feet != null) {
                return feet;
            }
        }
        // ...then a sweep, because in a narrow tunnel the only good places are a
        // sliver of the circle that random tries keep missing.
        double offset = random.nextDouble() * Math.PI * 2.0;
        for (int ring = 0; ring < 3; ring++) {
            double radius = minDistance + (maxDistance - minDistance) * (ring + 0.5) / 3.0;
            for (int step = 0; step < 64; step++) {
                double angle = offset + step * Math.PI * 2.0 / 64.0;
                BlockPos feet = spotAt(world, player, eye, angle, radius, below, cone, wantLine);
                if (feet != null) {
                    return feet;
                }
            }
        }
        return null;
    }

    @Nullable
    private static BlockPos spotAt(ServerWorld world, ServerPlayerEntity player, Vec3d eye, double angle,
                                   double radius, boolean below, double cone, boolean wantLine) {
        int x = MathHelper.floor(player.getX() + Math.cos(angle) * radius);
        int z = MathHelper.floor(player.getZ() + Math.sin(angle) * radius);
        BlockPos feet = floorAt(world, x, z, player.getBlockY(), below);
        if (feet == null) {
            return null;
        }
        Vec3d candidate = new Vec3d(x + 0.5, feet.getY() + 1.2, z + 0.5);
        if (inViewCone(player, candidate, cone)) {
            return null;
        }
        if (clearLine(world, eye, candidate, null) != wantLine) {
            return null;
        }
        return feet;
    }

    /**
     * The far end of whatever the player is looking down: walks the look
     * direction until the line is blocked and returns the last floor that is
     * still in sight. This is how something ends up standing at the end of a
     * tunnel.
     */
    @Nullable
    public static BlockPos findAlongLook(ServerWorld world, ServerPlayerEntity player,
                                         double minDistance, double maxDistance) {
        Vec3d eye = player.getEyePos();
        Vec3d look = player.getRotationVec(1.0f);
        Vec3d flat = new Vec3d(look.x, 0.0, look.z);
        if (flat.lengthSquared() < 0.01) {
            return null;
        }
        flat = flat.normalize();
        BlockPos best = null;
        for (double distance = minDistance; distance <= maxDistance; distance += 1.0) {
            Vec3d point = eye.add(flat.multiply(distance));
            BlockPos feet = floorAt(world, MathHelper.floor(point.x), MathHelper.floor(point.z),
                    player.getBlockY(), true);
            if (feet == null) {
                continue;
            }
            if (!clearLine(world, eye, Vec3d.ofCenter(feet).add(0.0, 0.7, 0.0), null)) {
                break;
            }
            best = feet;
        }
        return best;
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
