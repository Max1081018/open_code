package dev.thesmile.entity;

import dev.thesmile.SmileConfig;
import dev.thesmile.ai.SmileBrain;
import dev.thesmile.ai.SmileDirector;
import dev.thesmile.ai.SmileMemory;
import dev.thesmile.ai.SmileState;
import dev.thesmile.registry.ModSounds;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * THE SMILE.
 * <p>
 * A quiet body, a little shorter than a person, almost entirely black, with two
 * small bright eyes and a smile made of a few disconnected pixels. It has no
 * attack goal, no target, no spawn timer of its own: everything it does is
 * decided by {@link SmileBrain}, which is where the actual intelligence lives.
 * <p>
 * You cannot kill it. Hitting it only tells it that you know it is there.
 */
public class SmileEntity extends PathAwareEntity {
    private static final TrackedData<Byte> STATE =
            DataTracker.registerData(SmileEntity.class, TrackedDataHandlerRegistry.BYTE);
    private static final TrackedData<Byte> FACE =
            DataTracker.registerData(SmileEntity.class, TrackedDataHandlerRegistry.BYTE);
    private static final TrackedData<Boolean> STILL =
            DataTracker.registerData(SmileEntity.class, TrackedDataHandlerRegistry.BOOLEAN);

    private final SmileMemory memory = new SmileMemory();
    private final SmileBrain brain = new SmileBrain(this);

    @Nullable
    private UUID focusId;
    private boolean encounterSpent;

    // facial animation timers (server side, mirrored through tracked data)
    private int blinkTicks;
    private int whiteTicks;
    private int blankTicks;
    private int breathCooldown = 100;
    /** When set, this body leaves on its own even if nobody is watching it. */
    private int vanishTicks = -1;

    public SmileEntity(EntityType<? extends SmileEntity> type, World world) {
        super(type, world);
        this.setPersistent();
        this.setCanPickUpLoot(false);
        this.experiencePoints = 0;
    }

    public static DefaultAttributeContainer.Builder createSmileAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 200.0)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.235)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 72.0)
                .add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, 1.0)
                .add(EntityAttributes.GENERIC_STEP_HEIGHT, 1.05)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 5.0);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(STATE, SmileState.OBSERVE.id());
        builder.add(FACE, FaceState.RED.id());
        builder.add(STILL, false);
    }

    // ------------------------------------------------------------- accessors

    public SmileBrain brain() {
        return this.brain;
    }

    public SmileMemory memory() {
        return this.memory;
    }

    public SmileState smileState() {
        return SmileState.byId(this.getDataTracker().get(STATE));
    }

    public void setSmileState(SmileState state) {
        this.getDataTracker().set(STATE, state.id());
    }

    public FaceState faceState() {
        return FaceState.byId(this.getDataTracker().get(FACE));
    }

    /** Whether the client should draw it as a statue rather than a walker. */
    public boolean isStandingStill() {
        return this.getDataTracker().get(STILL);
    }

    public void setStandingStill(boolean still) {
        this.getDataTracker().set(STILL, still);
    }

    public void setFaceState(FaceState face) {
        if (this.faceState() == face) {
            return;
        }
        this.getDataTracker().set(FACE, face.id());
        switch (face) {
            case WHITE -> this.whiteTicks = Math.max(this.whiteTicks, 200 + this.random.nextInt(240));
            case BLANK -> this.blankTicks = Math.max(this.blankTicks, 60 + this.random.nextInt(80));
            case BLINK -> this.blinkTicks = Math.max(this.blinkTicks, 7);
            default -> {
            }
        }
    }

    @Nullable
    public UUID focusId() {
        return this.focusId;
    }

    public void setFocus(@Nullable ServerPlayerEntity player) {
        this.focusId = player == null ? null : player.getUuid();
    }

    public boolean isEncounterSpent() {
        return this.encounterSpent;
    }

    public void setEncounterSpent(boolean spent) {
        this.encounterSpent = spent;
    }

    // ------------------------------------------------------------------ tick

    @Override
    public void tick() {
        super.tick();

        if (this.getWorld().isClient()) {
            this.clientTick();
            return;
        }

        if (this.vanishTicks > 0 && --this.vanishTicks == 0) {
            this.vanish((ServerWorld) this.getWorld());
            return;
        }

        if (this.age % 2 == 0) {
            this.brain.tick((ServerWorld) this.getWorld());
        }
        this.tickFace();
        this.tickAura();
    }

    /**
     * Very little, and only now and then: a smear of ash where a body should be.
     * It is not a trail. A trail is something you could follow, and the whole
     * point is that you cannot.
     */
    private void tickAura() {
        if (!(this.getWorld() instanceof ServerWorld world) || this.isInvisible()) {
            return;
        }
        // Deterministic, so the look of the mod never takes a decision away
        // from the brain by draining the shared random source.
        if (this.age % 12 != 0 || (this.getId() + this.age / 12) % 3 != 0) {
            return;
        }
        world.spawnParticles(net.minecraft.particle.ParticleTypes.ASH,
                this.getX(), this.getY() + 1.1, this.getZ(),
                2, 0.35, 0.45, 0.35, 0.0);
        if (this.smileState() == SmileState.HUNT) {
            world.spawnParticles(net.minecraft.particle.ParticleTypes.SQUID_INK,
                    this.getX(), this.getY() + 0.9, this.getZ(),
                    1, 0.30, 0.40, 0.30, 0.0);
        }
    }

    private void clientTick() {
        // No particles. If you can see it, that is already enough.
    }

    /**
     * The face does its own thing. Blinks are frequent and pointless; red eyes and
     * a missing face only happen when it is under pressure.
     */
    private void tickFace() {
        if (this.blinkTicks > 0) {
            if (--this.blinkTicks == 0) {
                this.getDataTracker().set(FACE, FaceState.RED.id());
            }
            return;
        }
        if (this.blankTicks > 0) {
            if (--this.blankTicks == 0) {
                this.getDataTracker().set(FACE, FaceState.RED.id());
            }
            return;
        }
        if (this.whiteTicks > 0) {
            if (--this.whiteTicks == 0) {
                this.getDataTracker().set(FACE, FaceState.RED.id());
            }
            return;
        }

        SmileState state = this.smileState();
        if (this.random.nextInt(150) == 0) {
            this.setFaceState(FaceState.BLINK);
            return;
        }
        if ((state == SmileState.HUNT || state == SmileState.STALK) && this.random.nextInt(640) == 0) {
            this.setFaceState(FaceState.WHITE);
            return;
        }
        if ((state == SmileState.HUNT || state == SmileState.RETREAT) && this.random.nextInt(520) == 0) {
            this.setFaceState(FaceState.BLANK);
            return;
        }
        if (--this.breathCooldown <= 0) {
            this.breathCooldown = 180 + this.random.nextInt(420);
            // Nobody nearby means no breathing: getClosestPlayer can return null.
            net.minecraft.entity.player.PlayerEntity nearby = this.getWorld().getClosestPlayer(this, 22.0);
            if (nearby != null) {
                this.playSound(ModSounds.BREATH, 0.22f * SmileConfig.INSTANCE.volume, 0.62f);
            }
        }
    }

    // -------------------------------------------------------------- movement

    /** Stops dead, mid-step. It does not fidget. */
    public void freeze() {
        this.getNavigation().stop();
        Vec3d velocity = this.getVelocity();
        this.setVelocity(0.0, velocity.y, 0.0);
        this.setSprinting(false);
    }

    public void walkTo(Vec3d target, double speed) {
        this.getNavigation().startMovingTo(target.x, target.y, target.z, speed);
    }

    public void strideTo(Vec3d target, double speed) {
        this.getMoveControl().moveTo(target.x, target.y, target.z, speed);
    }

    public void lookAt(net.minecraft.entity.Entity target, float range, float change) {
        this.getLookControl().lookAt(target, range, change);
    }

    /**
     * Moves without ever being caught moving: only happens when the player who is
     * meant to find this body is not looking, and never into their field of view.
     */
    public boolean slipTo(ServerWorld world, Vec3d destination, @Nullable ServerPlayerEntity watcher) {
        // Never a long jump: it is already standing there, then it is standing
        // closer. Anything more reads as a teleporting mob.
        if (this.getPos().distanceTo(destination) > 14.0) {
            return false;
        }
        if (watcher != null) {
            if (dev.thesmile.ai.SmileSenses.isObservedBy(watcher, this)) {
                return false;
            }
            if (dev.thesmile.ai.SmileSenses.inViewCone(watcher, destination, 0.55)) {
                return false;
            }
        }
        this.getNavigation().stop();
        this.refreshPositionAndAngles(destination.x, destination.y, destination.z, this.getYaw(), 0.0f);
        this.setVelocity(Vec3d.ZERO);
        world.playSound(null, destination.x, destination.y, destination.z,
                ModSounds.PRESENCE, SoundCategory.HOSTILE, 0.18f * SmileConfig.INSTANCE.volume, 0.55f);
        return true;
    }

    /** It reaches you. Then it is simply not there any more. */
    public void grab(ServerPlayerEntity player, ServerWorld world) {
        this.setSmileState(SmileState.HUNT);
        this.getNavigation().stop();
        this.lookAt(player, 90.0f, 90.0f);

        player.damage(this.getDamageSources().mobAttack(this), 5.0f);
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS, 50, 0, false, false, true), this);
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, 240, 0, false, false, true), this);
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.NAUSEA, 260, 0, false, false, true), this);
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 60, 2, false, false, true), this);

        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                ModSounds.STING, SoundCategory.HOSTILE, 1.4f * SmileConfig.INSTANCE.volume, 0.95f);

        SmileDirector.noteGrab(player);
        this.encounterSpent = true;
        this.setSmileState(SmileState.RETREAT);
        this.vanish(world);
    }

    /**
     * A body that exists for a few seconds: it was there when you looked up, and
     * it is not there when you look again. Nothing else it does comes from this.
     */
    public void vanishAfter(int ticks) {
        this.vanishTicks = Math.max(1, ticks);
    }

    /** Ticks left before a short-lived appearance removes itself; -1 if unset. */
    public int vanishTicksLeft() {
        return this.vanishTicks;
    }

    public void vanish(ServerWorld world) {
        world.playSound(null, this.getX(), this.getY(), this.getZ(),
                ModSounds.VANISH, SoundCategory.HOSTILE, 0.8f * SmileConfig.INSTANCE.volume, 0.85f);
        this.discard();
    }

    // ---------------------------------------------------------------- damage

    /**
     * Weapons do nothing at all. There is no health bar to watch go down, and no
     * satisfaction in hitting it: it only learns that you were willing to try.
     */
    @Override
    public boolean damage(DamageSource source, float amount) {
        if (!SmileConfig.INSTANCE.invulnerable) {
            return super.damage(source, amount);
        }
        if (source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return super.damage(source, amount);
        }
        if (source.getAttacker() instanceof ServerPlayerEntity player) {
            SmileDirector.noteAttack(player);
            this.setFaceState(FaceState.BLANK);
            this.playSound(ModSounds.SILENCE, 0.9f * SmileConfig.INSTANCE.volume, 0.7f);
            this.lookAt(player, 90.0f, 90.0f);
        }
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean isPersistent() {
        return true;
    }

    @Override
    public boolean cannotDespawn() {
        return true;
    }

    @Override
    protected boolean shouldDropLoot() {
        return false;
    }

    // ----------------------------------------------------------------- audio

    @Override
    protected void playStepSound(BlockPos pos, net.minecraft.block.BlockState state) {
        // Almost nothing. A footstep you can only just hear, and cannot place.
        this.playSound(ModSounds.STEP, 0.13f * SmileConfig.INSTANCE.volume,
                0.72f + this.random.nextFloat() * 0.08f);
    }

    @Nullable
    @Override
    protected SoundEvent getAmbientSound() {
        return null;
    }

    @Nullable
    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return ModSounds.SILENCE;
    }

    @Nullable
    @Override
    protected SoundEvent getDeathSound() {
        return ModSounds.VANISH;
    }

    @Override
    protected float getSoundVolume() {
        return 0.6f;
    }

    // ------------------------------------------------------------ persistence

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        nbt.putByte("SmileState", this.smileState().id());
        nbt.putByte("Face", this.faceState().id());
        nbt.putBoolean("Spent", this.encounterSpent);
        if (this.focusId != null) {
            nbt.putString("Focus", this.focusId.toString());
        }
        nbt.put("Memory", this.memory.toNbt());
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        this.setSmileState(SmileState.byId(nbt.getByte("SmileState")));
        this.getDataTracker().set(FACE, FaceState.byId(nbt.getByte("Face")).id());
        this.encounterSpent = nbt.getBoolean("Spent");
        if (nbt.contains("Focus")) {
            try {
                this.focusId = UUID.fromString(nbt.getString("Focus"));
            } catch (IllegalArgumentException ignored) {
                this.focusId = null;
            }
        }
        if (nbt.contains("Memory")) {
            this.memory.fromNbt(nbt.getCompound("Memory"));
        }
    }
}
