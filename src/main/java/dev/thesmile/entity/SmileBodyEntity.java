package dev.thesmile.entity;

import dev.thesmile.SmileConfig;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * What both of them have in common: a person-shaped body that is not a mob.
 * <p>
 * It cannot be killed by ordinary means, never despawns on its own, never drops
 * anything, cannot be pushed, and it never simply pops in or out of existence:
 * it assembles itself when it arrives ({@link Gesture#APPEAR}) and comes apart
 * when it leaves ({@link Gesture#VANISH}). Gestures are started on the server
 * and played by the client from the world time they started at.
 */
public abstract class SmileBodyEntity extends PathAwareEntity {
    private static final TrackedData<Byte> GESTURE =
            DataTracker.registerData(SmileBodyEntity.class, TrackedDataHandlerRegistry.BYTE);
    private static final TrackedData<Integer> GESTURE_START =
            DataTracker.registerData(SmileBodyEntity.class, TrackedDataHandlerRegistry.INTEGER);
    /** True while it has decided to be perfectly still (watching, or caught). */
    private static final TrackedData<Boolean> STILL =
            DataTracker.registerData(SmileBodyEntity.class, TrackedDataHandlerRegistry.BOOLEAN);

    @Nullable
    protected UUID focusId;
    private int vanishIn = -1;
    private int removeIn = -1;
    private boolean leaving;
    /** Put down with a spawn egg or /summon, not by the mod: it stays where it was put. */
    private boolean byHand;

    protected SmileBodyEntity(EntityType<? extends SmileBodyEntity> type, World world) {
        super(type, world);
        this.setPersistent();
        this.setCanPickUpLoot(false);
        this.experiencePoints = 0;
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(GESTURE, Gesture.NONE.id());
        builder.add(GESTURE_START, 0);
        builder.add(STILL, false);
    }

    // ------------------------------------------------------------- gestures

    public Gesture gesture() {
        return Gesture.byId(this.getDataTracker().get(GESTURE));
    }

    /** World time (in ticks, truncated) at which the current gesture began. */
    public int gestureStart() {
        return this.getDataTracker().get(GESTURE_START);
    }

    /** 0..1 progress through the current gesture, for the client at a partial tick. */
    public float gestureProgress(float tickDelta) {
        Gesture gesture = this.gesture();
        if (gesture == Gesture.NONE || gesture.duration() <= 0) {
            return 1.0f;
        }
        float elapsed = (float) (this.getWorld().getTime() - this.gestureStart()) + tickDelta;
        return Math.max(0.0f, Math.min(1.0f, elapsed / gesture.duration()));
    }

    public boolean isGesturing() {
        Gesture gesture = this.gesture();
        return gesture != Gesture.NONE
                && this.getWorld().getTime() - this.gestureStart() < gesture.duration();
    }

    public void gesture(Gesture gesture) {
        if (this.leaving && gesture != Gesture.VANISH) {
            return;
        }
        this.getDataTracker().set(GESTURE, gesture.id());
        this.getDataTracker().set(GESTURE_START, (int) this.getWorld().getTime());
    }

    public boolean isStandingStill() {
        return this.getDataTracker().get(STILL);
    }

    public void setStandingStill(boolean still) {
        this.getDataTracker().set(STILL, still);
    }

    // ---------------------------------------------------- arriving, leaving

    /** Call once when placed into the world by the director or a ritual. */
    public void arrive() {
        this.gesture(Gesture.APPEAR);
        if (this.getWorld() instanceof ServerWorld world) {
            this.playAt(world, this.appearSound(), 0.55f, 0.9f + this.random.nextFloat() * 0.15f);
            this.arrivalParticles(world);
        }
    }

    /** Leaves on its own after a number of ticks, even if nobody is watching. */
    public void vanishAfter(int ticks) {
        this.vanishIn = Math.max(1, ticks);
    }

    public int vanishTicksLeft() {
        return this.vanishIn;
    }

    /** Starts coming apart now. It is removed when the gesture finishes. */
    public void vanish() {
        if (this.leaving) {
            return;
        }
        this.leaving = true;
        this.getNavigation().stop();
        this.gesture(Gesture.VANISH);
        this.removeIn = Gesture.VANISH.duration();
        if (this.getWorld() instanceof ServerWorld world) {
            this.playAt(world, this.vanishSound(), 0.6f, 0.85f + this.random.nextFloat() * 0.2f);
            this.departureParticles(world);
        }
    }

    /** Removed instantly, without any of the theatre. Used by endings and resets. */
    public void removeQuietly() {
        this.discard();
    }

    public boolean isLeaving() {
        return this.leaving;
    }

    public boolean placedByHand() {
        return this.byHand;
    }

    public void setPlacedByHand(boolean byHand) {
        this.byHand = byHand;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.getWorld().isClient()) {
            this.clientTick();
            return;
        }
        if (this.removeIn > 0 && --this.removeIn == 0) {
            this.discard();
            return;
        }
        if (this.vanishIn > 0 && --this.vanishIn == 0) {
            this.vanish();
        }
        if (this.leaving) {
            this.getNavigation().stop();
            this.setVelocity(0.0, this.getVelocity().y, 0.0);
            return;
        }
        if (this.isAiDisabled()) {
            // Summoned with NoAI: a statue, as with any vanilla mob.
            return;
        }
        this.serverTick((ServerWorld) this.getWorld());
    }

    protected abstract void serverTick(ServerWorld world);

    protected void clientTick() {
    }

    protected abstract SoundEvent appearSound();

    protected abstract SoundEvent vanishSound();

    protected abstract void arrivalParticles(ServerWorld world);

    protected abstract void departureParticles(ServerWorld world);

    // ------------------------------------------------------------ movement

    /** Where the current path leads, so it is not worked out again for the same place. */
    @Nullable
    private Vec3d walkTarget;

    /** Stops dead, mid-step. */
    public void freeze() {
        this.getNavigation().stop();
        Vec3d velocity = this.getVelocity();
        this.setVelocity(0.0, velocity.y, 0.0);
        this.setSprinting(false);
    }

    /**
     * Walks towards a point. Finding a path is the expensive part of any mob's
     * AI, so a new one is only worked out when the target has really moved or
     * the old path has run out; otherwise it keeps walking the one it has.
     */
    public void walkTo(Vec3d target, double speed) {
        if (this.walkTarget != null && this.getNavigation().isFollowingPath()
                && this.walkTarget.squaredDistanceTo(target) < 2.25) {
            this.getNavigation().setSpeed(speed);
            return;
        }
        this.walkTarget = target;
        this.getNavigation().startMovingTo(target.x, target.y, target.z, speed);
    }

    public void faceTowards(Vec3d point) {
        double dx = point.x - this.getX();
        double dz = point.z - this.getZ();
        float yaw = (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) - 90.0f;
        this.setYaw(yaw);
        this.setHeadYaw(yaw);
        this.setBodyYaw(yaw);
    }

    @Nullable
    public UUID focusId() {
        return this.focusId;
    }

    public void setFocusId(@Nullable UUID id) {
        this.focusId = id;
    }

    // --------------------------------------------------------------- sound

    public void playAt(ServerWorld world, SoundEvent sound, float volume, float pitch) {
        world.playSound(null, this.getX(), this.getY() + 1.0, this.getZ(), sound,
                SoundCategory.HOSTILE, volume * SmileConfig.INSTANCE.volume, pitch);
    }

    // -------------------------------------------------------------- damage

    /**
     * Weapons do nothing. The body reacts - it flinches, and remembers who did
     * it - but there is no health bar to watch go down.
     */
    @Override
    public boolean damage(DamageSource source, float amount) {
        if (source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return super.damage(source, amount);
        }
        if (!SmileConfig.INSTANCE.invulnerable) {
            return super.damage(source, amount);
        }
        if (!this.getWorld().isClient() && source.getAttacker() instanceof ServerPlayerEntity player) {
            this.gesture(Gesture.FLINCH);
            this.onStruck((ServerWorld) this.getWorld(), player);
        }
        return false;
    }

    protected abstract void onStruck(ServerWorld world, ServerPlayerEntity player);

    @Override
    public boolean isPushable() {
        return false;
    }

    /** A lead does nothing to it. */
    @Override
    public boolean canBeLeashed() {
        return false;
    }

    /**
     * Potions and arrows of glowing do nothing to it either (a glowing outline would
     * show it through walls, levitation would lift it), unless the setting that makes
     * it unkillable is off.
     */
    @Override
    public boolean canHaveStatusEffect(StatusEffectInstance effect) {
        return !SmileConfig.INSTANCE.invulnerable && super.canHaveStatusEffect(effect);
    }

    /** Running water doesn't carry it off. */
    @Override
    public boolean isPushedByFluids() {
        return false;
    }

    /** Powder snow doesn't make it shiver. */
    @Override
    public boolean canFreeze() {
        return false;
    }

    @Override
    protected void pushAway(net.minecraft.entity.Entity entity) {
    }

    /** It stays in the world it was put in: a portal it walks into does nothing. */
    @Override
    public boolean canUsePortals(boolean allowVehicles) {
        return false;
    }

    @Override
    public boolean cannotDespawn() {
        return true;
    }

    @Override
    public boolean isPersistent() {
        return true;
    }

    @Override
    protected boolean shouldDropLoot() {
        return false;
    }

    @Override
    public boolean canImmediatelyDespawn(double distanceSquared) {
        return false;
    }

    @Nullable
    @Override
    protected SoundEvent getAmbientSound() {
        return null;
    }

    // ---------------------------------------------------------- persistence

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        if (this.focusId != null) {
            nbt.putUuid("Focus", this.focusId);
        }
        nbt.putInt("VanishIn", this.vanishIn);
        if (this.leaving) {
            nbt.putBoolean("Leaving", true);
        }
        if (this.byHand) {
            nbt.putBoolean("ByHand", true);
        }
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        if (nbt.containsUuid("Focus")) {
            this.focusId = nbt.getUuid("Focus");
        }
        // A short-lived appearance that was saved mid-way leaves on load rather
        // than standing there forever.
        this.vanishIn = nbt.contains("VanishIn") ? nbt.getInt("VanishIn") : -1;
        this.byHand = nbt.getBoolean("ByHand");
        // Saved while it was disappearing (the world was saved, or the player quit,
        // in that second): it is gone as soon as it loads.
        if (nbt.getBoolean("Leaving")) {
            this.leaving = true;
            this.removeIn = 1;
        }
    }
}
