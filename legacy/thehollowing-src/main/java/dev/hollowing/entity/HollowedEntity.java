package dev.hollowing.entity;

import dev.hollowing.HollowingConfig;
import dev.hollowing.dread.DreadManager;
import dev.hollowing.registry.ModSounds;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * The Hollowed.
 * <p>
 * It is very simple, and that is the point: it walks toward you only while you are
 * not looking at it. If you keep your crosshair on it, it stops dead, mid-step, and
 * waits. Look away for a second and it is closer. It does not chase by sprinting, it
 * simply closes the distance while you are not paying attention, and it can step
 * several blocks at once when your back is turned.
 * <p>
 * Nothing in your inventory hurts it. Fire does. It is a thing of the dark.
 */
public class HollowedEntity extends PathAwareEntity {
    private static final TrackedData<Boolean> FROZEN =
            DataTracker.registerData(HollowedEntity.class, TrackedDataHandlerRegistry.BOOLEAN);

    @Nullable
    private UUID stalkerId;
    private int teleportCooldown = 60;
    private int observeSoundCooldown;

    public HollowedEntity(EntityType<? extends HollowedEntity> type, World world) {
        super(type, world);
        this.setPersistent();
        this.teleportCooldown = 40 + this.random.nextInt(60);
    }

    public static DefaultAttributeContainer.Builder createHollowedAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 60.0)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, HollowingConfig.INSTANCE.stalkerSpeed)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 5.0)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, HollowingConfig.INSTANCE.stalkerTrackingRange)
                .add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, 1.0)
                .add(EntityAttributes.GENERIC_STEP_HEIGHT, 1.2);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(FROZEN, false);
    }

    public boolean isHollowFrozen() {
        return this.getDataTracker().get(FROZEN);
    }

    public void setStalkerTarget(ServerPlayerEntity player) {
        this.stalkerId = player.getUuid();
    }

    @Override
    public void tick() {
        super.tick();

        if (this.getWorld().isClient()) {
            this.clientTick();
            return;
        }

        if (this.age % 5 == 0) {
            this.serverTick((ServerWorld) this.getWorld());
        }
    }

    private void clientTick() {
        if (this.random.nextInt(3) != 0) {
            return;
        }
        Vec3d pos = this.getPos();
        this.getWorld().addParticle(ParticleTypes.ASH,
                pos.x + (this.random.nextDouble() - 0.5) * 0.9,
                pos.y + this.random.nextDouble() * 3.1,
                pos.z + (this.random.nextDouble() - 0.5) * 0.9,
                0.0, -0.004, 0.0);
    }

    private void serverTick(ServerWorld world) {
        // The dark is its home. Daytime and open sky make it come apart.
        if (world.getLightLevel(LightType.SKY, this.getBlockPos()) > 11 && world.isDay()) {
            if (this.random.nextInt(3) == 0) {
                this.fadeAway(world);
            }
            return;
        }

        ServerPlayerEntity target = this.findStalker(world);
        if (target == null) {
            this.getDataTracker().set(FROZEN, false);
            this.getNavigation().stop();
            if (this.age > 1200) {
                this.discard();
            }
            return;
        }

        double distance = Math.sqrt(this.squaredDistanceTo(target));
        boolean seen = this.isObservedBy(target);
        this.getDataTracker().set(FROZEN, seen);

        if (seen) {
            // Frozen. It does not move, it does not blink. It just looks back.
            this.getNavigation().stop();
            this.getLookControl().lookAt(target, 70.0f, 70.0f);
            if (--this.observeSoundCooldown <= 0) {
                this.playSound(ModSounds.PRESENCE, 1.5f, 0.45f + this.random.nextFloat() * 0.1f);
                this.observeSoundCooldown = 90 + this.random.nextInt(120);
            }
            return;
        }

        this.getLookControl().lookAt(target, 25.0f, 25.0f);

        if (distance < 2.6) {
            this.grab(target, world);
            return;
        }

        this.getNavigation().startMovingTo(target, 1.0);

        if (HollowingConfig.INSTANCE.allowStalkerTeleports && distance > 11.0) {
            if (--this.teleportCooldown <= 0) {
                if (this.teleportNear(target, world)) {
                    this.teleportCooldown = 50 + this.random.nextInt(80);
                } else {
                    this.teleportCooldown = 20;
                }
            }
        }
    }

    /** Only looks at players who are alive, in the same world and not in creative. */
    @Nullable
    private ServerPlayerEntity findStalker(ServerWorld world) {
        if (this.stalkerId != null) {
            for (ServerPlayerEntity player : world.getPlayers()) {
                if (player.getUuid().equals(this.stalkerId) && this.canStalk(player)) {
                    return player;
                }
            }
        }

        ServerPlayerEntity best = null;
        double bestDistance = HollowingConfig.INSTANCE.stalkerTrackingRange;
        for (ServerPlayerEntity player : world.getPlayers()) {
            if (!this.canStalk(player)) {
                continue;
            }
            // It only hunts people who are already uneasy. Warded players are invisible to it.
            if (DreadManager.get(player) < 20.0f) {
                continue;
            }
            if (DreadManager.isWarded(world, player.getBlockPos())) {
                continue;
            }
            double distance = Math.sqrt(this.squaredDistanceTo(player));
            if (distance < bestDistance) {
                bestDistance = distance;
                best = player;
            }
        }

        if (best != null) {
            this.stalkerId = best.getUuid();
        }
        return best;
    }

    private boolean canStalk(ServerPlayerEntity player) {
        return player.isAlive()
                && !player.isSpectator()
                && !player.isCreative()
                && player.getEntityWorld() == this.getEntityWorld();
    }

    /**
     * Is the player looking at it? Dot product of the look vector and the direction
     * to the entity, plus a real line of sight check.
     */
    private boolean isObservedBy(ServerPlayerEntity player) {
        Vec3d eye = player.getEyePos();
        Vec3d center = this.getBoundingBox().getCenter();
        double distance = eye.distanceTo(center);
        if (distance > 48.0) {
            return false;
        }

        Vec3d toEntity = center.subtract(eye).normalize();
        double dot = player.getRotationVec(1.0f).dotProduct(toEntity);
        double threshold = distance < 6.0 ? 0.35 : 0.72;
        return dot > threshold && player.canSee(this);
    }

    /** Steps in somewhere the player is not looking. */
    private boolean teleportNear(ServerPlayerEntity target, ServerWorld world) {
        for (int attempt = 0; attempt < 14; attempt++) {
            double angle = this.random.nextDouble() * Math.PI * 2.0;
            double radius = 4.0 + this.random.nextDouble() * 6.0;
            double x = target.getX() + Math.cos(angle) * radius;
            double z = target.getZ() + Math.sin(angle) * radius;
            BlockPos base = BlockPos.ofFloored(x, target.getY(), z);
            BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, base);

            if (Math.abs(top.getY() - base.getY()) > 6) {
                continue;
            }
            if (world.getLightLevel(LightType.SKY, top) > 12) {
                continue;
            }
            if (!world.getBlockState(top.down()).isSolidBlock(world, top.down())) {
                continue;
            }
            if (!world.getFluidState(top).isIn(FluidTags.WATER) && !world.isAir(top)) {
                continue;
            }

            world.sendEntityStatus(this, (byte) 46);
            this.refreshPositionAndAngles(top.getX() + 0.5, top.getY(), top.getZ() + 0.5, this.getYaw(), 0.0f);
            this.playSound(ModSounds.PRESENCE, 0.9f, 0.4f);
            for (int i = 0; i < 20; i++) {
                world.spawnParticles(ParticleTypes.LARGE_SMOKE,
                        x + (this.random.nextDouble() - 0.5) * 1.5,
                        top.getY() + this.random.nextDouble() * 2.2,
                        z + (this.random.nextDouble() - 0.5) * 1.5,
                        1, 0.0, 0.05, 0.0, 0.01);
            }
            return true;
        }
        return false;
    }

    private void grab(ServerPlayerEntity target, ServerWorld world) {
        this.getNavigation().stop();
        this.getLookControl().lookAt(target, 90.0f, 90.0f);

        target.damage(this.getDamageSources().mobAttack(this), 5.0f);
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, 200, 0, false, false, true), this);
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.NAUSEA, 260, 0, false, false, true), this);
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 80, 2, false, false, true), this);

        DreadManager.jumpscare(target);
        world.playSound(null, target.getX(), target.getY(), target.getZ(),
                ModSounds.STING, SoundCategory.HOSTILE, 1.8f, 1.0f);

        for (int i = 0; i < 40; i++) {
            world.spawnParticles(ParticleTypes.LARGE_SMOKE,
                    target.getX() + (this.random.nextDouble() - 0.5) * 3.0,
                    target.getY() + this.random.nextDouble() * 3.0,
                    target.getZ() + (this.random.nextDouble() - 0.5) * 3.0,
                    1, 0.0, 0.02, 0.0, 0.02);
        }

        this.discard();
    }

    private void fadeAway(ServerWorld world) {
        world.spawnParticles(ParticleTypes.ASH, this.getX(), this.getY() + 1.4, this.getZ(),
                30, 0.6, 1.4, 0.6, 0.01);
        this.discard();
    }

    /** Weapons do nothing. Fire is the only thing that reaches it. */
    @Override
    public boolean damage(DamageSource source, float amount) {
        if (source.isIn(DamageTypeTags.IS_FIRE) || source.isIn(DamageTypeTags.IS_EXPLOSION)) {
            return super.damage(source, amount * 0.6f);
        }

        if (source.getAttacker() instanceof ServerPlayerEntity player) {
            DreadManager.addDread(player, 2.5f);
            player.sendMessage(net.minecraft.text.Text.translatable("message.thehollowing.immune")
                    .formatted(net.minecraft.util.Formatting.DARK_GRAY), true);
        }

        this.playSound(ModSounds.FREEZE, 1.2f, 0.5f);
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
    protected void playStepSound(BlockPos pos, BlockState state) {
        this.playSound(ModSounds.STEP, 0.12f, 0.65f + this.random.nextFloat() * 0.1f);
    }

    @Nullable
    @Override
    protected SoundEvent getAmbientSound() {
        return this.random.nextInt(4) == 0 ? ModSounds.PRESENCE : null;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return ModSounds.FREEZE;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return ModSounds.FREEZE;
    }

    @Override
    protected float getSoundVolume() {
        return 1.4f;
    }
}
