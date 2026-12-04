package dev.thesmile.ai;

import dev.thesmile.entity.FaceState;
import dev.thesmile.entity.Gesture;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.item.ModItems;
import dev.thesmile.registry.ModSounds;
import dev.thesmile.story.SmileDialogueManager;
import dev.thesmile.story.SmileStory;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.item.ItemStack;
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
 * itself. It never attacks. What it does instead, depending on its
 * {@link Mode}: stands somewhere and watches; shadows the player out of sight;
 * steps into view to warn with a gesture and one or two words; walks ahead and
 * points; and puts itself between the player and White Smile.
 * <p>
 * It moves like something imitating a person: it stops dead mid-step when it
 * is looked at, it turns its head before its body, and when the player rushes
 * it in the early chapters it lunges, harmlessly, and is gone.
 */
public final class BlackBrain {
    public enum Mode {
        /** Stands at a distance and stares. */
        WATCH,
        /** Follows out of sight, freezes when seen. */
        SHADOW,
        /** Steps into view, gestures, says one word, leaves. */
        WARN,
        /** Walks ahead, points, leaves a torn page behind. */
        GUIDE,
        /** Stands between the player and White Smile. */
        INTERCEPT,
        /** Nothing more to do here. */
        LEAVE,
        /** Held by a ritual scene: stands, watches, and leaves only when the scene says so. */
        SCENE,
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
    private boolean dropPage;
    @Nullable
    private Vec3d guideTarget;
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

    /** A warning with a chosen word, used by the director. */
    public void warn(String word) {
        this.word = word;
        this.setMode(Mode.WARN);
    }

    /** Lead the player somewhere and leave a torn page there. */
    public void guide(Vec3d target, boolean dropPage) {
        this.guideTarget = target;
        this.dropPage = dropPage;
        this.setMode(Mode.GUIDE);
    }

    public void setFeintAllowed(boolean allowed) {
        this.feintAllowed = allowed;
    }

    /** It answers when White Smile says something it disagrees with. */
    public void interrupt(ServerWorld world, ServerPlayerEntity player, String word, int delay) {
        this.body.faceTowards(player.getEyePos());
        this.body.gesture(Gesture.SHAKE_HEAD);
        SmileDialogueManager.blackSay(world, player, word, delay);
        SmileDirector.story(player).black.interceptions++;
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
        if (player == null || !player.isAlive()) {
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
            case GUIDE -> this.guideTick(world, player, distance, story);
            case INTERCEPT -> this.intercept(world, player, distance, story);
            case LEAVE -> this.body.vanish();
            case MIRROR -> this.mirror(player, observed, distance);
            case PEEK -> this.peek(player, observed, distance);
            case SCENE -> {
                this.body.freeze();
                this.body.setStandingStill(true);
                if (this.modeTicks > 20 * 60) {
                    this.body.vanish(); // a scene that never ended does not keep it forever
                }
            }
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
            this.body.walkTo(this.body.getPos().add(mirrored.multiply(20.0)), player.isSprinting() ? 1.35 : 1.0);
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
            SmileDialogueManager.blackSay(world, player, word, 12);
            story.black.warnings++;
            this.warnStep = 2;
        }
        if (this.warnStep == 2 && this.modeTicks == 50 && !this.heedChecked) {
            this.heedChecked = true;
            this.judgeHeed(world, player, story);
        }
        if (this.warnStep == 2 && this.modeTicks > 75) {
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

    /** What it most needs the player to understand right now. */
    public static String chooseWord(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        // Something real and close comes before anything about the story.
        MobEntity threat = PlayerModel.threat(world, player);
        if (threat instanceof CreeperEntity) {
            return "RUN";
        }
        if (threat != null) {
            return "BEHIND YOU";
        }
        WhiteSmileEntity white = nearestWhite(world, player, 24.0);
        Chapter chapter = Chapter.byId(story.chapter);
        if (white != null) {
            Vec3d look = player.getRotationVec(1.0f);
            Vec3d toWhite = white.getPos().subtract(player.getPos()).normalize();
            if (white.phase() == WhitePhase.HOSTILE && look.dotProduct(toWhite) < -0.2) {
                return "BEHIND YOU";
            }
            if (white.phase() == WhitePhase.HOSTILE) {
                return "RUN";
            }
            return chapter.atLeast(Chapter.SECOND_SUMMONING) ? "HE LIES" : "NOT HIM";
        }
        if (player.getHealth() < 8.0f && chapter.atLeast(Chapter.TRUTH)) {
            return "NOT SAFE";
        }
        return switch (chapter) {
            case RITUAL -> "NO";
            case FIRST_SUMMONING, WHITE_HELP -> "NOT HIM";
            case VILLAGE -> "STOP";
            case BELL, CAVE -> "NO";
            case SECOND_SUMMONING -> "YOU HELPED HIM";
            case BETRAYAL -> "HE LIES";
            case TRUTH -> story.pagesFound < 3 ? "NOT SAFE" : "NOW";
            default -> "NO";
        };
    }

    private static Gesture gestureFor(String word) {
        return switch (word) {
            case "STOP", "NOT SAFE" -> Gesture.PALM_STOP;
            case "BEHIND YOU" -> Gesture.LOOK_BEHIND;
            case "RUN", "NOW" -> Gesture.POINT;
            default -> Gesture.SHAKE_HEAD;
        };
    }

    /** Walks somewhere, waits for the player to follow, points, leaves something. */
    private void guideTick(ServerWorld world, ServerPlayerEntity player, double distance, SmileStory story) {
        Vec3d target = this.guideTarget;
        if (target == null) {
            this.body.vanish();
            return;
        }
        this.body.setStandingStill(false);
        double toTarget = this.body.getPos().distanceTo(target);
        if (toTarget > 1.6) {
            // It waits for the player if they fall behind, and never lets them catch up.
            if (distance > 20.0) {
                this.body.freeze();
                this.body.faceTowards(player.getPos());
                if (this.modeTicks % 80 == 0) {
                    this.body.gesture(Gesture.POINT);
                }
            } else if (distance < 5.0) {
                this.body.vanish();
            } else if (this.modeTicks % 10 == 0) {
                this.body.walkTo(target, 1.0);
            }
        } else {
            this.body.freeze();
            this.body.faceTowards(player.getPos());
            if (this.warnStep == 0) {
                this.warnStep = 1;
                this.body.gesture(Gesture.POINT);
                if (this.dropPage) {
                    ItemEntity page = new ItemEntity(world, target.x, target.y + 0.3, target.z,
                            new ItemStack(ModItems.TORN_PAGE));
                    page.setPickupDelay(10);
                    page.setNeverDespawn();
                    world.spawnEntity(page);
                    story.black.pagesGiven++;
                }
                story.black.guided++;
                this.body.vanishAfter(60);
            }
        }
        if (this.modeTicks > 20 * 120) {
            this.body.vanish();
        }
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
            SmileDialogueManager.blackSay(world, player, white.phase() == WhitePhase.HOSTILE ? "RUN" : "NOT HIM", 4);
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
        if (story.black.struck == 3) {
            SmileDialogueManager.blackSay(world, player, "NOT ME", 10);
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
        nbt.putBoolean("Page", this.dropPage);
        if (this.guideTarget != null) {
            nbt.putDouble("TX", this.guideTarget.x);
            nbt.putDouble("TY", this.guideTarget.y);
            nbt.putDouble("TZ", this.guideTarget.z);
        }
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
        this.dropPage = nbt.getBoolean("Page");
        if (nbt.contains("TX")) {
            this.guideTarget = new Vec3d(nbt.getDouble("TX"), nbt.getDouble("TY"), nbt.getDouble("TZ"));
        }
    }

    /** A place a few steps ahead of the player, for GUIDE. */
    @Nullable
    public static Vec3d guideSpot(ServerWorld world, ServerPlayerEntity player) {
        BlockPos spot = SmileSenses.findVisibleSpot(world, player, 12.0, 20.0);
        return spot == null ? null : Vec3d.ofBottomCenter(spot);
    }
}
