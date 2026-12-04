package dev.thesmile.entity;

import dev.thesmile.SmileConfig;
import dev.thesmile.ai.SmileDirector;
import dev.thesmile.ai.WhiteBrain;
import dev.thesmile.registry.ModParticles;
import dev.thesmile.registry.ModSounds;
import dev.thesmile.story.SmileStory;
import net.minecraft.block.BlockState;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

/**
 * WHITE SMILE.
 * <p>
 * A plain white figure with two black dots for eyes and a small, kind smile.
 * At first only its head is really there and the rest of it is a translucent
 * suggestion of a body. Each thing the player does for it makes it more solid
 * ({@link #materialized()}), and the way it looks follows what it is becoming:
 * {@link WhitePhase#SPECTRAL}, {@link WhitePhase#COMPLETE},
 * {@link WhitePhase#TURNING}, {@link WhitePhase#HOSTILE}.
 */
public class WhiteSmileEntity extends SmileBodyEntity {
    private static final TrackedData<Byte> PHASE =
            DataTracker.registerData(WhiteSmileEntity.class, TrackedDataHandlerRegistry.BYTE);
    /** 0..1: how much of its body is really there. */
    private static final TrackedData<Float> MATERIALIZE =
            DataTracker.registerData(WhiteSmileEntity.class, TrackedDataHandlerRegistry.FLOAT);

    private final WhiteBrain brain;

    public WhiteSmileEntity(EntityType<? extends WhiteSmileEntity> type, World world) {
        super(type, world);
        this.brain = new WhiteBrain(this);
    }

    public static DefaultAttributeContainer.Builder createAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 60.0)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.26)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 64.0)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 5.0)
                .add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, 1.0);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(PHASE, WhitePhase.SPECTRAL.id());
        builder.add(MATERIALIZE, 0.15f);
    }

    public WhiteBrain brain() {
        return this.brain;
    }

    public WhitePhase phase() {
        return WhitePhase.byId(this.getDataTracker().get(PHASE));
    }

    public void setPhase(WhitePhase phase) {
        this.getDataTracker().set(PHASE, phase.id());
        if (phase.stage() >= WhitePhase.COMPLETE.stage()) {
            this.setMaterialized(1.0f);
        }
    }

    public float materialized() {
        return this.getDataTracker().get(MATERIALIZE);
    }

    public void setMaterialized(float value) {
        this.getDataTracker().set(MATERIALIZE, MathHelper.clamp(value, 0.0f, 1.0f));
    }


    @Override
    protected void serverTick(ServerWorld world) {
        this.brain.tick(world);
    }

    @Override
    protected void clientTick() {
        WhitePhase phase = this.phase();
        int chance = phase == WhitePhase.SPECTRAL ? 5 : phase == WhitePhase.HOSTILE ? 9 : 30;
        if (this.random.nextInt(chance) == 0) {
            double height = phase == WhitePhase.SPECTRAL ? 0.1 + this.random.nextDouble() * 1.1
                    : this.random.nextDouble() * 1.9;
            this.getWorld().addParticle(ModParticles.SPECTRAL_WISP,
                    this.getX() + (this.random.nextDouble() - 0.5) * 0.7,
                    this.getY() + height,
                    this.getZ() + (this.random.nextDouble() - 0.5) * 0.7, 0.0, 0.012, 0.0);
        }
    }

    @Override
    protected SoundEvent appearSound() {
        return ModSounds.WHITE_APPEAR;
    }

    @Override
    protected SoundEvent vanishSound() {
        return ModSounds.WHITE_VANISH;
    }

    @Override
    protected void arrivalParticles(ServerWorld world) {
        world.spawnParticles(ModParticles.SPECTRAL_WISP, this.getX(), this.getY() + 1.0, this.getZ(),
                22, 0.3, 0.8, 0.3, 0.01);
    }

    @Override
    protected void departureParticles(ServerWorld world) {
        world.spawnParticles(ModParticles.SPECTRAL_WISP, this.getX(), this.getY() + 1.0, this.getZ(),
                34, 0.35, 0.9, 0.35, 0.03);
    }

    @Override
    protected void onStruck(ServerWorld world, ServerPlayerEntity player) {
        SmileStory.WhiteMemory memory = SmileDirector.story(player).white;
        memory.struck++;
        memory.rapport = MathHelper.clamp(memory.rapport - 0.2f, -1.0f, 1.0f);
        this.brain.onStruck(world, player);
    }

    /** Right-clicking it hands it whatever it asked for, or just gets its attention. */
    @Override
    protected ActionResult interactMob(PlayerEntity player, Hand hand) {
        if (this.getWorld() instanceof ServerWorld world && player instanceof ServerPlayerEntity serverPlayer) {
            return this.brain.onInteract(world, serverPlayer, hand) ? ActionResult.SUCCESS : ActionResult.PASS;
        }
        return ActionResult.SUCCESS;
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        if (this.phase() == WhitePhase.SPECTRAL) {
            return; // there is nothing there to make a sound
        }
        if (this.getWorld() instanceof ServerWorld world) {
            world.playSound(null, this.getX(), this.getY(), this.getZ(), ModSounds.WHITE_STEP,
                    SoundCategory.HOSTILE, 0.25f * SmileConfig.INSTANCE.volume,
                    0.95f + this.random.nextFloat() * 0.15f);
        }
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        nbt.putByte("Phase", this.phase().id());
        nbt.putFloat("Materialized", this.materialized());
        nbt.put("SmileBrain", this.brain.toNbt());
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        this.setPhase(WhitePhase.byId(nbt.getByte("Phase")));
        if (nbt.contains("Materialized")) {
            this.setMaterialized(nbt.getFloat("Materialized"));
        }
        this.brain.fromNbt(nbt.getCompound("SmileBrain"));
    }
}
