package dev.thesmile.entity;

import dev.thesmile.SmileConfig;
import dev.thesmile.ai.Chapter;
import dev.thesmile.ai.SmileDirector;
import dev.thesmile.ai.SmileMemory;
import dev.thesmile.ai.WhiteSmileBrain;
import dev.thesmile.registry.ModSounds;
import dev.thesmile.story.SmileChapterManager;
import dev.thesmile.story.SmileDialogueManager;
import dev.thesmile.story.SmileStory;
import dev.thesmile.item.ModItems;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * WHITE SMILE.
 * <p>
 * The solid head, the body that is mostly not there, and a completely separate
 * mind from the black one. It is calm and it can talk, which is exactly what
 * makes it the dangerous one; the black entity can barely string two words
 * together and was trying to stop this the whole time.
 * <p>
 * It is not a reskin. It has its own brain ({@link WhiteSmileBrain}), its own
 * memory, its own goals and its own relationship with the player, and its
 * behaviour changes across the story: incomplete, whole, and no longer asking.
 */
public class WhiteSmileEntity extends PathAwareEntity {
    private static final TrackedData<Byte> PHASE =
            DataTracker.registerData(WhiteSmileEntity.class, TrackedDataHandlerRegistry.BYTE);

    private final SmileMemory memory = new SmileMemory();
    private final WhiteSmileBrain brain = new WhiteSmileBrain(this);

    @Nullable
    private UUID focusId;
    private int vanishTicks = -1;
    private int breathCooldown = 120;

    public WhiteSmileEntity(EntityType<? extends WhiteSmileEntity> type, World world) {
        super(type, world);
        this.setPersistent();
        this.setCanPickUpLoot(false);
        this.experiencePoints = 0;
    }

    public static DefaultAttributeContainer.Builder createAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 260.0)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.24)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 80.0)
                .add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, 1.0)
                .add(EntityAttributes.GENERIC_STEP_HEIGHT, 1.05)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 6.0);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(PHASE, WhitePhase.SPECTRAL.id());
    }

    public WhitePhase phase() {
        return WhitePhase.byId(this.getDataTracker().get(PHASE));
    }

    public void setPhase(WhitePhase phase) {
        this.getDataTracker().set(PHASE, phase.id());
    }

    public WhiteSmileBrain brain() {
        return this.brain;
    }

    public SmileMemory memory() {
        return this.memory;
    }

    @Nullable
    public UUID focusId() {
        return this.focusId;
    }

    public void setFocus(@Nullable ServerPlayerEntity player) {
        this.focusId = player == null ? null : player.getUuid();
        this.brain.setFocus(player);
    }

    // ------------------------------------------------------------------- tick

    @Override
    public void tick() {
        super.tick();
        if (this.getWorld().isClient()) {
            return;
        }
        ServerWorld world = (ServerWorld) this.getWorld();

        if (this.vanishTicks > 0 && --this.vanishTicks == 0) {
            this.vanish(world);
            return;
        }

        if (this.age % 2 == 0) {
            this.brain.tick(world);
        }
        if (this.age % 10 == 0) {
            this.tickAura(world);
        }

        if (--this.breathCooldown <= 0) {
            this.breathCooldown = 240 + this.random.nextInt(420);
            PlayerEntity nearby = this.getWorld().getClosestPlayer(this, 20.0);
            if (nearby != null) {
                boolean hostile = this.phase() == WhitePhase.HOSTILE;
                this.playSound(hostile ? ModSounds.WHITE_STEP : ModSounds.WHITE_WHISPER,
                        0.22f * SmileConfig.INSTANCE.volume, hostile ? 0.9f : 0.85f);
            }
        }
    }

    /**
     * White Smile is made of light that does not belong to it: a slow soul
     * trail while it is incomplete, and bright end rods once it is whole. This
     * is the one thing in the mod that is allowed to look good.
     */
    private void tickAura(ServerWorld world) {
        net.minecraft.particle.SimpleParticleType particle;
        int count;
        if (this.phase() == WhitePhase.HOSTILE) {
            particle = net.minecraft.particle.ParticleTypes.SOUL_FIRE_FLAME;
            count = 3;
        } else if (this.phase() == WhitePhase.COMPLETE) {
            particle = net.minecraft.particle.ParticleTypes.END_ROD;
            count = 3;
        } else {
            particle = net.minecraft.particle.ParticleTypes.SOUL;
            count = 2;
        }
        world.spawnParticles(particle, this.getX(), this.getY() + 1.05, this.getZ(),
                count, 0.28, 0.45, 0.28, 0.0);
    }

    // ------------------------------------------------------------- interaction

    /**
     * Giving it a pale fragment. It never asks twice for the same one, and after
     * three of them it has enough of a body to need something else.
     */
    @Override
    public ActionResult interactMob(PlayerEntity player, Hand hand) {
        if (this.getWorld().isClient()) {
            return ActionResult.SUCCESS;
        }
        if (!(player instanceof ServerPlayerEntity serverPlayer)
                || !(this.getWorld() instanceof ServerWorld serverWorld)) {
            return ActionResult.PASS;
        }
        if (this.phase() != WhitePhase.SPECTRAL) {
            return ActionResult.PASS;
        }
        ItemStack stack = player.getStackInHand(hand);
        if (stack.getItem() != ModItems.PALE_FRAGMENT) {
            return ActionResult.PASS;
        }
        stack.decrement(1);
        if (stack.isEmpty()) {
            player.setStackInHand(hand, ItemStack.EMPTY);
        }

        SmileStory story = SmileDirector.story(serverPlayer);
        Chapter chapter = Chapter.byId((byte) story.chapter);
        if (chapter != Chapter.WHITE_HELP) {
            SmileDialogueManager.say(serverWorld, serverPlayer,
                    "Not yet. It is not that kind of help.", 20);
            return ActionResult.SUCCESS;
        }

        story.whiteHelps++;
        this.playSound(ModSounds.WHITE_WHISPER, 0.6f * SmileConfig.INSTANCE.volume, 0.8f);
        serverWorld.spawnParticles(net.minecraft.particle.ParticleTypes.SOUL,
                this.getX(), this.getY() + 1.0, this.getZ(),
                12, 0.35, 0.55, 0.35, 0.01);

        if (story.whiteHelps >= 3) {
            SmileDialogueManager.say(serverWorld, serverPlayer,
                    "That's enough. I can nearly stand.", 20);
            SmileChapterManager.advance(serverWorld, serverPlayer, Chapter.VILLAGE);
        } else {
            SmileDialogueManager.say(serverWorld, serverPlayer,
                    "That helped. I need two more.", 20);
        }
        return ActionResult.SUCCESS;
    }

    /** It reaches the player. Then it is not where it was. */
    public void strike(ServerPlayerEntity player, ServerWorld world) {
        player.damage(this.getDamageSources().mobAttack(this), 6.0f);
        player.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(
                net.minecraft.entity.effect.StatusEffects.DARKNESS, 200, 0, false, false, true), this);
        player.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(
                net.minecraft.entity.effect.StatusEffects.NAUSEA, 200, 0, false, false, true), this);
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                ModSounds.STING, SoundCategory.HOSTILE, 1.2f * SmileConfig.INSTANCE.volume, 1.1f);
        SmileDirector.glitch(player, 16);
        this.vanish(world);
    }

    public void vanishAfter(int ticks) {
        this.vanishTicks = Math.max(1, ticks);
    }

    public void vanish(ServerWorld world) {
        world.playSound(null, this.getX(), this.getY(), this.getZ(), ModSounds.WHITE_VANISH,
                SoundCategory.HOSTILE, 0.7f * SmileConfig.INSTANCE.volume, 0.9f);
        world.spawnParticles(net.minecraft.particle.ParticleTypes.SMOKE,
                this.getX(), this.getY() + 0.9, this.getZ(), 16, 0.3, 0.7, 0.3, 0.01);
        this.discard();
    }

    // ----------------------------------------------------------------- damage

    @Override
    public boolean damage(DamageSource source, float amount) {
        if (source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return super.damage(source, amount);
        }
        if (source.getAttacker() instanceof ServerPlayerEntity player) {
            SmileDirector.glitch(player, 6);
            this.playSound(ModSounds.WHITE_WHISPER, 0.8f * SmileConfig.INSTANCE.volume, 0.7f);
            this.lookAtEntity(player, 90.0f, 90.0f);
        }
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean cannotDespawn() {
        return true;
    }

    @Override
    protected boolean shouldDropLoot() {
        return false;
    }

    @Nullable
    @Override
    protected SoundEvent getAmbientSound() {
        return null;
    }

    @Nullable
    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return ModSounds.WHITE_WHISPER;
    }

    @Nullable
    @Override
    protected SoundEvent getDeathSound() {
        return ModSounds.WHITE_VANISH;
    }

    @Override
    protected void playStepSound(net.minecraft.util.math.BlockPos pos,
                                 net.minecraft.block.BlockState state) {
        this.playSound(ModSounds.WHITE_STEP, 0.10f * SmileConfig.INSTANCE.volume, 0.8f);
    }

    // ------------------------------------------------------------ persistence

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        nbt.putByte("WhitePhase", this.phase().id());
        if (this.focusId != null) {
            nbt.putString("Focus", this.focusId.toString());
        }
        nbt.put("Memory", this.memory.toNbt());
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        this.setPhase(WhitePhase.byId(nbt.getByte("WhitePhase")));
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
