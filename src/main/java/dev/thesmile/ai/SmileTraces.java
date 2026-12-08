package dev.thesmile.ai;

import dev.thesmile.TheSmile;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Every change the entities make to the world, and how to undo it.
 * <p>
 * Nothing they do is griefing: a door left open, a torch burning the wrong
 * colour, a candle where there was none, a sign. Each change is recorded with
 * what was there before and is put back after a while, but only if the block is
 * still exactly what they left: if the player has already dealt with it, it is
 * theirs. Containers and other block entities are never touched (signs that
 * they placed themselves are the one exception, and those are removed outright).
 * The list is saved with the world, so a change is undone even after a restart.
 */
public final class SmileTraces {
    /** One change. Public fields so the director can save it with Gson. */
    public static final class Trace {
        public String dimension;
        public int x;
        public int y;
        public int z;
        /** "block" (put the old state back) or "door" (close it again). */
        public String kind;
        public String original;
        public String placed;
        public long restoreAt;
    }

    /** Changes still waiting for their time: nothing more is changed while there are this many. */
    private static final int MAX_WAITING = 96;
    /**
     * Changes whose time has come while their chunk wasn't loaded wait for the player
     * to come back, which may be never. Past this many in all, the oldest of those is
     * put back at once, loading its chunk to do it.
     */
    private static final int MAX_KEPT = 1024;
    private static final List<Trace> TRACES = new ArrayList<>();

    private SmileTraces() {
    }

    public static List<Trace> all() {
        return TRACES;
    }

    public static void load(List<Trace> stored) {
        TRACES.clear();
        if (stored != null) {
            TRACES.addAll(stored);
        }
    }

    public static int size() {
        return TRACES.size();
    }

    /** Is there room to record one more change? Nothing is changed that could not be put back. */
    public static boolean hasRoom(ServerWorld world) {
        long now = world.getTime();
        int waiting = 0;
        for (Trace trace : TRACES) {
            if (trace.restoreAt > now && ++waiting >= MAX_WAITING) {
                return false;
            }
        }
        return true;
    }

    /** Keeps the whole list under {@link #MAX_KEPT} by putting the oldest overdue change back now. */
    private static void makeRoom(ServerWorld world) {
        long now = world.getTime();
        Iterator<Trace> iterator = TRACES.iterator();
        while (TRACES.size() >= MAX_KEPT && iterator.hasNext()) {
            Trace trace = iterator.next();
            if (trace.restoreAt > now) {
                continue;
            }
            Identifier id = Identifier.tryParse(trace.dimension == null ? "" : trace.dimension);
            ServerWorld home = id == null ? null
                    : world.getServer().getWorld(RegistryKey.of(RegistryKeys.WORLD, id));
            if (home != null) {
                undo(home, new BlockPos(trace.x, trace.y, trace.z), trace);
            }
            iterator.remove();
        }
    }

    /** May this block be changed at all? Containers, beds and other block entities may not. */
    public static boolean editable(ServerWorld world, BlockPos pos) {
        BlockEntity entity = world.getBlockEntity(pos);
        return entity == null && world.getBlockState(pos).getBlock() != Blocks.BEDROCK;
    }

    /** Replaces one block, remembering what was there. Returns false if it was refused. */
    public static boolean place(ServerWorld world, BlockPos pos, BlockState state, long duration) {
        if (!hasRoom(world) || !editable(world, pos) || isTraced(world, pos)) {
            return false;
        }
        makeRoom(world);
        BlockState before = world.getBlockState(pos);
        if (!world.setBlockState(pos, state, Block.NOTIFY_ALL)) {
            return false;
        }
        Trace trace = trace(world, pos, "block", duration);
        trace.original = NbtHelper.fromBlockState(before).toString();
        trace.placed = NbtHelper.fromBlockState(state).toString();
        TRACES.add(trace);
        return true;
    }

    /**
     * Records a sign that was just placed by {@link SmileSigns}, so it is removed
     * later. Returns false if there was no room to record it (the caller then
     * takes the sign away again at once).
     */
    public static boolean noteSign(ServerWorld world, BlockPos pos, BlockState original, long duration) {
        if (!hasRoom(world)) {
            return false;
        }
        makeRoom(world);
        Trace trace = trace(world, pos, "block", duration);
        trace.original = NbtHelper.fromBlockState(original).toString();
        trace.placed = NbtHelper.fromBlockState(world.getBlockState(pos)).toString();
        TRACES.add(trace);
        return true;
    }

    /** Opens a closed door and closes it again later, if nobody else has. */
    public static boolean openDoor(ServerWorld world, BlockPos pos, long duration) {
        BlockState state = world.getBlockState(pos);
        if (!(state.getBlock() instanceof DoorBlock door) || door.isOpen(state)
                || !hasRoom(world) || isTraced(world, pos)) {
            return false;
        }
        makeRoom(world);
        door.setOpen(null, world, state, pos, true);
        TRACES.add(trace(world, pos, "door", duration));
        return true;
    }

    public static boolean isTraced(ServerWorld world, BlockPos pos) {
        String dimension = world.getRegistryKey().getValue().toString();
        for (Trace trace : TRACES) {
            if (trace.x == pos.getX() && trace.y == pos.getY() && trace.z == pos.getZ()
                    && dimension.equals(trace.dimension)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Undoes the change at this block now instead of later. Returns false if
     * there is no change of theirs there or its chunk is not loaded.
     */
    public static boolean undoNow(ServerWorld world, BlockPos pos) {
        if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
            return false;
        }
        String dimension = world.getRegistryKey().getValue().toString();
        Iterator<Trace> iterator = TRACES.iterator();
        while (iterator.hasNext()) {
            Trace trace = iterator.next();
            if (trace.x == pos.getX() && trace.y == pos.getY() && trace.z == pos.getZ()
                    && dimension.equals(trace.dimension)) {
                undo(world, pos, trace);
                iterator.remove();
                return true;
            }
        }
        return false;
    }

    /** Undoes whatever is due in this world. Cheap: runs every few seconds. */
    public static void tick(ServerWorld world, boolean everything) {
        if (TRACES.isEmpty()) {
            return;
        }
        String dimension = world.getRegistryKey().getValue().toString();
        long now = world.getTime();
        Iterator<Trace> iterator = TRACES.iterator();
        while (iterator.hasNext()) {
            Trace trace = iterator.next();
            if (!dimension.equals(trace.dimension) || (!everything && trace.restoreAt > now)) {
                continue;
            }
            BlockPos pos = new BlockPos(trace.x, trace.y, trace.z);
            if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
                continue; // undone the next time the chunk is loaded
            }
            undo(world, pos, trace);
            iterator.remove();
        }
    }

    private static void undo(ServerWorld world, BlockPos pos, Trace trace) {
        BlockState current = world.getBlockState(pos);
        try {
            if ("door".equals(trace.kind)) {
                if (current.getBlock() instanceof DoorBlock door && current.contains(Properties.OPEN)
                        && door.isOpen(current)) {
                    door.setOpen(null, world, current, pos, false);
                }
                return;
            }
            BlockState placed = NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(),
                    StringNbtReader.parse(trace.placed));
            if (current.getBlock() != placed.getBlock()) {
                return; // the player has already changed it; leave it alone
            }
            BlockState original = NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(),
                    StringNbtReader.parse(trace.original));
            if (world.getBlockEntity(pos) instanceof SignBlockEntity sign) {
                if (!sign.isWaxed()) {
                    return; // the player put up a sign of their own here; leave it alone
                }
                world.removeBlockEntity(pos);
            }
            if (original.canPlaceAt(world, pos)) {
                world.setBlockState(pos, original, Block.NOTIFY_ALL);
            } else {
                // What it hung on or stood on is gone (a torch on a wall the player took down):
                // it drops, the way it would have if it had been there.
                world.setBlockState(pos, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
                Block.dropStacks(original, world, pos);
            }
        } catch (Exception exception) {
            TheSmile.LOGGER.warn("[THE SMILE] could not undo a change at {}", pos, exception);
        }
    }

    private static Trace trace(ServerWorld world, BlockPos pos, String kind, long duration) {
        Trace trace = new Trace();
        trace.dimension = world.getRegistryKey().getValue().toString();
        trace.x = pos.getX();
        trace.y = pos.getY();
        trace.z = pos.getZ();
        trace.kind = kind;
        trace.restoreAt = world.getTime() + Math.max(20L, duration);
        return trace;
    }
}
