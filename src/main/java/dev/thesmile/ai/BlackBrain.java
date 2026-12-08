package dev.thesmile.ai;

import dev.thesmile.entity.FaceState;
import dev.thesmile.entity.Gesture;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.registry.ModSounds;
import dev.thesmile.story.SmileStory;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Black Smile's mind.
 * <p>
 * It looks like the villain and behaves like a guardian that cannot explain
 * itself. It never attacks and it never speaks. What it does instead,
 * depending on its {@link Mode}: stands somewhere and watches; shadows the
 * player out of sight; steps into view to warn with a gesture; stands over the
 * bed in the morning; waits right behind the player until they turn round; and
 * puts itself between the player and White Smile. What it wants to say, it
 * writes on a sign, and not often.
 * <p>
 * It moves like something imitating a person: it stops dead mid-step when it
 * is looked at, it turns its head before its body, and when the player rushes
 * it early on it lunges, harmlessly, and is gone.
 */
public final class BlackBrain {
    public enum Mode {
        /** Stands at a distance and stares. */
        WATCH,
        /** Follows out of sight, freezes when seen. */
        SHADOW,
        /** Steps into view, gestures, leaves. */
        WARN,
        /** Stands between the player and White Smile. */
        INTERCEPT,
        /** Nothing more to do here. */
        LEAVE,
        /** Standing over the bed when the player wakes up. */
        BEDSIDE,
        /** Right behind the player, keeping behind them, until they turn round. */
        BEHIND,
        /**
         * Far away, it moves as the player moves, reflected: step towards it and
         * it steps towards you; stop and it stops. While not looked at, it creeps.
         */
        MIRROR,
        /** Half hidden behind a corner, leaning out. Gone the moment it is looked at properly. */
        PEEK
    }

    private final SmileEntity body;
    private Mode mode = Mode.WATCH;
    private int modeTicks;
    private int observedTicks;
    private int warnStep;
    private String word = "";
    private boolean feintAllowed = true;
    @Nullable
    private ServerPlayerEntity focusCache;
    /** Ticks left of a feint lunge; it is gone when this runs out. */
    private int lunge;
    /** What it pointed at when it warned, if it was something real. */
    @Nullable
    private Entity danger;
    private boolean heedChecked;

    public BlackBrain(SmileEntity body) {
        this.body = body;
    }

    public Mode mode() {
        return this.mode;
    }

    public void setMode(Mode mode) {
        this.mode = mode;
        this.modeTicks = 0;
        this.warnStep = 0;
        this.observedTicks = 0;
        this.heedChecked = false;
    }

    public void setFocus(ServerPlayerEntity player) {
        this.focusCache = player;
        this.body.setFocusId(player.getUuid());
    }

    /** A warning about a chosen thing, used by the director. */
    public void warn(String word) {
        this.word = word;
        this.setMode(Mode.WARN);
    }

    /** The word it is showing, or "" before it has chosen one. */
    public String word() {
        return this.word;
    }

    public void setFeintAllowed(boolean allowed) {
        this.feintAllowed = allowed;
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
            if (++this.modeTicks > 40) {
                this.body.vanish();
            }
            return;
        }
        this.modeTicks++;
        if (this.lunge > 0) {
            if (--this.lunge == 0) {
                this.body.vanish();
            }
            return;
        }
        boolean observed = SmileSenses.isObservedBy(player, this.body);
        this.observedTicks = observed ? this.observedTicks + 1 : 0;
        double distance = this.body.distanceTo(player);
        SmileStory story = SmileDirector.story(player);
        story.black.lastSeenAt = observed ? world.getTime() : story.black.lastSeenAt;

        // The head always finds the player first. The body follows when it feels like it.
        this.body.getLookControl().lookAt(player, 40.0f, 40.0f);

        // Its face is not stable: it blinks rarely, and almost never shows white eyes.
        if (this.body.age % 20 == 0) {
            this.updateFace(world.getRandom(), observed, distance);
        }

        // A guardian first: whatever it was doing, it drops it for real danger.
        if ((this.mode == Mode.WATCH || this.mode == Mode.SHADOW) && this.modeTicks % 5 == 0
                && this.reflex(world, player, story)) {
            return;
        }

        switch (this.mode) {
            case WATCH -> this.watch(world, player, observed, distance, story);
            case SHADOW -> this.shadow(world, player, observed, distance);
            case WARN -> this.warnTick(world, player, distance, story);
            case INTERCEPT -> this.intercept(world, player, distance, story);
            case LEAVE -> this.body.vanish();
            case MIRROR -> this.mirror(player, observed, distance);
            case PEEK -> this.peek(player, observed, distance);
            case BEDSIDE -> this.bedside(world, player, observed, distance);
            case BEHIND -> this.behind(world, player, observed, distance);
        }
    }

    /**
     * Steps in on its own: between the player and White Smile once White has
     * started to turn, or out of hiding to warn about something the player has
     * not seen coming. Returns true if it changed what it is doing.
     */
    private boolean reflex(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        WhiteSmileEntity white = nearestWhite(world, player, 16.0);
        if (white != null && !white.isLeaving() && white.phase().stage() >= WhitePhase.TURNING.stage()
                && white.distanceTo(player) < 12.0) {
            this.setMode(Mode.INTERCEPT);
            return true;
        }
        if (PlayerModel.threat(world, player) != null && world.getTime() - story.black.lastSpokeAt > 400) {
            this.word = "";
            this.setMode(Mode.WARN);
            return true;
        }
        return false;
    }

    /** How close it is willing to come to warn: further away from someone who hits it. */
    private static double warnDistance(SmileStory story) {
        if (story.black.struck >= 3) {
            return 14.0;
        }
        return 7.0 + 5.0 * Math.max(0.0f, -story.black.trust) - 2.0 * Math.max(0.0f, story.black.trust);
    }

    private void updateFace(Random random, boolean observed, double distance) {
        FaceState face = FaceState.RED;
        int roll = random.nextInt(100);
        if (roll < 7) {
            face = FaceState.BLINK;
        } else if (roll < 9 && observed && distance > 12) {
            face = FaceState.WHITE;
        } else if (roll < 10 && !observed) {
            face = FaceState.BLANK;
        }
        this.body.setFace(face);
    }

    /** Stands, stares, tilts its head if stared back at, and leaves when approached. */
    private void watch(ServerWorld world, ServerPlayerEntity player, boolean observed, double distance,
                       SmileStory story) {
        this.body.freeze();
        this.body.setStandingStill(true);
        if (observed && this.observedTicks == 30) {
            this.body.gesture(Gesture.HEAD_TILT);
        }
        if (this.body.placedByHand()) {
            return; // put down by hand: it stays and watches until it is hit
        }
        // Rushing it is how you find out it can move.
        if (distance < 6.0 && this.feintAllowed && HorrorStage.of(story).ordinal() <= HorrorStage.WARNINGS.ordinal()) {
            this.feint(world, player);
            return;
        }
        if (distance < 11.0 || this.observedTicks > 90 || this.modeTicks > 20 * 40) {
            this.body.vanish();
        }
    }

    /**
     * The reflection. Its velocity is the player's, mirrored in the plane
     * halfway between them: walk at it and it walks at you, back off and it
     * backs off, sidestep and it sidesteps the other way. Stopping stops it.
     * Unwatched, it gains a little ground. Close enough to touch, it is gone.
     */
    private void mirror(ServerPlayerEntity player, boolean observed, double distance) {
        if (distance < 7.0 || this.observedTicks > 200 || this.modeTicks > 20 * 75) {
            this.body.vanish();
            return;
        }
        if (this.observedTicks == 70) {
            this.body.gesture(Gesture.HEAD_TILT);
        }
        Vec3d v = PlayerModel.of(player).velocity();
        Vec3d n = player.getPos().subtract(this.body.getPos()).multiply(1.0, 0.0, 1.0);
        if (n.lengthSquared() < 1.0e-4) {
            return;
        }
        n = n.normalize();
        Vec3d mirrored = v.subtract(n.multiply(2.0 * v.dotProduct(n)));
        if (v.horizontalLengthSquared() > 0.0004) {
            this.body.setStandingStill(false);
            if (this.modeTicks % 4 == 0) {
                this.body.walkTo(this.body.getPos().add(mirrored.multiply(20.0)), player.isSprinting() ? 1.35 : 1.0);
            }
        } else if (!observed && this.modeTicks % 40 == 0) {
            // While nobody is looking, the reflection is a little closer than it should be.
            this.body.setStandingStill(false);
            this.body.walkTo(this.body.getPos().add(n.multiply(2.0)), 0.9);
        } else if (observed || this.modeTicks % 40 > 15) {
            this.body.freeze();
            this.body.setStandingStill(true);
        }
    }

    /** Leaning out from behind cover. It ducks back the moment it is really seen, or if approached. */
    private void peek(ServerPlayerEntity player, boolean observed, double distance) {
        this.body.freeze();
        this.body.setStandingStill(true);
        if (this.modeTicks == 5) {
            this.body.gesture(Gesture.HEAD_TILT);
        }
        if ((observed && this.observedTicks > 12) || distance < 6.0 || this.modeTicks > 20 * 40) {
            this.body.vanish();
        }
    }

    /** Over the bed in the morning. Still; looking at the bed, not at you. Gone once you have seen it. */
    private void bedside(ServerWorld world, ServerPlayerEntity player, boolean observed, double distance) {
        this.body.freeze();
        this.body.setStandingStill(true);
        if (observed && this.observedTicks == 1) {
            this.body.playAt(world, ModSounds.HEARTBEAT, 0.7f, 1.0f);
        }
        if (observed && this.observedTicks == 14) {
            this.body.gesture(Gesture.HEAD_TILT);
            this.body.faceTowards(player.getEyePos());
        }
        if ((observed && this.observedTicks > 34) || distance < 1.6 || this.modeTicks > 20 * 20) {
            this.body.vanish();
        }
    }

    /**
     * Right behind the player, keeping to their back as they move. Nothing
     * happens until they turn round: then it is there, very close, for a
     * moment, and gone. Not looked at for half a minute, it leaves without
     * ever being seen.
     */
    private void behind(ServerWorld world, ServerPlayerEntity player, boolean observed, double distance) {
        if (observed || SmileSenses.inViewCone(player, this.body.getEyePos(), 0.55)) {
            this.body.freeze();
            this.body.setStandingStill(true);
            this.body.faceTowards(player.getEyePos());
            if (this.warnStep == 0) {
                this.warnStep = 1;
                this.modeTicks = 0;
                this.body.setFace(FaceState.RED);
                this.body.playAt(world, ModSounds.STING, 1.0f, 0.9f);
                SmileDirector.cinematic(player, "flash", 7, 0.85f);
                SmileDirector.glitch(player, 6);
            }
            if (this.modeTicks > 5) {
                this.body.vanish();
            }
            return;
        }
        if (this.warnStep == 1) {
            this.body.vanish();
            return;
        }
        this.body.setStandingStill(false);
        Vec3d back = PlayerModel.behind(player, 2.2);
        if (this.body.getPos().squaredDistanceTo(back) > 0.5 && this.modeTicks % 3 == 0) {
            this.body.walkTo(back, distance > 5.0 ? 1.5 : 1.0);
        }
        if (this.modeTicks % 80 == 40) {
            this.body.playAt(world, ModSounds.BLACK_BREATH, 0.35f, 0.85f);
        }
        if (this.modeTicks > 20 * 30 || distance > 14.0) {
            this.body.vanish();
        }
    }

    /** A harmless lunge: arms out, two fast steps, gone before it arrives. */
    private void feint(ServerWorld world, ServerPlayerEntity player) {
        this.feintAllowed = false;
        this.body.setStandingStill(false);
        this.body.gesture(Gesture.REACH);
        Vec3d toward = player.getPos().subtract(this.body.getPos()).normalize();
        this.body.setVelocity(toward.x * 0.9, 0.12, toward.z * 0.9);
        this.body.playAt(world, ModSounds.STING, 0.7f, 1.0f);
        this.body.playAt(world, ModSounds.BLACK_BREATH, 0.8f, 0.8f);
        SmileDirector.cinematic(player, "flash", 6, 0.6f);
        this.lunge = 8;
    }

    /** Follows out of sight. Never closer than twelve blocks, never while seen. */
    private void shadow(ServerWorld world, ServerPlayerEntity player, boolean observed, double distance) {
        if (observed) {
            // Caught mid-step. It holds the pose, then it is not there.
            this.body.freeze();
            this.body.setStandingStill(true);
            if (this.observedTicks > 25 || distance < 10.0) {
                this.body.vanish();
            }
            return;
        }
        this.body.setStandingStill(false);
        if (distance > 18.0 && this.modeTicks % 10 == 0) {
            // It follows where they are going, not where they were.
            Vec3d ahead = PlayerModel.of(player).predict(player.getPos(), 40);
            Vec3d target = this.body.getPos().add(ahead.subtract(this.body.getPos()).normalize()
                    .multiply(Math.max(0.0, this.body.getPos().distanceTo(ahead) - 14.0)));
            // It walks in bursts: quick, then nothing.
            boolean burst = (this.modeTicks / 30) % 3 != 0;
            if (burst) {
                this.body.walkTo(target, 1.05);
            } else {
                this.body.freeze();
            }
        } else if (distance < 12.0) {
            this.body.freeze();
        }
        if (this.modeTicks > 20 * 90) {
            this.body.vanish();
        }
    }

    /** Steps into view, makes itself understood, and goes. */
    private void warnTick(ServerWorld world, ServerPlayerEntity player, double distance, SmileStory story) {
        this.body.setStandingStill(false);
        if (this.warnStep == 0) {
            double stopAt = warnDistance(story);
            boolean urgent = PlayerModel.threat(world, player) != null;
            if (distance > stopAt + 2.0 && this.modeTicks < (urgent ? 40 : 120)) {
                if (this.modeTicks % 10 == 1) {
                    this.body.walkTo(SmileSenses.between(this.body, player, stopAt), urgent ? 1.4 : 1.1);
                }
                return;
            }
            this.body.freeze();
            this.body.faceTowards(player.getPos());
            this.warnStep = 1;
            this.modeTicks = 0;
            this.body.playAt(world, ModSounds.BLACK_WARN, 0.8f, 1.0f);
        }
        this.body.freeze();
        this.body.setStandingStill(true);
        if (this.warnStep == 1 && this.modeTicks == 5) {
            String word = this.word.isEmpty() ? chooseWord(world, player, story) : this.word;
            this.word = word;
            this.danger = PlayerModel.threat(world, player);
            if (this.danger != null) {
                // Not a riddle this time: it points straight at the thing.
                this.body.faceTowards(this.danger.getPos());
                this.body.gesture(Gesture.POINT);
            } else {
                this.body.gesture(gestureFor(word));
            }
            story.black.warnings++;
            story.black.lastSpokeAt = world.getTime();
            this.warnStep = 2;
        }
        if (this.warnStep == 2 && this.modeTicks == 50 && !this.heedChecked) {
            this.heedChecked = true;
            this.judgeHeed(world, player, story);
        }
        if (this.warnStep == 2 && this.modeTicks > 75) {
            // Sometimes it leaves the word behind, where it stood.
            if (this.danger == null && world.getRandom().nextInt(3) == 0
                    && SmileWriting.signAllowed(story, world.getTime())) {
                SmileWriting.leaveAt(world, this.body.getBlockPos(), player.getPos(), story,
                        SmileSigns.Voice.BLACK, this.word);
            }
            this.body.vanish();
        }
    }

    /**
     * Did the warning land? Spinning round after BEHIND YOU, or getting away
     * after RUN, counts as listening; it trusts a player who listens, and comes
     * closer next time.
     */
    private void judgeHeed(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        PlayerModel model = PlayerModel.of(player);
        boolean heeded;
        switch (this.word) {
            case "BEHIND YOU" -> heeded = model.turnedRecently(world.getTime(), 60);
            case "RUN" -> {
                Vec3d from = this.danger != null ? this.danger.getPos() : this.body.getPos();
                Vec3d away = player.getPos().subtract(from);
                heeded = model.moving() && model.velocity().dotProduct(away) > 0.0;
            }
            default -> {
                return; // the other words cannot be checked from the outside
            }
        }
        if (heeded) {
            story.black.heeded++;
            story.black.trust = Math.min(1.0f, story.black.trust + 0.15f);
        } else {
            story.black.ignored++;
            story.black.trust = Math.max(-1.0f, story.black.trust - 0.05f);
        }
    }

    /** What it most needs the player to understand right now. Shown with its hands, never said. */
    public static String chooseWord(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        // Something real and close comes first.
        MobEntity threat = PlayerModel.threat(world, player);
        if (threat instanceof CreeperEntity) {
            return "RUN";
        }
        if (threat != null) {
            return "BEHIND YOU";
        }
        HorrorStage stage = HorrorStage.of(story);
        WhiteSmileEntity white = nearestWhite(world, player, 24.0);
        if (white != null) {
            Vec3d look = player.getRotationVec(1.0f);
            Vec3d toWhite = white.getPos().subtract(player.getPos()).normalize();
            if (look.dotProduct(toWhite) < -0.2) {
                return "BEHIND YOU";
            }
            return white.phase() == WhitePhase.HOSTILE ? "RUN" : "DON'T LOOK AT IT";
        }
        if (player.getHealth() < 8.0f && stage.atLeast(HorrorStage.STALKING)) {
            return "NOT SAFE";
        }
        if (!story.whiteArrived) {
            return stage.atLeast(HorrorStage.WARNINGS) ? "IT IS COMING" : "NO";
        }
        return stage.atLeast(HorrorStage.STALKING) ? "STAY IN THE LIGHT" : "NOT SAFE";
    }

    private static Gesture gestureFor(String word) {
        return switch (word) {
            case "STOP", "NOT SAFE", "STAY IN THE LIGHT" -> Gesture.PALM_STOP;
            case "BEHIND YOU" -> Gesture.LOOK_BEHIND;
            case "RUN", "IT IS COMING" -> Gesture.POINT;
            default -> Gesture.SHAKE_HEAD;
        };
    }

    /** Gets between them, palm out, and holds still until White Smile backs off. */
    private void intercept(ServerWorld world, ServerPlayerEntity player, double distance, SmileStory story) {
        WhiteSmileEntity white = nearestWhite(world, player, 32.0);
        if (white == null || white.isLeaving()) {
            this.body.vanishAfter(30);
            this.setMode(Mode.WATCH);
            return;
        }
        // Where White will be in a second, not where it is: it cuts White off.
        Vec3d whiteNext = white.getPos().add(white.getVelocity().multiply(20.0));
        Vec3d between = player.getPos().add(whiteNext.subtract(player.getPos()).multiply(0.45));
        if (this.body.getPos().distanceTo(between) > 1.5 && this.modeTicks % 5 == 0) {
            this.body.walkTo(between, 1.35);
        }
        this.body.faceTowards(white.getPos());
        if (this.modeTicks == 30) {
            this.body.gesture(Gesture.PALM_STOP);
            this.body.playAt(world, ModSounds.BLACK_WARN, 0.9f, 0.8f);
            white.brain().repelledBy(world, this.body);
            story.black.interceptions++;
        }
        if (this.modeTicks > 140) {
            this.body.vanish();
        }
    }

    /** Hitting it gets a flinch and a long look, and then it is gone. */
    public void onStruck(ServerWorld world, ServerPlayerEntity player) {
        this.body.faceTowards(player.getEyePos());
        this.body.playAt(world, ModSounds.BLACK_BREATH, 0.7f, 0.7f);
        SmileStory story = SmileDirector.story(player);
        if (story.black.struck == 3 && SmileWriting.signAllowed(story, world.getTime())) {
            SmileWriting.leave(world, player, story, SmileSigns.Voice.BLACK, "NOT ME", 10);
        }
        this.body.vanishAfter(25);
    }

    @Nullable
    static WhiteSmileEntity nearestWhite(ServerWorld world, ServerPlayerEntity player, double range) {
        List<WhiteSmileEntity> whites = world.getEntitiesByClass(WhiteSmileEntity.class,
                player.getBoundingBox().expand(range), Entity::isAlive);
        WhiteSmileEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (WhiteSmileEntity white : whites) {
            double d = white.squaredDistanceTo(player);
            if (d < bestDistance) {
                best = white;
                bestDistance = d;
            }
        }
        return best;
    }

    // ------------------------------------------------------------ persistence

    public NbtCompound toNbt() {
        NbtCompound nbt = new NbtCompound();
        nbt.putString("Mode", this.mode.name());
        nbt.putString("Word", this.word);
        nbt.putBoolean("Feint", this.feintAllowed);
        return nbt;
    }

    public void fromNbt(NbtCompound nbt) {
        try {
            this.mode = Mode.valueOf(nbt.getString("Mode"));
        } catch (IllegalArgumentException exception) {
            this.mode = Mode.WATCH;
        }
        this.word = nbt.getString("Word");
        this.feintAllowed = !nbt.contains("Feint") || nbt.getBoolean("Feint");
    }
}
