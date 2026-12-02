package dev.thesmile.ai;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What one of them knows.
 * <p>
 * It does not know where the player is. It knows where the player <em>was</em>,
 * where the player tends to be, whether the player keeps looking for it, and
 * whether the player hides indoors. That is a very different thing, and it is the
 * difference between a mob and a presence.
 * <p>
 * Serialised with the entity, so memory survives saving and reloading a world.
 */
public final class SmileMemory {
    private static final int MAX_TRAIL = 8;
    private static final int MAX_HEAT = 96;

    @Nullable
    private Vec3d lastSeenPos;
    private boolean hasLastSeen;
    private long lastSeenAge;

    private int sightings;
    private int brokenContact;
    private int approaches;
    private int hides;
    private int lonelySightings;
    private float pressure;

    private final Deque<Vec3d> trail = new ArrayDeque<>();
    private final Map<Long, Integer> heat = new LinkedHashMap<>();

    // ------------------------------------------------------------------ sight

    public void see(BlockPos playerPos, boolean alone, boolean sheltered, long age) {
        this.lastSeenPos = new Vec3d(playerPos.getX() + 0.5, playerPos.getY(), playerPos.getZ() + 0.5);
        this.hasLastSeen = true;
        this.lastSeenAge = age;
        this.sightings++;
        if (alone) {
            this.lonelySightings++;
        }
        if (sheltered) {
            this.hides++;
        }
        this.remember(playerPos);
    }

    public void see(Vec3d pos, boolean alone, boolean sheltered, long age) {
        this.see(BlockPos.ofFloored(pos), alone, sheltered, age);
    }

    /** The player looked away. That is information too. */
    public void contactBroken() {
        this.brokenContact++;
    }

    /** The player walked toward it. People do that, once. */
    public void approached() {
        this.approaches++;
    }

    public void addPressure(float amount) {
        this.pressure = Math.max(0.0f, Math.min(100.0f, this.pressure + amount));
    }

    public float pressure() {
        return this.pressure;
    }

    public int sightings() {
        return this.sightings;
    }

    public int brokenContact() {
        return this.brokenContact;
    }

    public int approaches() {
        return this.approaches;
    }

    public int hides() {
        return this.hides;
    }

    public int lonelySightings() {
        return this.lonelySightings;
    }

    /** How long ago the player was in sight. Large means it has lost you. */
    public long ticksSinceLastSeen(long now) {
        return this.hasLastSeen ? now - this.lastSeenAge : Long.MAX_VALUE;
    }

    @Nullable
    public Vec3d lastSeen() {
        return this.lastSeenPos;
    }

    // ------------------------------------------------------------------- heat

    /** Where the player actually spends their time, roughly, in 16x16 cells. */
    public void remember(BlockPos pos) {
        long key = heatKey(pos);
        Integer current = this.heat.get(key);
        this.heat.put(key, current == null ? 1 : Math.min(999, current + 1));
        while (this.heat.size() > MAX_HEAT) {
            Long eldest = this.heat.keySet().iterator().next();
            this.heat.remove(eldest);
        }
    }

    public void updateTrail(Vec3d pos) {
        this.trail.removeIf(p -> p.squaredDistanceTo(pos) < 6.0);
        this.trail.addFirst(pos);
        while (this.trail.size() > MAX_TRAIL) {
            this.trail.removeLast();
        }
    }

    /** The place the player returns to most often. It likes to wait there. */
    @Nullable
    public BlockPos favouriteArea() {
        long bestKey = 0L;
        int bestScore = 0;
        for (Map.Entry<Long, Integer> entry : this.heat.entrySet()) {
            if (entry.getValue() > bestScore) {
                bestScore = entry.getValue();
                bestKey = entry.getKey();
            }
        }
        if (bestScore < 3) {
            return null;
        }
        int x = (int) (bestKey >> 32) * 16 + 8;
        int z = (int) bestKey * 16 + 8;
        return new BlockPos(x, 64, z);
    }

    private static long heatKey(BlockPos pos) {
        long cx = pos.getX() >> 4;
        long cz = pos.getZ() >> 4;
        return (cx << 32) ^ (cz & 0xFFFFFFFFL);
    }

    /** Cools down a little every tick so it does not remember everything forever. */
    public void decay() {
        this.pressure = Math.max(0.0f, this.pressure - 0.0009f);
    }

    // -------------------------------------------------------------------- nbt

    public NbtCompound toNbt() {
        NbtCompound nbt = new NbtCompound();
        nbt.putBoolean("HasSeen", this.hasLastSeen);
        if (this.hasLastSeen && this.lastSeenPos != null) {
            nbt.putDouble("SeenX", this.lastSeenPos.x);
            nbt.putDouble("SeenY", this.lastSeenPos.y);
            nbt.putDouble("SeenZ", this.lastSeenPos.z);
        }
        nbt.putLong("SeenAge", this.lastSeenAge);
        nbt.putInt("Sightings", this.sightings);
        nbt.putInt("Broken", this.brokenContact);
        nbt.putInt("Approaches", this.approaches);
        nbt.putInt("Hides", this.hides);
        nbt.putInt("Lonely", this.lonelySightings);
        nbt.putFloat("Pressure", this.pressure);

        NbtList trailList = new NbtList();
        for (Vec3d point : this.trail) {
            NbtCompound entry = new NbtCompound();
            entry.putDouble("x", point.x);
            entry.putDouble("y", point.y);
            entry.putDouble("z", point.z);
            trailList.add(entry);
        }
        nbt.put("Trail", trailList);

        NbtList heatList = new NbtList();
        for (Map.Entry<Long, Integer> entry : this.heat.entrySet()) {
            NbtCompound cell = new NbtCompound();
            cell.putLong("k", entry.getKey());
            cell.putInt("v", entry.getValue());
            heatList.add(cell);
        }
        nbt.put("Heat", heatList);
        return nbt;
    }

    public void fromNbt(NbtCompound nbt) {
        this.hasLastSeen = nbt.getBoolean("HasSeen");
        this.lastSeenPos = this.hasLastSeen
                ? new Vec3d(nbt.getDouble("SeenX"), nbt.getDouble("SeenY"), nbt.getDouble("SeenZ"))
                : null;
        this.lastSeenAge = nbt.getLong("SeenAge");
        this.sightings = nbt.getInt("Sightings");
        this.brokenContact = nbt.getInt("Broken");
        this.approaches = nbt.getInt("Approaches");
        this.hides = nbt.getInt("Hides");
        this.lonelySightings = nbt.getInt("Lonely");
        this.pressure = nbt.getFloat("Pressure");

        this.trail.clear();
        NbtList trailList = nbt.getList("Trail", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < trailList.size(); i++) {
            NbtCompound entry = trailList.getCompound(i);
            this.trail.addLast(new Vec3d(entry.getDouble("x"), entry.getDouble("y"), entry.getDouble("z")));
        }

        this.heat.clear();
        NbtList heatList = nbt.getList("Heat", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < heatList.size(); i++) {
            NbtCompound cell = heatList.getCompound(i);
            this.heat.put(cell.getLong("k"), cell.getInt("v"));
        }
    }

    public Map<String, Object> summary() {
        Map<String, Object> map = new HashMap<>();
        map.put("sightings", this.sightings);
        map.put("brokenContact", this.brokenContact);
        map.put("approaches", this.approaches);
        map.put("hides", this.hides);
        map.put("pressure", Math.round(this.pressure * 10.0f) / 10.0f);
        map.put("areas", this.heat.size());
        return map;
    }
}
