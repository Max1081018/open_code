package dev.thesmile.ai;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Where you actually are, as opposed to where you are right now.
 * <p>
 * Not a heat map of the world - a small, lossy map of one player: the corner
 * they keep coming back to, the corner they keep digging in, the corner they
 * keep putting blocks in, and the corners they have visited at all. That is
 * enough to let it appear in the place you are going rather than the place you
 * are, which is what makes a house feel watched and a mine feel worked.
 */
public final class SmilePlaces {
    private static final int MAX_VISITS = 48;
    private static final int MAX_SPOTS = 48;

    private final Map<BlockPos, Integer> visits = new LinkedHashMap<>();
    private final Map<BlockPos, Integer> mining = new LinkedHashMap<>();
    private final Map<BlockPos, Integer> building = new LinkedHashMap<>();

    // ---------------------------------------------------------------- memory

    /** Records a place the player stood, without caring about one block. */
    public void visit(BlockPos pos) {
        bump(this.visits, cell(pos), 1, MAX_VISITS);
    }

    /** Somebody broke a block. This is where the player works. */
    public void mine(BlockPos pos) {
        bump(this.mining, cell(pos), 1, MAX_SPOTS);
        bump(this.visits, cell(pos), 1, MAX_VISITS);
    }

    /** Somebody placed a block. This is where the player builds. */
    public void build(BlockPos pos) {
        bump(this.building, cell(pos), 1, MAX_SPOTS);
        bump(this.visits, cell(pos), 1, MAX_VISITS);
    }

    private static void bump(Map<BlockPos, Integer> map, BlockPos key, int by, int max) {
        Integer current = map.get(key);
        if (current == null && map.size() >= max) {
            // Full: forget the place that matters least (the oldest of those), never the one
            // they keep coming back to just because it was learned first.
            BlockPos least = null;
            int leastCount = Integer.MAX_VALUE;
            for (Map.Entry<BlockPos, Integer> entry : map.entrySet()) {
                if (entry.getValue() < leastCount) {
                    leastCount = entry.getValue();
                    least = entry.getKey();
                }
            }
            map.remove(least);
        }
        map.put(key, current == null ? by : Math.min(8192, current + by));
    }

    /** The place the player keeps returning to. */
    @Nullable
    public BlockPos home() {
        return favourite(this.visits, 2);
    }

    /** The place the player keeps digging in. */
    @Nullable
    public BlockPos miningSpot() {
        return favourite(this.mining, 2);
    }

    /** The place the player keeps building in. */
    @Nullable
    public BlockPos buildingSpot() {
        return favourite(this.building, 2);
    }

    /**
     * Where the player is most likely to be next, learned from where they have
     * actually been: the mine they keep going back to first, then the place they
     * keep building in, then the corner they live in. This is what lets it be
     * already waiting somewhere instead of following the player around.
     */
    @Nullable
    public BlockPos predict() {
        BlockPos mining = miningSpot();
        if (mining != null) {
            return mining;
        }
        BlockPos building = buildingSpot();
        if (building != null) {
            return building;
        }
        return home();
    }

    /** How familiar a place is, 0 if it has never seen it. */
    public int familiarity(BlockPos pos) {
        Integer count = this.visits.get(cell(pos));
        return count == null ? 0 : count;
    }

    public boolean knows(BlockPos pos) {
        return this.visits.containsKey(cell(pos));
    }

    @Nullable
    private static BlockPos favourite(Map<BlockPos, Integer> map, int atLeast) {
        BlockPos best = null;
        int bestScore = 0;
        for (Map.Entry<BlockPos, Integer> entry : map.entrySet()) {
            if (entry.getValue() > bestScore) {
                bestScore = entry.getValue();
                best = entry.getKey();
            }
        }
        return bestScore < atLeast ? null : best;
    }

    /** A 16-block cell: a room, not a chair. Depth matters, so y is kept too. */
    private static BlockPos cell(BlockPos pos) {
        return new BlockPos(pos.getX() >> 4 << 4, pos.getY() >> 4 << 4, pos.getZ() >> 4 << 4);
    }

    // ------------------------------------------------------- flat i/o for save

    /** [x, y, z, count] per place, which is exactly what the save file stores. */
    public List<int[]> visitList() {
        return flat(this.visits);
    }

    public List<int[]> miningList() {
        return flat(this.mining);
    }

    public List<int[]> buildingList() {
        return flat(this.building);
    }

    public void load(List<int[]> visitsIn, List<int[]> miningIn, List<int[]> buildingIn) {
        this.visits.clear();
        this.mining.clear();
        this.building.clear();
        fill(this.visits, visitsIn);
        fill(this.mining, miningIn);
        fill(this.building, buildingIn);
    }

    private static List<int[]> flat(Map<BlockPos, Integer> map) {
        List<int[]> out = new ArrayList<>(map.size());
        for (Map.Entry<BlockPos, Integer> entry : map.entrySet()) {
            BlockPos pos = entry.getKey();
            out.add(new int[]{pos.getX(), pos.getY(), pos.getZ(), entry.getValue()});
        }
        return out;
    }

    private static void fill(Map<BlockPos, Integer> map, @Nullable List<int[]> list) {
        if (list == null) {
            return;
        }
        for (int[] row : list) {
            if (row != null && row.length >= 4) {
                map.put(new BlockPos(row[0], row[1], row[2]), row[3]);
            }
        }
    }

    /** A cell lifted to the height the player actually was at. */
    @Nullable
    public BlockPos spotFor(BlockPos cell, int y) {
        return new BlockPos(cell.getX() + 8, y, cell.getZ() + 8);
    }

    public int size() {
        return this.visits.size();
    }

    public Map<String, Object> summary() {
        Map<String, Object> map = new HashMap<>();
        map.put("visits", this.visits.size());
        map.put("mining", this.mining.size());
        map.put("building", this.building.size());
        BlockPos home = home();
        map.put("home", home == null ? "none" : home.getX() + "," + home.getZ());
        return map;
    }

    // -------------------------------------------------------------------- nbt

    public NbtCompound toNbt() {
        NbtCompound nbt = new NbtCompound();
        nbt.put("Visits", write(this.visits));
        nbt.put("Mining", write(this.mining));
        nbt.put("Building", write(this.building));
        return nbt;
    }

    private static NbtList write(Map<BlockPos, Integer> map) {
        NbtList list = new NbtList();
        for (Map.Entry<BlockPos, Integer> entry : map.entrySet()) {
            BlockPos pos = entry.getKey();
            NbtCompound cell = new NbtCompound();
            cell.putInt("x", pos.getX());
            cell.putInt("y", pos.getY());
            cell.putInt("z", pos.getZ());
            cell.putInt("n", entry.getValue());
            list.add(cell);
        }
        return list;
    }

    public void fromNbt(NbtCompound nbt) {
        this.visits.clear();
        this.mining.clear();
        this.building.clear();
        read(nbt.getList("Visits", NbtElement.COMPOUND_TYPE), this.visits);
        read(nbt.getList("Mining", NbtElement.COMPOUND_TYPE), this.mining);
        read(nbt.getList("Building", NbtElement.COMPOUND_TYPE), this.building);
    }

    private static void read(NbtList list, Map<BlockPos, Integer> map) {
        for (int i = 0; i < list.size(); i++) {
            NbtCompound cell = list.getCompound(i);
            map.put(new BlockPos(cell.getInt("x"), cell.getInt("y"), cell.getInt("z")), cell.getInt("n"));
        }
    }
}
