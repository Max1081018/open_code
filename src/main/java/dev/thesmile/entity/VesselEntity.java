package dev.thesmile.entity;

import dev.thesmile.registry.ModParticles;
import dev.thesmile.registry.ModSounds;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

/**
 * What the first ritual actually summons: one body with two heads, a black one
 * and a white one, that slowly pull apart. It exists only for the length of the
 * ritual; {@link dev.thesmile.story.SmileRitualManager} drives its split and
 * replaces it with the two of them when the split is complete.
 */
public class VesselEntity extends SmileBodyEntity {
    private static final TrackedData<Float> SPLIT =
            DataTracker.registerData(VesselEntity.class, TrackedDataHandlerRegistry.FLOAT);

    private int life;

    public VesselEntity(EntityType<? extends VesselEntity> type, World world) {
        super(type, world);
    }

    public static DefaultAttributeContainer.Builder createAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 60.0)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.0)
                .add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, 1.0);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(SPLIT, 0.0f);
    }

    /** 0 = one body, 1 = two heads torn fully apart. */
    public float split() {
        return this.getDataTracker().get(SPLIT);
    }

    public void setSplit(float split) {
        this.getDataTracker().set(SPLIT, MathHelper.clamp(split, 0.0f, 1.0f));
    }

    @Override
    public boolean hasNoGravity() {
        return true;
    }

    @Override
    protected void serverTick(ServerWorld world) {
        this.freeze();
        this.setVelocity(0.0, 0.0, 0.0);
        // A vessel that outlives its ritual (a crash, a reload mid-ritual) is
        // not left standing in the world.
        if (++this.life > 20 * 60 && !this.isLeaving()) {
            this.vanish();
        }
        if (this.life % 4 == 0) {
            world.spawnParticles(ModParticles.RITUAL_GLYPH, this.getX(), this.getY() + 0.2, this.getZ(),
                    1, 0.6, 0.1, 0.6, 0.01);
        }
    }

    @Override
    protected void clientTick() {
        if (this.random.nextInt(3) == 0) {
            boolean white = this.random.nextBoolean();
            double side = (white ? -0.35 : 0.35) * (0.5 + this.split());
            this.getWorld().addParticle(white ? ModParticles.SPECTRAL_WISP : ModParticles.VOID_ASH,
                    this.getX() + side, this.getY() + 1.6 + this.random.nextDouble() * 0.5, this.getZ(),
                    0.0, white ? 0.02 : -0.01, 0.0);
        }
    }

    @Override
    protected SoundEvent appearSound() {
        return ModSounds.RITUAL_SURGE;
    }

    @Override
    protected SoundEvent vanishSound() {
        return ModSounds.RITUAL_SPLIT;
    }

    @Override
    protected void arrivalParticles(ServerWorld world) {
        world.spawnParticles(ModParticles.RITUAL_GLYPH, this.getX(), this.getY() + 1.0, this.getZ(),
                40, 0.6, 1.0, 0.6, 0.02);
    }

    @Override
    protected void departureParticles(ServerWorld world) {
        world.spawnParticles(ModParticles.VOID_ASH, this.getX() + 0.4, this.getY() + 1.2, this.getZ(),
                30, 0.2, 0.8, 0.2, 0.03);
        world.spawnParticles(ModParticles.SPECTRAL_WISP, this.getX() - 0.4, this.getY() + 1.2, this.getZ(),
                30, 0.2, 0.8, 0.2, 0.03);
    }

    @Override
    protected void onStruck(ServerWorld world, ServerPlayerEntity player) {
        // Hitting it does nothing except make both heads look at you.
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        nbt.putFloat("Split", this.split());
        nbt.putInt("Life", this.life);
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        this.setSplit(nbt.getFloat("Split"));
        this.life = nbt.getInt("Life");
    }
}
