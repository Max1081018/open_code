package dev.thesmile.ai;

import dev.thesmile.dialogue.DialogueEngine;
import dev.thesmile.entity.Gesture;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.item.ModItems;
import dev.thesmile.registry.ModSounds;
import dev.thesmile.story.SmileChapterManager;
import dev.thesmile.story.SmileDialogueManager;
import dev.thesmile.story.SmileStory;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * White Smile's mind. What it does depends on what it has become.
 * <ul>
 * <li>{@link WhitePhase#SPECTRAL}: a helpless companion. It keeps close, waves
 * when it is looked at, beckons toward what it wants, and asks.</li>
 * <li>{@link WhitePhase#COMPLETE}: grateful, warm, and always a little too
 * close.</li>
 * <li>{@link WhitePhase#TURNING}: it no longer moves while watched, and it is
 * always nearer than it was the last time the player turned round.</li>
 * <li>{@link WhitePhase#HOSTILE}: a stalker. It only approaches when unseen,
 * and at the highest {@link HorrorStage} it can and will hurt the player.</li>
 * </ul>
 */
public final class WhiteBrain {
    private final WhiteSmileEntity body;
    @Nullable
    private ServerPlayerEntity focusCache;
    private int ticks;
    private int observedTicks;
    private int nextIdleLine = 1200;
    private int waveCooldown;
    private int strikeCooldown = 200;
    private int reach;
    private int repelled;
    /** A short appearance (a visit, a window) rather than the companion. */
    private boolean visitor;

    public WhiteBrain(WhiteSmileEntity body) {
        this.body = body;
    }

    public void setFocus(ServerPlayerEntity player) {
        this.focusCache = player;
        this.body.setFocusId(player.getUuid());
    }

    public void setVisitor(boolean visitor) {
        this.visitor = visitor;
    }

    public boolean isVisitor() {
        return this.visitor;
    }

    @Nullable
    public ServerPlayerEntity focus(ServerWorld world) {
        if (this.focusCache != null && !this.focusCache.isRemoved()
                && this.focusCache.getEntityWorld() == world) {
            return this.focusCache;
        }
        UUID id = this.body.focusId();
        if (id == null) {
            return null;
        }
        if (world.getPlayerByUuid(id) instanceof ServerPlayerEntity player) {
            this.focusCache = player;
            return player;
        }
        ServerPlayerEntity test = SmileDirector.offlineTestPlayer(id);
        if (test != null && test.getEntityWorld() == world) {
            this.focusCache = test;
            return test;
        }
        return null;
    }

    // ------------------------------------------------------------------ tick

    public void tick(ServerWorld world) {
        ServerPlayerEntity player = this.focus(world);
        this.ticks++;
        if (player == null || !player.isAlive()) {
            if (this.ticks > 40) {
                this.body.vanish();
            }
            return;
        }
        if (this.waveCooldown > 0) {
            this.waveCooldown--;
        }
        if (this.strikeCooldown > 0) {
            this.strikeCooldown--;
        }
        if (this.repelled > 0) {
            this.body.freeze();
            if (--this.repelled == 0) {
                this.body.vanish();
            }
            return;
        }
        if (this.reach > 0) {
            this.reachTick(world, player);
            return;
        }

        boolean observed = SmileSenses.isObservedBy(player, this.body);
        this.observedTicks = observed ? this.observedTicks + 1 : 0;
        double distance = this.body.distanceTo(player);
        SmileStory story = SmileDirector.story(player);
        if (observed) {
            story.white.lastSeenAt = world.getTime();
        }
        this.body.getLookControl().lookAt(player, 30.0f, 30.0f);

        // Black Smile does not let it near.
        if (this.ticks % 20 == 0 && this.body.phase().stage() >= WhitePhase.TURNING.stage()) {
            for (SmileEntity black : world.getEntitiesByClass(SmileEntity.class,
                    this.body.getBoundingBox().expand(4.0), Entity::isAlive)) {
                this.repelledBy(world, black);
                return;
            }
        }

        switch (this.body.phase()) {
            case SPECTRAL -> this.companion(world, player, observed, distance, story, 3.5, 7.0);
            case COMPLETE -> this.companion(world, player, observed, distance, story, 2.2, 4.5);
            case TURNING -> this.turning(world, player, observed, distance, story);
            case HOSTILE -> this.stalk(world, player, observed, distance, story);
        }
    }

    /** Stays close, like a pet that wants something. */
    private void companion(ServerWorld world, ServerPlayerEntity player, boolean observed, double distance,
                           SmileStory story, double near, double far) {
        if (this.visitor) {
            this.visit(world, player, observed, distance);
            return;
        }
        this.body.setStandingStill(false);
        if (distance > 48.0) {
            this.body.vanish(); // the director brings it back somewhere sensible
            return;
        }
        if (distance > far) {
            if (this.ticks % 8 == 0) {
                this.body.walkTo(SmileSenses.between(this.body, player, near + 0.5), distance > 14.0 ? 1.25 : 0.95);
            }
        } else if (distance < near - 1.2) {
            this.body.freeze();
        } else if (this.ticks % 40 == 0) {
            this.body.freeze();
        }
        if (observed && this.observedTicks == 40 && this.waveCooldown == 0) {
            this.body.gesture(story.white.pending.isEmpty() ? Gesture.WAVE : Gesture.PLEAD);
            this.waveCooldown = 900;
        }
        // Points the way to what it wants, without words.
        if (this.ticks % 600 == 300 && !this.body.isGesturing()) {
            this.body.gesture(this.body.phase() == WhitePhase.SPECTRAL ? Gesture.BECKON : Gesture.HEAD_TILT);
        }
        this.idleTalk(world, player, story);
    }

    /** Still friendly. Never moves while it is looked at. */
    private void turning(ServerWorld world, ServerPlayerEntity player, boolean observed, double distance,
                         SmileStory story) {
        if (this.visitor) {
            this.visit(world, player, observed, distance);
            return;
        }
        if (observed) {
            this.body.freeze();
            this.body.setStandingStill(true);
            if (this.observedTicks == 60 && world.getRandom().nextInt(3) == 0) {
                this.body.gesture(Gesture.HEAD_SNAP);
                this.body.playAt(world, ModSounds.WHITE_LAUGH, 0.35f, 1.1f);
            }
        } else {
            this.body.setStandingStill(false);
            if (distance > 3.0 && this.ticks % 6 == 0) {
                this.body.walkTo(SmileSenses.between(this.body, player, 2.0), 1.15);
            }
            if (distance > 40.0) {
                this.body.vanish();
            }
        }
        this.idleTalk(world, player, story);
    }

    /** It has stopped pretending. */
    private void stalk(ServerWorld world, ServerPlayerEntity player, boolean observed, double distance,
                       SmileStory story) {
        HorrorStage stage = HorrorStage.of(story);
        if (observed) {
            this.body.freeze();
            this.body.setStandingStill(true);
            if (this.observedTicks == 20) {
                this.body.gesture(Gesture.HEAD_SNAP);
            }
            if (this.observedTicks > 70 || (distance < 6.0 && this.observedTicks > 10)) {
                this.body.playAt(world, ModSounds.WHITE_CLOSE, 0.6f, 0.9f);
                this.body.vanish();
            }
            return;
        }
        this.body.setStandingStill(false);
        if (distance > 2.2) {
            if (this.ticks % 4 == 0) {
                this.body.walkTo(player.getPos(), distance > 12.0 ? 1.5 : 1.25);
            }
            if (this.ticks % 120 == 0) {
                this.body.playAt(world, ModSounds.WHITE_BREATH, 0.5f, 0.9f);
            }
        } else if (stage == HorrorStage.DANGER) {
            this.body.freeze();
            this.body.faceTowards(player.getPos());
            if (this.strikeCooldown == 0) {
                this.body.gesture(Gesture.REACH);
                this.body.playAt(world, ModSounds.WHITE_SHRIEK, 0.9f, 1.0f);
                this.reach = 8;
            } else if (this.ticks % 50 == 0) {
                // Not yet. It stands right behind you and breathes.
                this.body.playAt(world, ModSounds.WHITE_BREATH, 0.7f, 0.8f);
            }
        } else {
            // Below the last stage it only gets close enough for you to feel it, and leaves.
            this.body.playAt(world, ModSounds.WHITE_CLOSE, 0.8f, 0.9f);
            SmileDirector.cinematic(player, "flash", 5, 0.5f);
            this.body.vanish();
        }
        if (this.ticks > 20 * 120) {
            this.body.vanish();
        }
        this.idleTalk(world, player, story);
    }

    /** The lunge at the last stage. It lands only if you are still there. */
    private void reachTick(ServerWorld world, ServerPlayerEntity player) {
        this.body.freeze();
        if (--this.reach == 0) {
            if (this.body.distanceTo(player) < 3.0 && !player.isCreative() && !player.isSpectator()) {
                player.damage(world.getDamageSources().mobAttack(this.body), 5.0f);
                Vec3d push = player.getPos().subtract(this.body.getPos()).normalize().multiply(0.6);
                player.addVelocity(push.x, 0.25, push.z);
                player.velocityModified = true;
                SmileDirector.cinematic(player, "flash", 10, 0.9f);
                SmileDirector.story(player).white.strikes++;
            }
            this.strikeCooldown = 20 * 40;
            this.body.vanishAfter(10);
        }
    }

    /** A short visit: it stands outside, looks in, and goes. */
    private void visit(ServerWorld world, ServerPlayerEntity player, boolean observed, double distance) {
        this.body.freeze();
        this.body.setStandingStill(true);
        if (observed && this.observedTicks == 20) {
            this.body.gesture(this.body.phase() == WhitePhase.SPECTRAL ? Gesture.WAVE : Gesture.HEAD_TILT);
        }
        if (this.observedTicks > 80 || distance < 5.0) {
            this.body.vanish();
        }
    }

    private void idleTalk(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        if (--this.nextIdleLine > 0) {
            return;
        }
        this.nextIdleLine = 1600 + world.getRandom().nextInt(2400);
        if (world.getTime() - story.white.lastSpokeAt < 1200 || this.body.distanceTo(player) > 16.0) {
            return;
        }
        DialogueEngine.speak(world, player, "idle", 10);
    }

    // ------------------------------------------------------------ reactions

    /** Black Smile stood in its way. It flinches, hisses, and goes. */
    public void repelledBy(ServerWorld world, SmileEntity black) {
        if (this.repelled > 0) {
            return;
        }
        this.body.faceTowards(black.getPos());
        this.body.gesture(Gesture.FLINCH);
        this.body.playAt(world, ModSounds.WHITE_SHRIEK, 0.45f, 1.3f);
        this.repelled = 24;
    }

    public void onStruck(ServerWorld world, ServerPlayerEntity player) {
        SmileStory story = SmileDirector.story(player);
        if (this.body.phase() == WhitePhase.SPECTRAL) {
            story.white.cruelty++;
        }
        DialogueEngine.speak(world, player, "struck", 8);
        if (this.body.phase() == WhitePhase.HOSTILE) {
            this.body.vanishAfter(6);
        }
    }

    /** Right click. Hand it what it asked for, or the book. */
    public boolean onInteract(ServerWorld world, ServerPlayerEntity player, Hand hand) {
        ItemStack stack = player.getStackInHand(hand);
        SmileStory story = SmileDirector.story(player);
        Chapter chapter = Chapter.byId(story.chapter);
        this.body.faceTowards(player.getEyePos());

        if (stack.isOf(ModItems.PALE_FRAGMENT) && chapter == Chapter.WHITE_HELP && story.whiteRequest == 0) {
            stack.decrementUnlessCreative(1, player);
            story.whiteHelps++;
            story.white.helps++;
            story.white.rapport = MathHelper.clamp(story.white.rapport + 0.1f, -1.0f, 1.0f);
            this.body.setMaterialized(this.body.materialized() + 0.22f);
            this.body.gesture(Gesture.PLEAD);
            this.body.playAt(world, ModSounds.RITUAL_OFFER, 0.7f, 1.3f);
            world.spawnParticles(dev.thesmile.registry.ModParticles.SPECTRAL_WISP, this.body.getX(),
                    this.body.getY() + 1.0, this.body.getZ(), 18, 0.3, 0.6, 0.3, 0.02);
            if (story.whiteHelps >= 3) {
                story.whiteRequest = 1;
                DialogueEngine.speak(world, player, "request_home", 50);
            } else {
                DialogueEngine.speak(world, player, "fragment_given", 20);
            }
            return true;
        }

        if (stack.isOf(ModItems.FORGOTTEN_RITUAL) && chapter.atLeast(Chapter.SECOND_SUMMONING)
                && chapter.before(Chapter.FINAL)) {
            // Giving it the book is a choice, and it is the last one.
            stack.decrementUnlessCreative(1, player);
            DialogueEngine.speak(world, player, "join", 5);
            SmileChapterManager.ending(world, player, SmileChapterManager.ENDING_JOINED);
            return true;
        }

        if (this.waveCooldown == 0) {
            this.body.gesture(this.body.phase().stage() >= WhitePhase.TURNING.stage() ? Gesture.HEAD_TILT : Gesture.WAVE);
            this.waveCooldown = 200;
        }
        if (world.getTime() - story.white.lastSpokeAt > 200) {
            story.white.lastSpokeAt = world.getTime();
            String topic = chapter == Chapter.WHITE_HELP && story.whiteRequest == 0 ? "fragments" : "idle";
            if (!DialogueEngine.speak(world, player, topic, 10)) {
                SmileDialogueManager.say(world, player, "...", 10);
            }
        }
        return true;
    }

    // ------------------------------------------------------------ persistence

    public NbtCompound toNbt() {
        NbtCompound nbt = new NbtCompound();
        nbt.putBoolean("Visitor", this.visitor);
        nbt.putInt("StrikeCooldown", this.strikeCooldown);
        return nbt;
    }

    public void fromNbt(NbtCompound nbt) {
        this.visitor = nbt.getBoolean("Visitor");
        this.strikeCooldown = nbt.contains("StrikeCooldown") ? nbt.getInt("StrikeCooldown") : 200;
    }
}
