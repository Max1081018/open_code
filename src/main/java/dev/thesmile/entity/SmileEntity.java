package dev.thesmile.entity;

import dev.thesmile.SmileConfig;
import dev.thesmile.ai.BlackBrain;
import dev.thesmile.ai.SmileDirector;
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
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

/**
 * BLACK SMILE.
 * <p>
 * Pitch black, glowing red eyes, a white grin. It looks like the monster in the
 * story, and it is the only thing in the story that is on the player's side. It
 * never hurts anyone. It watches, it warns with a word or two, it gets in White
 * Smile's way, and it leaves before anyone can ask it why.
 */
public class SmileEntity extends SmileBodyEntity {
    private static final TrackedData<Byte> FACE =
            DataTracker.registerData(SmileEntity.class, TrackedDataHandlerRegistry.BYTE);

    private final BlackBrain brain;

    public SmileEntity(EntityType<? extends SmileEntity> type, World world) {
        super(type, world);
        this.brain = new BlackBrain(this);
    }

    public static DefaultAttributeContainer.Builder createSmileAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 60.0)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.27)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 64.0)
                .add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, 1.0);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(FACE, FaceState.RED.id());
    }

    public BlackBrain brain() {
        return this.brain;
    }

    public FaceState face() {
        return FaceState.byId(this.getDataTracker().get(FACE));
    }

    public void setFace(FaceState face) {
        this.getDataTracker().set(FACE, face.id());
    }

    @Override
    protected void serverTick(ServerWorld world) {
        this.brain.tick(world);
    }

    @Override
    protected void clientTick() {
        // A little ash comes off it while it moves, never while it stands still.
        double speed = this.getVelocity().horizontalLengthSquared();
        if (speed > 0.0004 && this.random.nextInt(6) == 0) {
            this.getWorld().addParticle(ModParticles.VOID_ASH,
                    this.getX() + (this.random.nextDouble() - 0.5) * 0.6,
                    this.getY() + 0.2 + this.random.nextDouble() * 1.6,
                    this.getZ() + (this.random.nextDouble() - 0.5) * 0.6, 0.0, -0.01, 0.0);
        }
    }

    @Override
    protected SoundEvent appearSound() {
        return ModSounds.BLACK_APPEAR;
    }

    @Override
    protected SoundEvent vanishSound() {
        return ModSounds.BLACK_VANISH;
    }

    @Override
    protected void arrivalParticles(ServerWorld world) {
        world.spawnParticles(ModParticles.VOID_ASH, this.getX(), this.getY() + 1.0, this.getZ(),
                26, 0.3, 0.9, 0.3, 0.01);
    }

    @Override
    protected void departureParticles(ServerWorld world) {
        world.spawnParticles(ModParticles.VOID_ASH, this.getX(), this.getY() + 1.0, this.getZ(),
                40, 0.35, 0.9, 0.35, 0.03);
    }

    @Override
    protected void onStruck(ServerWorld world, ServerPlayerEntity player) {
        SmileStory.BlackMemory memory = SmileDirector.story(player).black;
        memory.struck++;
        memory.trust = MathHelper.clamp(memory.trust - 0.15f, -1.0f, 1.0f);
        this.brain.onStruck(world, player);
    }

    /** Its feet make a sound, but less of one than they should. */
    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        if (this.getWorld() instanceof ServerWorld world && this.random.nextInt(2) == 0) {
            // The block's own footstep, the way every mob sounds, only heavier.
            BlockSoundGroup group = state.getSoundGroup();
            world.playSound(null, this.getX(), this.getY(), this.getZ(), group.getStepSound(),
                    SoundCategory.HOSTILE, group.getVolume() * 0.3f * SmileConfig.INSTANCE.volume,
                    group.getPitch() * (0.72f + this.random.nextFloat() * 0.1f));
        }
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        nbt.putByte("Face", this.face().id());
        nbt.put("SmileBrain", this.brain.toNbt());
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        this.setFace(FaceState.byId(nbt.getByte("Face")));
        this.brain.fromNbt(nbt.getCompound("SmileBrain"));
    }
}
