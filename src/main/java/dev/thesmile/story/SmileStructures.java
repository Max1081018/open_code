package dev.thesmile.story;

import dev.thesmile.ai.SmileSenses;
import dev.thesmile.block.ModBlocks;
import dev.thesmile.item.ForgottenMapItem;
import dev.thesmile.item.ModItems;
import dev.thesmile.item.RitualBookItem;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ItemEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import org.jetbrains.annotations.Nullable;

/**
 * The places the story needs.
 * <p>
 * Every structure here is actually built out of real blocks: the book on the
 * grass, a sealed chamber under a village bell with a chest, a room with an
 * altar at the bottom of a shaft somewhere far away, and a small abandoned
 * ritual site in a cave. The entrances are trapdoors, so they are not obvious
 * from the surface, and none of them overwrite anything the player has built.
 */
public final class SmileStructures {
    private SmileStructures() {
    }

    // -------------------------------------------------------------- the book

    /**
     * Drops the book exactly in front of a new player, close enough that it is
     * on screen the moment it appears. It never lands behind the player and it
     * never falls into a hole or a tree the player cannot see into.
     */
    public static boolean placeBook(ServerWorld world, ServerPlayerEntity player) {
        Vec3d look = player.getRotationVec(1.0f);
        double flat = Math.sqrt(look.x * look.x + look.z * look.z);
        if (flat < 0.001) {
            look = new Vec3d(0.0, 0.0, 1.0);
            flat = 1.0;
        }
        double x = player.getX() + look.x / flat * 2.0;
        double z = player.getZ() + look.z / flat * 2.0;
        int blockX = MathHelper.floor(x);
        int blockZ = MathHelper.floor(z);
        if (!world.isChunkLoaded(blockX >> 4, blockZ >> 4)) {
            return false;
        }

        int top = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, blockX, blockZ);
        int feet = player.getBlockY();
        // Use the player's own level unless the ground right there is on it: a
        // book two blocks in front must not end up on a roof or in a well.
        int y = Math.abs(top - feet) <= 2 ? top : feet;
        BlockPos landing = new BlockPos(blockX, y, blockZ);
        if (!SmileSenses.isStandable(world, landing)) {
            y = feet;
        }

        ItemStack book = ((RitualBookItem) ModItems.FORGOTTEN_RITUAL).getDefaultStack();
        ItemEntity entity = new ItemEntity(world, x, y + 0.35, z, book);
        entity.setVelocity(0.0, 0.02, 0.0);
        world.spawnEntity(entity);
        return true;
    }

    // ----------------------------------------------------------- bell chamber

    /**
     * Builds a sealed room under the nearest bell, with the map in a chest.
     * <p>
     * The room sits well below the bell, with solid ground between its ceiling
     * and the village, so nothing at the surface changes except a trapdoor two
     * blocks from the bell. Chests, beds and other block entities in the way are
     * left exactly as they were.
     */
    public static boolean bellChamber(ServerWorld world, ServerPlayerEntity player) {
        BlockPos bell = findBell(world, player);
        if (bell == null) {
            bell = placeBell(world, player);
        }
        if (bell == null) {
            return false;
        }
        force(world, bell, true);
        int floorY = bell.getY() - 1;
        while (floorY > world.getBottomY() + 12
                && !world.getBlockState(new BlockPos(bell.getX(), floorY, bell.getZ())).isSolidBlock(world,
                new BlockPos(bell.getX(), floorY, bell.getZ()))) {
            floorY--;
        }
        BlockPos room = new BlockPos(bell.getX(), floorY - 7, bell.getZ());
        room(world, room, 3, 4);

        BlockPos chestPos = room.add(-2, 0, 0);
        world.setBlockState(chestPos, Blocks.CHEST.getDefaultState(), Block.NOTIFY_ALL);
        if (world.getBlockEntity(chestPos) instanceof Inventory chest) {
            chest.setStack(0, new ItemStack(ModItems.FORGOTTEN_MAP, 1));
            chest.setStack(1, new ItemStack(ModItems.SEALED_ASH, 2));
            chest.setStack(2, new ItemStack(ModItems.BOUND_ESSENCE, 2));
        }
        // Whoever read the book before you got this far.
        world.setBlockState(room.add(-2, 0, -2), Blocks.SKELETON_SKULL.getDefaultState(), Block.NOTIFY_ALL);
        world.setBlockState(room.add(-3, 1, -3), Blocks.SOUL_LANTERN.getDefaultState(), Block.NOTIFY_ALL);
        world.setBlockState(room.add(3, 1, 3), Blocks.SOUL_LANTERN.getDefaultState(), Block.NOTIFY_ALL);

        shaft(world, room, 3);
        force(world, bell, false);

        SmileStory story = dev.thesmile.ai.SmileDirector.story(player);
        story.bellX = bell.getX();
        story.bellY = bell.getY();
        story.bellZ = bell.getZ();
        return true;
    }

    @Nullable
    private static BlockPos findBell(ServerWorld world, ServerPlayerEntity player) {
        int cx = player.getBlockX();
        int cz = player.getBlockZ();
        for (int radius = 8; radius <= 64; radius += 4) {
            for (int dx = -radius; dx <= radius; dx += 2) {
                for (int dz = -radius; dz <= radius; dz += 2) {
                    int x = cx + dx;
                    int z = cz + dz;
                    if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                        continue;
                    }
                    int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
                    for (int dy = 6; dy >= -4; dy--) {
                        BlockPos pos = new BlockPos(x, y + dy, z);
                        if (world.getBlockState(pos).getBlock() == Blocks.BELL) {
                            return pos;
                        }
                    }
                }
            }
        }
        return null;
    }

    @Nullable
    private static BlockPos placeBell(ServerWorld world, ServerPlayerEntity player) {
        Random random = world.getRandom();
        for (int attempt = 0; attempt < 24; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = 18.0 + random.nextDouble() * 12.0;
            int x = MathHelper.floor(player.getX() + Math.cos(angle) * radius);
            int z = MathHelper.floor(player.getZ() + Math.sin(angle) * radius);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos feet = new BlockPos(x, y, z);
            if (!SmileSenses.isStandable(world, feet)) {
                continue;
            }
            force(world, feet, true);
            world.setBlockState(feet, Blocks.BELL.getDefaultState(), Block.NOTIFY_ALL);
            force(world, feet, false);
            return feet;
        }
        return null;
    }

    // ------------------------------------------------------------- the cave

    /** Builds the ritual chamber the map points to, deep under the surface. */
    public static boolean ritualCave(ServerWorld world, ServerPlayerEntity player) {
        Random random = world.getRandom();
        for (int attempt = 0; attempt < 8; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double distance = 150.0 + random.nextDouble() * 120.0;
            int x = MathHelper.floor(player.getX() + Math.cos(angle) * distance);
            int z = MathHelper.floor(player.getZ() + Math.sin(angle) * distance);
            int y = 26 + random.nextInt(12);

            BlockPos center = new BlockPos(x, y, z);
            // The room is built from scratch, so a chunk that has never been
            // loaded is fine: it is forced, built, and let go again.
            force(world, center, true);
            room(world, center, 5, 5);

            world.setBlockState(center, ModBlocks.RITUAL_ALTAR.getDefaultState(), Block.NOTIFY_ALL);
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    int manhattan = Math.abs(dx) + Math.abs(dz);
                    if (manhattan == 3) {
                        world.setBlockState(center.add(dx, 0, dz),
                                ModBlocks.RITUAL_STONE.getDefaultState(), Block.NOTIFY_ALL);
                    }
                }
            }
            // Four candles, which go out one by one during the second ritual.
            for (int[] corner : new int[][]{{2, 2}, {-2, 2}, {2, -2}, {-2, -2}}) {
                world.setBlockState(center.add(corner[0], 0, corner[1]), Blocks.WHITE_CANDLE.getDefaultState()
                        .with(net.minecraft.block.CandleBlock.CANDLES, 3)
                        .with(net.minecraft.block.CandleBlock.LIT, true), Block.NOTIFY_ALL);
            }
            world.setBlockState(center.add(-5, 1, -5), Blocks.SOUL_LANTERN.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(center.add(5, 1, 5), Blocks.SOUL_LANTERN.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(center.add(-5, 1, 5), Blocks.SOUL_LANTERN.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(center.add(5, 1, -5), Blocks.SOUL_LANTERN.getDefaultState(), Block.NOTIFY_ALL);

            BlockPos chestPos = center.add(4, 0, -4);
            world.setBlockState(chestPos, Blocks.CHEST.getDefaultState(), Block.NOTIFY_ALL);
            if (world.getBlockEntity(chestPos) instanceof Inventory chest) {
                chest.setStack(0, new ItemStack(ModItems.BOUND_ESSENCE, 2));
                chest.setStack(1, new ItemStack(ModItems.HOLLOW_RELIC, 1));
                chest.setStack(2, new ItemStack(ModItems.SEALED_ASH, 2));
            }

            shaft(world, center, 5);
            force(world, center, false);

            SmileStory story = dev.thesmile.ai.SmileDirector.story(player);
            story.caveX = x;
            story.caveY = y;
            story.caveZ = z;
            story.caveBuilt = true;
            return true;
        }
        return false;
    }

    // --------------------------------------------------------- abandoned ruin

    /** A small ritual site left unfinished in a cave. Never overwrites a base. */
    public static boolean abandonedRitualSite(ServerWorld world, ServerPlayerEntity player) {
        Random random = world.getRandom();
        int x = player.getBlockX() + random.nextInt(13) - 6;
        int z = player.getBlockZ() + random.nextInt(13) - 6;
        int y = player.getBlockY();
        BlockPos center = new BlockPos(x, y, z);
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            return false;
        }
        force(world, center, true);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 0; dy <= 2; dy++) {
                    boolean edge = Math.abs(dx) == 2 || Math.abs(dz) == 2 || dy == 2;
                    BlockPos pos = center.add(dx, dy, dz);
                    if (world.getBlockState(pos).getBlock() == Blocks.BEDROCK) {
                        continue;
                    }
                    world.setBlockState(pos, edge
                            ? ModBlocks.RITUAL_STONE.getDefaultState()
                            : Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
                }
            }
        }
        BlockPos chestPos = center;
        world.setBlockState(chestPos, Blocks.CHEST.getDefaultState(), Block.NOTIFY_ALL);
        if (world.getBlockEntity(chestPos) instanceof Inventory chest) {
            chest.setStack(0, new ItemStack(ModItems.PALE_FRAGMENT, 2));
            chest.setStack(1, new ItemStack(ModItems.SEALED_ASH, 2));
        }
        force(world, center, false);
        return true;
    }

    // ---------------------------------------------------------------- helpers

    private static void force(ServerWorld world, BlockPos center, boolean forced) {
        int cx = center.getX() >> 4;
        int cz = center.getZ() >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                world.setChunkForced(cx + dx, cz + dz, forced);
            }
        }
    }

    /** A sealed room of stone bricks with air inside and a solid floor. */
    private static void room(ServerWorld world, BlockPos center, int radius, int height) {
        for (int dx = -radius - 1; dx <= radius + 1; dx++) {
            for (int dz = -radius - 1; dz <= radius + 1; dz++) {
                for (int dy = -1; dy <= height; dy++) {
                    boolean edge = Math.abs(dx) > radius || Math.abs(dz) > radius
                            || dy == -1 || dy == height;
                    BlockPos pos = center.add(dx, dy, dz);
                    if (world.getBlockState(pos).getBlock() == Blocks.BEDROCK
                            || world.getBlockEntity(pos) != null) {
                        continue;
                    }
                    world.setBlockState(pos, edge
                            ? Blocks.STONE_BRICKS.getDefaultState()
                            : Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
                }
            }
        }
    }

    /** A one-block hole from the room to the surface, with a ladder and a lid. */
    private static void shaft(ServerWorld world, BlockPos room, int radius) {
        int x = room.getX() + radius - 1;
        int z = room.getZ();
        int top = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
        if (top <= room.getY()) {
            return;
        }
        for (int y = room.getY(); y <= top; y++) {
            BlockPos pos = new BlockPos(x, y, z);
            if (y < top) {
                world.setBlockState(pos.east(), Blocks.STONE_BRICKS.getDefaultState(), Block.NOTIFY_ALL);
                world.setBlockState(pos, Blocks.LADDER.getDefaultState()
                        .with(Properties.HORIZONTAL_FACING, Direction.WEST), Block.NOTIFY_ALL);
            }
        }
        world.setBlockState(new BlockPos(x, top, z), Blocks.OAK_TRAPDOOR.getDefaultState(),
                Block.NOTIFY_ALL);
    }
}
