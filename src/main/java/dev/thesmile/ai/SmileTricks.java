package dev.thesmile.ai;

import dev.thesmile.SmileConfig;
import dev.thesmile.entity.SmileBodyEntity;
import dev.thesmile.registry.ModSounds;
import net.minecraft.block.BlockState;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.AbstractHorseEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.CamelEntity;
import net.minecraft.entity.passive.CatEntity;
import net.minecraft.entity.passive.ChickenEntity;
import net.minecraft.entity.passive.CowEntity;
import net.minecraft.entity.passive.FoxEntity;
import net.minecraft.entity.passive.OcelotEntity;
import net.minecraft.entity.passive.PandaEntity;
import net.minecraft.entity.passive.ParrotEntity;
import net.minecraft.entity.passive.PigEntity;
import net.minecraft.entity.passive.PolarBearEntity;
import net.minecraft.entity.passive.RabbitEntity;
import net.minecraft.entity.passive.SheepEntity;
import net.minecraft.entity.passive.TurtleEntity;
import net.minecraft.entity.passive.WolfEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The things that react to the player while they happen, tick by tick, rather
 * than being played once and forgotten.
 * <ul>
 * <li><b>Echo</b>: footsteps behind them that copy theirs. Same ground, same
 * pace. They stop, it takes one more step. They sneak, it goes quiet but
 * keeps coming. They turn round: nothing, and it stops.</li>
 * <li><b>Stare</b>: the animals around them stop what they are doing and all
 * look at the same spot behind the player. Turn and look there, and every one
 * of them turns its head to look at you instead.</li>
 * <li><b>Lid</b>: a chest opens on its own while their back is turned, and
 * something goes through it. It shuts the moment they look at it.</li>
 * </ul>
 * None of it changes a block or an item. The animals get a goal for a few
 * seconds (goals are never saved, and this one switches itself off), the chest
 * only plays its lid animation.
 */
public final class SmileTricks {
    private static final Map<UUID, Echo> ECHOES = new HashMap<>();
    private static final Map<UUID, Stare> STARES = new HashMap<>();
    private static final Map<UUID, Lid> LIDS = new HashMap<>();

    private SmileTricks() {
    }

    /** Called every tick for every player by the director. */
    public static void tick(ServerWorld world, ServerPlayerEntity player) {
        UUID id = player.getUuid();
        Echo echo = ECHOES.get(id);
        if (echo != null && echo.tick(world, player)) {
            ECHOES.remove(id);
        }
        Stare stare = STARES.get(id);
        if (stare != null && stare.tick(world, player)) {
            stare.release();
            STARES.remove(id);
        }
        Lid lid = LIDS.get(id);
        if (lid != null && lid.tick(world, player)) {
            LIDS.remove(id);
        }
    }

    /** Something of this kind is already going on for the player. */
    public static boolean running(ServerPlayerEntity player) {
        UUID id = player.getUuid();
        return ECHOES.containsKey(id) || STARES.containsKey(id) || LIDS.containsKey(id);
    }

    /** The player left: let the animals go and shut the chest. */
    public static void forget(UUID id) {
        ECHOES.remove(id);
        Stare stare = STARES.remove(id);
        if (stare != null) {
            stare.release();
        }
        Lid lid = LIDS.remove(id);
        if (lid != null) {
            lid.shut(false);
        }
    }

    // ------------------------------------------------------------------ echo

    /** Starts the footsteps that copy theirs. False if something is already going on. */
    public static boolean echo(ServerWorld world, ServerPlayerEntity player, boolean late) {
        if (running(player)) {
            return false;
        }
        ECHOES.put(player.getUuid(), new Echo(world, player, 14 + world.getRandom().nextInt(10), late));
        return true;
    }

    /** For the tests: how many steps the echo has taken, or -1 if there is none. */
    public static int echoSteps(ServerPlayerEntity player) {
        Echo echo = ECHOES.get(player.getUuid());
        return echo == null ? -1 : echo.steps;
    }

    /** For the tests: where the last of its steps was, or null. */
    @Nullable
    public static Vec3d echoLastStep(ServerPlayerEntity player) {
        Echo echo = ECHOES.get(player.getUuid());
        return echo == null ? null : echo.lastStep;
    }

    /** For the tests: how far behind the player the echo is now, or -1. */
    public static double echoDistance(ServerPlayerEntity player) {
        Echo echo = ECHOES.get(player.getUuid());
        return echo == null ? -1.0 : echo.distance;
    }

    static final class Echo {
        /** Vanilla plays a footstep for every 1/0.6 blocks a player walks. */
        static final double STRIDE = 1.0 / 0.6;

        final ServerWorld world;
        final long started;
        final int maxSteps;
        final boolean late;
        final double side;
        Vec3d last;
        double walked;
        double distance;
        int steps;
        int still;
        boolean caughtUp;
        @Nullable
        Vec3d lastStep;

        Echo(ServerWorld world, ServerPlayerEntity player, int maxSteps, boolean late) {
            Random random = world.getRandom();
            this.world = world;
            this.started = world.getTime();
            this.maxSteps = maxSteps;
            this.late = late;
            this.side = (random.nextDouble() - 0.5) * 2.0;
            this.distance = 7.5 + random.nextDouble() * 2.0;
            this.last = player.getPos();
        }

        /** True when it is over. */
        boolean tick(ServerWorld world, ServerPlayerEntity player) {
            long now = world.getTime();
            if (player.getEntityWorld() != this.world || !player.isAlive() || now - this.started > 20L * 50L) {
                return true;
            }
            Vec3d pos = player.getPos();
            double moved = Math.sqrt(Math.pow(pos.x - this.last.x, 2) + Math.pow(pos.z - this.last.z, 2));
            this.last = pos;
            if (moved > 1.5) {
                return true; // teleported, or thrown: whatever this was, it is over
            }
            // They turned round to look where the steps were: nothing there. Sometimes
            // one more, from behind them again, a little later.
            if (this.lastStep != null && this.steps >= 2
                    && SmileSenses.inViewCone(player, this.lastStep.add(0.0, 1.0, 0.0), 0.5)) {
                if (world.getRandom().nextInt(3) == 0) {
                    Vec3d again = SmileSenses.behind(player, this.distance + 2.0, -this.side, world.getRandom());
                    SmileIllusions.soundAt(world, again, stepSound(world, again, player), 0.3f, 0.9f,
                            50 + world.getRandom().nextInt(30), SoundCategory.PLAYERS);
                }
                return true;
            }
            if (moved < 0.02 || !player.isOnGround()) {
                this.still++;
            } else {
                this.still = 0;
                this.caughtUp = false;
                this.walked += moved;
            }
            if (this.walked >= STRIDE) {
                this.walked -= STRIDE;
                this.distance = Math.max(3.2, this.distance - 0.18);
                this.step(world, player, player.isSneaking());
            }
            // They stop. It takes one more step, closer.
            if (this.still == 8 && this.steps > 0 && !this.caughtUp) {
                this.caughtUp = true;
                this.distance = Math.max(2.6, this.distance - 0.8);
                this.step(world, player, false);
            }
            return this.steps >= this.maxSteps || this.still > 20 * 15;
        }

        void step(ServerWorld world, ServerPlayerEntity player, boolean silent) {
            Random random = world.getRandom();
            Vec3d at = SmileSenses.behind(player, this.distance, this.side, random);
            this.lastStep = at;
            this.steps++;
            if (silent) {
                return; // it sneaks when they sneak, and still comes closer
            }
            SmileIllusions.soundAt(world, at, stepSound(world, at, player), 0.32f,
                    0.94f + random.nextFloat() * 0.1f, 3 + random.nextInt(2), SoundCategory.PLAYERS);
            if (this.late && this.steps % 4 == 3) {
                SmileIllusions.soundAt(world, at, ModSounds.WHITE_STEP, 0.25f, 0.95f, 4);
            }
        }

        /** The ground's own footstep: it walks on what they walk on. */
        static SoundEvent stepSound(ServerWorld world, Vec3d at, ServerPlayerEntity player) {
            BlockPos below = BlockPos.ofFloored(at.x, player.getY() - 0.5, at.z);
            BlockState state = world.getBlockState(below);
            if (state.isAir()) {
                state = world.getBlockState(player.getBlockPos().down());
            }
            if (state.isAir()) {
                return ModSounds.BLACK_STEP;
            }
            return state.getSoundGroup().getStepSound();
        }
    }

    // ----------------------------------------------------------------- stare

    /** Animals that have goals the stare can take over (not the ones run by a "brain"). */
    static boolean canStare(Entity entity) {
        if (!(entity instanceof AnimalEntity) || entity instanceof CamelEntity) {
            return false;
        }
        return entity instanceof CowEntity || entity instanceof SheepEntity || entity instanceof PigEntity
                || entity instanceof ChickenEntity || entity instanceof AbstractHorseEntity
                || entity instanceof WolfEntity || entity instanceof CatEntity || entity instanceof RabbitEntity
                || entity instanceof FoxEntity || entity instanceof OcelotEntity || entity instanceof PolarBearEntity
                || entity instanceof PandaEntity || entity instanceof ParrotEntity || entity instanceof TurtleEntity;
    }

    /** The animals around the player that could stare, nearest first, at most eight. */
    public static List<MobEntity> starers(ServerWorld world, ServerPlayerEntity player) {
        List<MobEntity> found = new ArrayList<>();
        for (Entity entity : world.getOtherEntities(player, player.getBoundingBox().expand(24.0, 8.0, 24.0),
                e -> e.isAlive() && canStare(e) && !e.hasPassengers() && !e.hasVehicle())) {
            found.add((MobEntity) entity);
        }
        found.sort((a, b) -> Double.compare(a.squaredDistanceTo(player), b.squaredDistanceTo(player)));
        return found.size() > 8 ? new ArrayList<>(found.subList(0, 8)) : found;
    }

    /**
     * Every animal near the player stops and looks at the same place behind
     * them: at one of the two if it is near, otherwise at nothing at all.
     * Needs two animals, one of them where the player can see it.
     */
    public static boolean stare(ServerWorld world, ServerPlayerEntity player) {
        if (running(player)) {
            return false;
        }
        List<MobEntity> mobs = starers(world, player);
        if (mobs.size() < 2) {
            return false;
        }
        boolean oneSeen = false;
        for (MobEntity mob : mobs) {
            if (SmileSenses.inViewCone(player, mob.getEyePos(), 0.5)
                    && SmileSenses.clearLine(world, player.getEyePos(), mob.getEyePos(), mob)) {
                oneSeen = true;
                break;
            }
        }
        if (!oneSeen) {
            return false;
        }
        Stare stare = new Stare(world, player, mobs);
        // If one of them is really there, out of sight, they look at it.
        for (SmileBodyEntity body : world.getEntitiesByClass(SmileBodyEntity.class,
                player.getBoundingBox().expand(40.0), e -> e.isAlive() && !e.isLeaving())) {
            if (!SmileSenses.inViewCone(player, body.getEyePos(), 0.3)) {
                stare.watched = body;
                break;
            }
        }
        stare.begin();
        STARES.put(player.getUuid(), stare);
        return true;
    }

    /** For the tests: the point the animals are staring at, or null. */
    @Nullable
    public static Vec3d stareTarget(ServerPlayerEntity player) {
        Stare stare = STARES.get(player.getUuid());
        return stare == null ? null : stare.look();
    }

    /** For the tests: has the player caught them at it? */
    public static boolean stareCaught(ServerPlayerEntity player) {
        Stare stare = STARES.get(player.getUuid());
        return stare != null && stare.caught;
    }

    static final class Stare {
        final ServerWorld world;
        final ServerPlayerEntity player;
        final List<MobEntity> mobs;
        final List<StareGoal> goals = new ArrayList<>();
        final long until;
        Vec3d target;
        @Nullable
        Entity watched;
        boolean caught;
        long caughtAt;
        boolean released;

        Stare(ServerWorld world, ServerPlayerEntity player, List<MobEntity> mobs) {
            this.world = world;
            this.player = player;
            this.mobs = mobs;
            this.until = world.getTime() + 20L * 9L;
            this.target = PlayerModel.behind(player, 7.0).add(0.0, 1.7, 0.0);
        }

        void begin() {
            for (MobEntity mob : this.mobs) {
                StareGoal goal = new StareGoal(mob, this);
                mob.goalSelector.add(0, goal);
                mob.getNavigation().stop();
                this.goals.add(goal);
            }
        }

        boolean live() {
            return !this.released && this.world.getTime() <= this.until + 60L;
        }

        /** Where they are all looking right now. */
        Vec3d look() {
            return this.caught ? this.player.getEyePos() : this.target;
        }

        boolean tick(ServerWorld world, ServerPlayerEntity player) {
            long now = world.getTime();
            if (player.getEntityWorld() != this.world || !player.isAlive()) {
                return true;
            }
            if (this.watched != null) {
                if (this.watched.isAlive() && !this.watched.isRemoved()) {
                    this.target = this.watched.getEyePos();
                } else {
                    this.watched = null;
                }
            }
            // They looked where the animals are looking. Every head turns to them.
            if (!this.caught && SmileSenses.inViewCone(player, this.target, 0.8)) {
                this.caught = true;
                this.caughtAt = now;
            }
            if (this.caught && now - this.caughtAt > 50) {
                return true;
            }
            boolean anyLeft = false;
            for (MobEntity mob : this.mobs) {
                if (mob.isAlive() && !mob.isRemoved()) {
                    anyLeft = true;
                    break;
                }
            }
            return !anyLeft || now > this.until;
        }

        void release() {
            this.released = true;
            for (int i = 0; i < this.mobs.size(); i++) {
                MobEntity mob = this.mobs.get(i);
                if (!mob.isRemoved()) {
                    mob.goalSelector.remove(this.goals.get(i));
                }
            }
        }
    }

    /** Stand still and look at the thing. Ends by itself, and is never saved with the animal. */
    static final class StareGoal extends Goal {
        final MobEntity mob;
        final Stare stare;

        StareGoal(MobEntity mob, Stare stare) {
            this.mob = mob;
            this.stare = stare;
            this.setControls(EnumSet.of(Goal.Control.MOVE, Goal.Control.LOOK, Goal.Control.JUMP));
        }

        @Override
        public boolean canStart() {
            return this.stare.live();
        }

        @Override
        public boolean shouldContinue() {
            return this.stare.live();
        }

        @Override
        public boolean shouldRunEveryTick() {
            return true;
        }

        @Override
        public void start() {
            this.mob.getNavigation().stop();
        }

        @Override
        public void tick() {
            this.mob.getNavigation().stop();
            Vec3d look = this.stare.look();
            // Slowly, all together; when they turn to the player, fast.
            float speed = this.stare.caught ? 40.0f : 6.0f;
            this.mob.getLookControl().lookAt(look.x, look.y, look.z, speed, 40.0f);
        }
    }

    // ------------------------------------------------------------------- lid

    /**
     * Opens a chest near the player by itself. The chest they last used if it
     * is near, otherwise any chest close by; one behind them if there is one.
     */
    public static boolean lid(ServerWorld world, ServerPlayerEntity player, @Nullable BlockPos remembered) {
        if (running(player) || player.currentScreenHandler != player.playerScreenHandler) {
            return false;
        }
        BlockPos chosen = null;
        if (remembered != null && remembered.getSquaredDistance(player.getBlockPos()) < 16 * 16
                && usable(world, player, remembered)) {
            chosen = remembered;
        }
        BlockPos inView = null;
        if (chosen == null) {
            for (BlockPos pos : BlockPos.iterateOutwards(player.getBlockPos(), 12, 4, 12)) {
                if (!usable(world, player, pos)) {
                    continue;
                }
                if (!seen(player, world, pos)) {
                    chosen = pos.toImmutable();
                    break;
                }
                if (inView == null) {
                    inView = pos.toImmutable();
                }
            }
        }
        if (chosen == null) {
            chosen = inView;
        }
        if (chosen == null) {
            return false;
        }
        Lid lid = new Lid(world, chosen, seen(player, world, chosen));
        lid.open();
        LIDS.put(player.getUuid(), lid);
        return true;
    }

    static boolean usable(ServerWorld world, ServerPlayerEntity player, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.getBlock() instanceof ChestBlock && world.getBlockEntity(pos) instanceof ChestBlockEntity
                && ChestBlockEntity.getPlayersLookingInChestCount(world, pos) == 0
                && pos.getSquaredDistance(player.getBlockPos()) >= 9;
    }

    /** In front of them, and the first thing in the way of the line to it is the chest itself. */
    static boolean seen(ServerPlayerEntity player, ServerWorld world, BlockPos pos) {
        Vec3d center = Vec3d.ofCenter(pos);
        if (!SmileSenses.inViewCone(player, center, 0.75)) {
            return false;
        }
        BlockPos hit = SmileSenses.firstBlocking(world, player.getEyePos(), center);
        return hit == null || hit.getManhattanDistance(pos) <= 1
                && world.getBlockState(hit).getBlock() instanceof ChestBlock;
    }

    /** For the tests: the chest standing open, or null. */
    @Nullable
    public static BlockPos openLid(ServerPlayerEntity player) {
        Lid lid = LIDS.get(player.getUuid());
        return lid == null ? null : lid.pos;
    }

    static final class Lid {
        final ServerWorld world;
        final BlockPos pos;
        final long openedAt;
        final boolean watchedOpening;
        long seenAt = -1L;

        Lid(ServerWorld world, BlockPos pos, boolean watchedOpening) {
            this.world = world;
            this.pos = pos;
            this.openedAt = world.getTime();
            this.watchedOpening = watchedOpening;
            if (watchedOpening) {
                this.seenAt = this.openedAt;
            }
        }

        void open() {
            BlockState state = this.world.getBlockState(this.pos);
            this.world.addSyncedBlockEvent(this.pos, state.getBlock(), 1, 1);
            this.world.playSound(null, this.pos, SoundEvents.BLOCK_CHEST_OPEN, SoundCategory.BLOCKS,
                    0.4f * SmileConfig.INSTANCE.volume, 0.8f);
        }

        void shut(boolean slam) {
            BlockState state = this.world.getBlockState(this.pos);
            if (!(state.getBlock() instanceof ChestBlock)
                    || ChestBlockEntity.getPlayersLookingInChestCount(this.world, this.pos) > 0) {
                return; // someone really has it open now; it is theirs
            }
            this.world.addSyncedBlockEvent(this.pos, state.getBlock(), 1, 0);
            this.world.playSound(null, this.pos, SoundEvents.BLOCK_CHEST_CLOSE, SoundCategory.BLOCKS,
                    (slam ? 1.0f : 0.4f) * SmileConfig.INSTANCE.volume, slam ? 0.7f : 0.9f);
        }

        /** True when it is over. */
        boolean tick(ServerWorld world, ServerPlayerEntity player) {
            long now = world.getTime();
            if (!(world.getBlockState(this.pos).getBlock() instanceof ChestBlock)
                    || ChestBlockEntity.getPlayersLookingInChestCount(world, this.pos) > 0) {
                return true; // broken, or opened for real: nothing left to do
            }
            if (player.getEntityWorld() != this.world || !player.isAlive()) {
                this.shut(false);
                return true;
            }
            boolean seen = seen(player, world, this.pos);
            if (seen && this.seenAt < 0) {
                this.seenAt = now;
            }
            // Opened behind their back, it shuts the moment they look. Opened in
            // front of them, it stays open a little while first.
            long hold = this.watchedOpening ? 50L : 4L;
            if (this.seenAt >= 0 && now - this.seenAt >= hold) {
                this.shut(!this.watchedOpening);
                return true;
            }
            if (now - this.openedAt > 20L * 30L) {
                this.shut(false);
                return true;
            }
            // Something going through it.
            long age = now - this.openedAt;
            if (!seen && age % 25 == 12 && world.getRandom().nextInt(3) != 0) {
                world.playSound(null, this.pos, world.getRandom().nextBoolean() ? SoundEvents.ITEM_ARMOR_EQUIP_GENERIC.value()
                                : SoundEvents.ENTITY_ITEM_PICKUP, SoundCategory.BLOCKS, 0.25f * SmileConfig.INSTANCE.volume,
                        0.6f + world.getRandom().nextFloat() * 0.3f);
            }
            return false;
        }
    }
}
