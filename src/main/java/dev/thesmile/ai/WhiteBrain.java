package dev.thesmile.ai;

import dev.thesmile.entity.Gesture;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.registry.ModSounds;
import dev.thesmile.story.SmileStory;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * White Smile's mind. It comes late, and it never says anything.
 * <ul>
 * <li>{@link WhitePhase#SPECTRAL}: the first nights it is here. Far away, pale,
 * standing still in the open; gone if you walk towards it or stare too long.</li>
 * <li>{@link WhitePhase#TURNING}: it no longer moves while watched, and it is
 * always nearer than it was the last time the player turned round. Close
 * enough to touch, it is gone.</li>
 * <li>{@link WhitePhase#HOSTILE}: a stalker. It only approaches when unseen,
 * and at the highest {@link HorrorStage} it can and will hurt the player.</li>
 * </ul>
 * A visit (a window, the bed in the morning) is always short: it stands, it
 * is seen, it goes.
 */
public final class WhiteBrain {
    private final WhiteSmileEntity body;
    @Nullable
    private ServerPlayerEntity focusCache;
    private int ticks;
    private int observedTicks;
    private int waveCooldown;
    private int strikeCooldown = 200;
    private int reach;
    private int repelled;
    /** A short appearance (a visit, a window, the first sighting) rather than a hunt. */
    private boolean visitor;
    /** Standing over the bed when the player wakes. */
    private boolean bedside;
    /** It was stared at for a while; once the player looks away it moves somewhere else. */
    private boolean seenLong;
    @Nullable
    private Vec3d relocateTo;
    private int relocateTicks;
    /** Which side of the player it likes to stand on: -1 left, 1 right. */
    private final int side;

    public WhiteBrain(WhiteSmileEntity body) {
        this.body = body;
        this.side = (body.getUuid().hashCode() & 1) == 0 ? 1 : -1;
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

    public void setBedside(boolean bedside) {
        this.bedside = bedside;
    }

    @Nullable
    public ServerPlayerEntity focus(ServerWorld world) {
        if (this.focusCache != null && !this.focusCache.isRemoved()
                && this.focusCache.getEntityWorld() == world) {
            return this.focusCache;
        }
        UUID id = this.body.focusId();
        if (id == null) {
            // The mod always gives its own a player, so this one was put there by hand
            // (a spawn egg or /summon): it takes the nearest player.
            this.body.setPlacedByHand(true);
            ServerPlayerEntity nearest = SmileDirector.nearestPlayer(world, this.body, 48.0);
            if (nearest != null) {
                this.setFocus(nearest);
            }
            return nearest;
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
            if (this.body.placedByHand()) {
                // Its player died or went somewhere else: it stays where it was put
                // and takes whoever comes near next.
                this.body.freeze();
                this.body.setStandingStill(true);
                this.focusCache = null;
                this.body.setFocusId(null);
                return;
            }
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

        if (observed) {
            story.white.sightings += this.observedTicks == 1 ? 1 : 0;
        }
        if (this.body.placedByHand()) {
            // Put down by hand: it stays and watches until it is hit.
            this.body.freeze();
            this.body.setStandingStill(true);
            if (observed && this.observedTicks == 50) {
                this.body.gesture(Gesture.HEAD_TILT);
            }
            return;
        }
        if (this.visitor || this.bedside) {
            this.visit(world, player, observed, distance);
            return;
        }
        switch (this.body.phase()) {
            case SPECTRAL, COMPLETE -> this.watchFar(world, player, observed, distance);
            case TURNING -> this.turning(world, player, observed, distance, story);
            case HOSTILE -> this.stalk(world, player, observed, distance, story);
        }
    }

    /** The early nights: still, far off, and gone when you come for it. */
    private void watchFar(ServerWorld world, ServerPlayerEntity player, boolean observed, double distance) {
        this.body.freeze();
        this.body.setStandingStill(true);
        if (observed && this.observedTicks == 50) {
            this.body.gesture(Gesture.HEAD_TILT);
        }
        if (distance < 14.0 || this.observedTicks > 110 || this.ticks > 20 * 60) {
            this.body.vanish();
        }
    }

    /** Never moves while it is looked at. Always nearer when you look again. */
    private void turning(ServerWorld world, ServerPlayerEntity player, boolean observed, double distance,
                         SmileStory story) {
        if (distance < 3.0) {
            // Close enough to feel. It is gone before you can.
            this.body.playAt(world, ModSounds.WHITE_CLOSE, 0.8f, 0.9f);
            SmileDirector.cinematic(player, "flash", 5, 0.6f);
            this.body.vanish();
            return;
        }
        if (observed) {
            this.body.freeze();
            this.body.setStandingStill(true);
            if (this.observedTicks == 60 && world.getRandom().nextInt(3) == 0) {
                this.body.gesture(Gesture.HEAD_SNAP);
            }
            if (this.observedTicks > 160) {
                this.body.vanish();
            }
        } else {
            this.body.setStandingStill(false);
            PlayerModel model = PlayerModel.of(player);
            // It moves when its steps are covered by yours, or you are busy.
            boolean cover = model.moving() || model.busy(player, world.getTime());
            if (distance > 3.0 && this.ticks % 6 == 0) {
                if (cover || this.ticks % 60 < 12) {
                    this.body.walkTo(PlayerModel.behind(player, 2.5), cover ? 1.15 : 0.75);
                } else {
                    this.body.freeze();
                }
            }
            if (distance > 40.0 || this.ticks > 20 * 120) {
                this.body.vanish();
            }
        }
    }

    /**
     * It has stopped pretending. It hunts the way a person would if they could
     * not be seen moving:
     * <ul>
     * <li>never moves while watched; stared at long enough, it relocates the
     * moment the player looks away instead of simply coming on;</li>
     * <li>moves while the player's own steps cover it, or while they are busy
     * (in a chest, digging, looking down), and creeps when they stand and listen;</li>
     * <li>a player who keeps spinning round has taught it to wait for a busy moment;</li>
     * <li>comes in from behind, and cuts the corner when the player runs;</li>
     * <li>will not come into the light. Carry a torch.</li>
     * </ul>
     */
    private void stalk(ServerWorld world, ServerPlayerEntity player, boolean observed, double distance,
                       SmileStory story) {
        HorrorStage stage = HorrorStage.of(story);
        PlayerModel model = PlayerModel.of(player);
        long now = world.getTime();
        if (observed) {
            this.body.freeze();
            this.body.setStandingStill(true);
            this.relocateTicks = 0;
            if (this.observedTicks == 20) {
                this.body.gesture(Gesture.HEAD_SNAP);
            }
            if (this.observedTicks > 40) {
                this.seenLong = true;
            }
            if ((distance < 6.0 && this.observedTicks > 10) || this.observedTicks > 240) {
                this.body.playAt(world, ModSounds.WHITE_CLOSE, 0.6f, 0.9f);
                this.body.vanish();
            }
            return;
        }
        this.body.setStandingStill(false);

        // Looked at for too long: as soon as the eyes leave it, it is somewhere else.
        if (this.seenLong) {
            this.seenLong = false;
            BlockPos hide = SmileSenses.findHiddenSpot(world, player, this.body,
                    Math.max(6.0, distance - 4.0), distance + 4.0);
            if (hide != null) {
                this.relocateTo = Vec3d.ofBottomCenter(hide);
                this.relocateTicks = 80;
            }
        }
        if (this.relocateTicks > 0 && this.relocateTo != null) {
            this.relocateTicks--;
            if (this.ticks % 5 == 0) {
                this.body.walkTo(this.relocateTo, 1.45);
            }
            if (this.body.getPos().squaredDistanceTo(this.relocateTo) < 2.0) {
                this.relocateTicks = 0;
            }
            return;
        }

        // Light keeps it out. It waits at the edge of it.
        if (PlayerModel.lit(world, player) && distance < 11.0) {
            if (distance >= 9.0) {
                this.body.freeze(); // at the edge of the light: it waits there
            } else if (this.ticks % 10 == 0) {
                // Too far in: it backs out (stopping it every tick would leave it stuck where it is).
                Vec3d away = this.body.getPos().subtract(player.getPos());
                if (away.lengthSquared() > 1.0e-4) {
                    this.body.walkTo(player.getPos().add(away.normalize().multiply(10.0)), 1.1);
                }
            }
            if (this.ticks % 90 == 0) {
                this.body.playAt(world, ModSounds.WHITE_BREATH, 0.4f, 0.8f);
            }
            if (this.ticks > 20 * 180) {
                this.body.vanish();
            }
            return;
        }

        boolean cover = model.moving() || model.busy(player, now);
        // On a red night it stops being careful.
        boolean red = RedNight.active(world, player, story);
        boolean wary = model.paranoia() >= 3.0f && !red;
        // Without cover it creeps, a few steps at a time; a player who keeps
        // checking behind them gets nothing at all until they are busy.
        boolean advance = cover || (!wary && this.ticks % 40 < (red ? 32 : 24));
        if (distance > 2.2) {
            if (advance) {
                if (this.ticks % 4 == 0) {
                    Vec3d target = distance > 10.0
                            ? model.predict(player.getPos(), (int) (distance * 3.0))
                            : PlayerModel.behind(player, 1.2);
                    this.body.walkTo(target, distance > 12.0 ? 1.5 : cover ? 1.3 : 0.9);
                }
                if (cover && this.ticks % 120 == 0) {
                    this.body.playAt(world, ModSounds.WHITE_BREATH, 0.5f, 0.9f);
                }
            } else {
                this.body.freeze();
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
    }

    /** For the tests: the lunge, starting now. */
    void lungeNow() {
        this.reach = 8;
    }

    /** The lunge at the last stage. It lands only if you are still there. */
    private void reachTick(ServerWorld world, ServerPlayerEntity player) {
        this.body.freeze();
        if (--this.reach == 0) {
            // A door shut in its face, or a wall between them, and it misses.
            if (this.body.distanceTo(player) < 3.0 && !player.isCreative() && !player.isSpectator()
                    && this.body.canSee(player)) {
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

    /** A short visit: it stands outside, looks in, and goes. At the bed, it is gone almost at once. */
    private void visit(ServerWorld world, ServerPlayerEntity player, boolean observed, double distance) {
        this.body.freeze();
        this.body.setStandingStill(true);
        if (this.bedside) {
            if (observed && this.observedTicks == 1) {
                this.body.playAt(world, ModSounds.HEARTBEAT, 0.8f, 1.0f);
            }
            if (observed && this.observedTicks == 10) {
                this.body.gesture(Gesture.HEAD_SNAP);
                this.body.faceTowards(player.getEyePos());
            }
            if (observed && this.observedTicks > 22 || distance < 1.6 || this.ticks > 20 * 20) {
                this.body.playAt(world, ModSounds.WHITE_CLOSE, 0.7f, 0.9f);
                this.body.vanish();
            }
            return;
        }
        if (observed && this.observedTicks == 20) {
            this.body.gesture(this.body.phase() == WhitePhase.SPECTRAL ? Gesture.WAVE : Gesture.HEAD_TILT);
        }
        if (this.observedTicks > 80 || distance < (this.body.phase() == WhitePhase.SPECTRAL ? 14.0 : 5.0)) {
            this.body.vanish();
        }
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

    /** It does not mind being hit. It remembers, and it goes. */
    public void onStruck(ServerWorld world, ServerPlayerEntity player) {
        SmileStory story = SmileDirector.story(player);
        story.white.struck++;
        this.body.gesture(Gesture.HEAD_SNAP);
        this.body.vanishAfter(6);
    }

    /** Right click. It only looks at you. */
    public boolean onInteract(ServerWorld world, ServerPlayerEntity player, Hand hand) {
        this.body.faceTowards(player.getEyePos());
        if (this.waveCooldown == 0) {
            this.body.gesture(Gesture.HEAD_TILT);
            this.waveCooldown = 200;
        }
        return true;
    }

    // ------------------------------------------------------------ persistence

    public NbtCompound toNbt() {
        NbtCompound nbt = new NbtCompound();
        nbt.putBoolean("Visitor", this.visitor);
        nbt.putBoolean("Bedside", this.bedside);
        nbt.putInt("StrikeCooldown", this.strikeCooldown);
        return nbt;
    }

    public void fromNbt(NbtCompound nbt) {
        this.visitor = nbt.getBoolean("Visitor");
        this.bedside = nbt.getBoolean("Bedside");
        this.strikeCooldown = nbt.contains("StrikeCooldown") ? nbt.getInt("StrikeCooldown") : 200;
    }
}
