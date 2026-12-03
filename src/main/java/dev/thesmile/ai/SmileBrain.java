package dev.thesmile.ai;

import dev.thesmile.entity.SmileEntity;
import dev.thesmile.registry.ModSounds;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import org.jetbrains.annotations.Nullable;

/**
 * The intelligence.
 * <p>
 * This is not a mob with a target and two goals. It is a small decision loop
 * that runs a few times a second: look at what it can actually perceive, update
 * what it remembers, pick one of seven behaviours, then act on it. Every
 * behaviour has its own way of moving, its own audio, and its own way of failing.
 * <p>
 * It never knows where the player is. It knows where the player was, where the
 * player usually is, and how nervous the world feels.
 */
public final class SmileBrain {
    /** Brain ticks per game tick is 1/2, so this is roughly one decision a second. */
    private static final int DECISION_INTERVAL = 12;

    private final SmileEntity smile;
    private final Random random;

    private SmileState state = SmileState.OBSERVE;
    private int stateTicks;
    private int dwell;
    private int ticks;

    private int repathCooldown;
    private int actionCooldown;
    private int observedTicks;
    private int lostTicks;
    private int searchTicks;
    private int approachTicks;
    private int lastTravelTicks;

    @Nullable
    private ServerPlayerEntity focus;
    private Vec3d lastKnown = Vec3d.ZERO;
    private boolean hasLastKnown;
    private double standoff = 18.0;
    private double lastDistance = 64.0;

    public SmileBrain(SmileEntity smile) {
        this.smile = smile;
        this.random = smile.getRandom();
        this.dwell = 100;
    }

    // ------------------------------------------------------------ main loop

    public void tick(ServerWorld world) {
        this.ticks++;
        this.stateTicks++;
        if (this.repathCooldown > 0) {
            this.repathCooldown--;
        }
        if (this.actionCooldown > 0) {
            this.actionCooldown--;
        }
        this.smile.memory().decay();

        this.acquire(world);
        if (this.focus == null) {
            this.withoutFocus(world);
            return;
        }

        ServerPlayerEntity player = this.focus;
        boolean observed = SmileSenses.isObservedBy(player, this.smile);
        boolean sees = SmileSenses.entitySees(this.smile, player);
        double distance = SmileSenses.distance(this.smile, player);

        this.perceive(world, player, observed, sees, distance);

        if (this.ticks % DECISION_INTERVAL == 0) {
            this.decide(world, player, observed, sees, distance);
        }

        switch (this.state) {
            case OBSERVE -> this.actObserve(world, player, observed, distance);
            case STALK -> this.actStalk(world, player, observed, distance);
            case DECEIVE -> this.actDeceive(world, player);
            case INTERFERE -> this.actInterfere(world, player);
            case HUNT -> this.actHunt(world, player, sees, distance);
            case RETREAT -> this.actRetreat(world, player);
            case WARN -> this.actWarn(world, player);
        }

        this.lastDistance = distance;
    }

    // ---------------------------------------------------------- perception

    private void perceive(ServerWorld world, ServerPlayerEntity player,
                          boolean observed, boolean sees, double distance) {
        if (sees) {
            boolean alone = SmileSenses.isAlone(world, player, 24.0);
            boolean sheltered = SmileSenses.isSheltered(world, player.getBlockPos());
            this.smile.memory().see(player.getBlockPos(), alone, sheltered, world.getTime());
            this.smile.memory().updateTrail(player.getPos());
            this.lastKnown = player.getPos();
            this.hasLastKnown = true;
        }

        if (observed) {
            this.smile.memory().contactBroken();
        }

        // Walking straight at it is unusual. It remembers the ones who did.
        if (distance < this.lastDistance - 0.03 && observed) {
            if (++this.approachTicks > 10) {
                this.approachTicks = 0;
                this.smile.memory().approached();
                SmileDirector.noteSighting(player, 0.03f);
            }
        } else {
            this.approachTicks = 0;
        }
    }

    private void acquire(ServerWorld world) {
        if (this.ticks % 20 != 0 && this.focus != null) {
            return;
        }
        if (this.focus != null && (!this.focus.isAlive()
                || this.focus.isSpectator()
                || this.focus.isCreative()
                || this.focus.getEntityWorld() != world
                || this.focus.squaredDistanceTo(this.smile) > 96.0 * 96.0)) {
            this.focus = null;
        }
        if (this.focus != null) {
            return;
        }

        ServerPlayerEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (ServerPlayerEntity player : world.getPlayers()) {
            if (!player.isAlive() || player.isSpectator() || player.isCreative()) {
                continue;
            }
            double distance = Math.sqrt(player.squaredDistanceTo(this.smile));
            if (distance > 72.0) {
                continue;
            }
            // It prefers the one who is alone, in the dark.
            double score = distance;
            if (!SmileSenses.isAlone(world, player, 24.0)) {
                score += 16.0;
            }
            if (SmileSenses.blockLight(world, player.getBlockPos()) > 9) {
                score += 14.0;
            }
            if (score < bestScore) {
                bestScore = score;
                best = player;
            }
        }
        if (best != null) {
            this.setFocus(best);
        }
    }

    public void setFocus(@Nullable ServerPlayerEntity player) {
        this.focus = player;
        this.smile.setFocus(player);
        if (player != null) {
            this.lastKnown = player.getPos();
            this.hasLastKnown = true;
            this.standoff = 13.0 + this.random.nextDouble() * 12.0;
        }
    }

    @Nullable
    public ServerPlayerEntity focus() {
        return this.focus;
    }

    public SmileState state() {
        return this.state;
    }

    private void withoutFocus(ServerWorld world) {
        this.smile.setStandingStill(false);
        this.smile.getNavigation().stop();
        this.smile.setSmileState(SmileState.RETREAT);
        this.state = SmileState.RETREAT;
        if (this.ticks > 500) {
            this.smile.vanish(world);
        }
    }

    // ------------------------------------------------------------- decision

    private void decide(ServerWorld world, ServerPlayerEntity player,
                        boolean observed, boolean sees, double distance) {
        if (this.stateTicks < this.dwell) {
            return;
        }

        float attention = SmileDirector.attention(player);
        boolean quiet = SmileDirector.isQuiet(player);
        boolean sheltered = SmileSenses.isSheltered(world, player.getBlockPos());
        boolean dark = SmileSenses.isDark(world, player.getBlockPos());
        boolean pressured = this.smile.memory().pressure() > 25.0f
                || this.smile.memory().brokenContact() > 3
                || this.smile.memory().approaches() > 1;

        SmileState next = this.state;

        switch (this.state) {
            case OBSERVE -> {
                if (quiet) {
                    next = SmileState.RETREAT;
                } else if (attention > 0.82f && dark && !sheltered && distance < 30.0) {
                    next = SmileState.HUNT;
                } else if (attention > 0.40f || pressured) {
                    next = SmileState.STALK;
                } else if (sheltered && this.random.nextInt(3) == 0) {
                    next = SmileState.DECEIVE;
                } else {
                    next = this.random.nextInt(3) == 0 ? SmileState.STALK : SmileState.OBSERVE;
                }
            }
            case STALK -> {
                if (quiet) {
                    next = SmileState.RETREAT;
                } else if (attention > 0.86f && dark && !sheltered && distance < 12.0) {
                    next = SmileState.HUNT;
                } else if (observationFatigue()) {
                    // You keep looking for it. So it stops giving you something to look at.
                    next = SmileState.DECEIVE;
                } else if (this.random.nextInt(4) == 0) {
                    next = SmileState.INTERFERE;
                } else {
                    next = SmileState.OBSERVE;
                }
            }
            case DECEIVE -> next = this.random.nextInt(2) == 0 ? SmileState.INTERFERE : SmileState.OBSERVE;
            case INTERFERE -> next = attention > 0.55f ? SmileState.STALK : SmileState.OBSERVE;
            case HUNT -> {
                if (quiet) {
                    next = SmileState.RETREAT;
                }
            }
            case RETREAT -> next = SmileState.OBSERVE;
        }

        // After the second ritual the black one has something it needs to say,
        // and no good way to say it. It will stand somewhere you can see it and
        // try to write it down instead.
        Chapter chapter = Chapter.byId((byte) SmileDirector.story(player).chapter);
        if (chapter.atLeast(Chapter.SECOND_SUMMONING) && next != SmileState.WARN
                && distance < 26.0 && this.random.nextInt(9) == 0) {
            next = SmileState.WARN;
        }

        this.enter(world, next);
    }

    /** Repositioning is allowed at most once every ten seconds. */
    private boolean canSlip() {
        return this.ticks - this.lastTravelTicks > 100;
    }

    /** Used by commands and the QA harness: jump straight into a behaviour. */
    public void forceState(ServerWorld world, SmileState state) {
        this.state = state;
        this.smile.setSmileState(state);
        this.stateTicks = 0;
        this.dwell = this.dwellFor(state);
        this.smile.setSprinting(state == SmileState.HUNT);
        this.observedTicks = 0;
        this.lostTicks = 0;
        this.searchTicks = 0;
        this.cue(world, state);
    }

    private boolean observationFatigue() {
        return this.smile.memory().sightings() > 3 && this.smile.memory().brokenContact() > 2;
    }

    private void enter(ServerWorld world, SmileState next) {
        SmileState previous = this.state;
        if (previous == next) {
            this.stateTicks = 0;
            this.dwell = this.dwellFor(next);
            return;
        }

        this.state = next;
        this.smile.setSmileState(next);
        this.stateTicks = 0;
        this.observedTicks = 0;
        this.dwell = this.dwellFor(next);
        this.smile.setSprinting(next == SmileState.HUNT);
        if (next != SmileState.HUNT) {
            this.lostTicks = 0;
            this.searchTicks = 0;
        }
        this.cue(world, next);
    }

    private int dwellFor(SmileState state) {
        return switch (state) {
            case OBSERVE -> 70 + this.random.nextInt(150);
            case STALK -> 70 + this.random.nextInt(110);
            case DECEIVE -> 45 + this.random.nextInt(60);
            case INTERFERE -> 25 + this.random.nextInt(45);
            case HUNT -> 50 + this.random.nextInt(40);
            case RETREAT -> 90 + this.random.nextInt(110);
            case WARN -> 60 + this.random.nextInt(80);
        };
    }

    /** Every state begins with its own sound, at its own position in the world. */
    private void cue(ServerWorld world, SmileState state) {
        float volume = dev.thesmile.SmileConfig.INSTANCE.volume;
        double x = this.smile.getX();
        double y = this.smile.getY();
        double z = this.smile.getZ();
        switch (state) {
            case OBSERVE -> world.playSound(null, x, y, z, ModSounds.OBSERVE_START, SoundCategory.HOSTILE, 0.55f * volume, 0.92f);
            case STALK -> world.playSound(null, x, y, z, ModSounds.OBSERVE_END, SoundCategory.HOSTILE, 0.40f * volume, 1.18f);
            case DECEIVE -> world.playSound(null, x, y, z, ModSounds.WHISPER, SoundCategory.HOSTILE, 0.45f * volume, 0.94f);
            case INTERFERE -> world.playSound(null, x, y, z, ModSounds.DISTANT, SoundCategory.HOSTILE, 0.50f * volume, 0.82f);
            case HUNT -> world.playSound(null, x, y, z, ModSounds.HUNT, SoundCategory.HOSTILE, 0.95f * volume, 1.0f);
            case RETREAT -> world.playSound(null, x, y, z, ModSounds.VANISH, SoundCategory.HOSTILE, 0.70f * volume, 0.90f);
            case WARN -> world.playSound(null, x, y, z, ModSounds.BLACK_WARN, SoundCategory.HOSTILE, 0.75f * volume, 0.70f);
        }
    }

    /**
     * It puts a sign down near the player with one or two words on it, then it
     * leaves before the player can look straight at it. This is the whole of the
     * warning system: it is not a hint, it is somebody who cannot talk trying
     * to talk.
     */
    private void actWarn(ServerWorld world, ServerPlayerEntity player) {
        this.smile.setStandingStill(true);
        this.smile.freeze();
        this.smile.lookAt(player, 90.0f, 90.0f);

        if (this.actionCooldown <= 0) {
            this.actionCooldown = 30 + this.random.nextInt(50);
            SmileSigns.placeWarning(world, player, this.random);
            world.playSound(null, this.smile.getX(), this.smile.getY(), this.smile.getZ(),
                    ModSounds.BLACK_WARN, SoundCategory.HOSTILE,
                    0.7f * dev.thesmile.SmileConfig.INSTANCE.volume, 0.72f);
            this.smile.vanishAfter(40 + this.random.nextInt(40));
            this.enter(world, SmileState.RETREAT);
        }
    }

    // ----------------------------------------------------------- behaviours

    private void actObserve(ServerWorld world, ServerPlayerEntity player, boolean observed, double distance) {
        this.smile.setStandingStill(observed);

        if (observed) {
            if (this.observedTicks++ == 0) {
                SmileDirector.noteSighting(player, 0.05f);
            }
            this.smile.freeze();
            this.smile.lookAt(player, 70.0f, 70.0f);
            if (this.observedTicks > 220) {
                // Stared at for too long. It would rather leave than be inspected.
                this.enter(world, SmileState.RETREAT);
            }
            return;
        }

        this.observedTicks = 0;
        this.smile.lookAt(player, 25.0f, 25.0f);

        if (this.repathCooldown <= 0) {
            this.repathCooldown = 24;
            if (!SmileSenses.inViewCone(player, this.smile.getPos().add(0.0, 1.4, 0.0), 0.55)) {
                BlockPos vantage = SmileSenses.findVantage(world, player, this.smile, 15.0, 27.0);
                if (vantage != null) {
                    this.smile.walkTo(Vec3d.ofCenter(vantage), 0.55);
                }
            }
        }

        // It is closer than it was, and you did not see it move. Rarely, and
        // never twice in a row: a reposition should feel like a decision.
        if (distance > 14.0 && this.canSlip()
                && this.smile.memory().ticksSinceLastSeen(world.getTime()) > 120
                && this.random.nextInt(3) == 0) {
            BlockPos closer = SmileSenses.findVantage(world, player, this.smile, 9.0, 14.0);
            if (closer != null && this.smile.slipTo(world, Vec3d.ofCenter(closer), player)) {
                this.lastTravelTicks = this.ticks;
            }
        }
    }

    private void actStalk(ServerWorld world, ServerPlayerEntity player, boolean observed, double distance) {
        this.smile.setStandingStill(observed);

        if (observed) {
            this.smile.freeze();
            this.smile.lookAt(player, 65.0f, 65.0f);
            this.observedTicks++;
            if (this.observedTicks == 1) {
                SmileDirector.noteSighting(player, 0.03f);
            }
            return;
        }

        this.observedTicks = 0;
        this.smile.lookAt(player, 30.0f, 30.0f);

        if (this.repathCooldown <= 0) {
            this.repathCooldown = 30;
            double goal = Math.max(5.5, this.standoff + (this.random.nextDouble() - 0.5) * 6.0);
            // It walks toward a place near you, not toward you - and only hurries
            // when it has fallen too far behind to still be following you.
            Vec3d destination = SmileSenses.between(this.smile, player, goal);
            this.smile.walkTo(destination, distance > goal + 5.0 ? 1.0 : 0.65);
        }

        // If you keep sweeping the area, it uses cover instead of standing there.
        if (this.canSlip() && this.smile.memory().ticksSinceLastSeen(world.getTime()) > 200
                && distance > 12.0 && this.random.nextInt(4) == 0) {
            BlockPos hidden = SmileSenses.findHiddenSpot(world, player, this.smile, 9.0, 15.0);
            if (hidden != null && this.smile.slipTo(world, Vec3d.ofCenter(hidden), player)) {
                this.lastTravelTicks = this.ticks;
            }
        }
    }

    private void actDeceive(ServerWorld world, ServerPlayerEntity player) {
        this.smile.setStandingStill(true);
        this.smile.freeze();

        if (this.actionCooldown <= 0) {
            this.actionCooldown = 35 + this.random.nextInt(60);
            if (this.random.nextInt(3) == 0) {
                SmileIllusions.footsteps(world, player, 3 + this.random.nextInt(4));
            } else if (this.random.nextInt(2) == 0) {
                SmileIllusions.whisper(world, player);
            } else {
                SmileIllusions.distant(world, player);
            }
        }

        // Occasionally it is somewhere you least expected, and never where the sound was.
        if (this.canSlip() && this.random.nextInt(90) == 0) {
            BlockPos spot = SmileSenses.findHiddenSpot(world, player, this.smile, 6.0, 13.0);
            if (spot != null && this.smile.slipTo(world, Vec3d.ofCenter(spot), player)) {
                this.lastTravelTicks = this.ticks;
            }
        }
    }

    private void actInterfere(ServerWorld world, ServerPlayerEntity player) {
        this.smile.setStandingStill(true);
        this.smile.freeze();

        if (this.actionCooldown <= 0) {
            this.actionCooldown = 45 + this.random.nextInt(80);
            if (!SmileIllusions.interfere(world, player)) {
                SmileIllusions.distant(world, player);
            }
        }

        if (this.canSlip() && this.random.nextInt(80) == 0) {
            BlockPos spot = SmileSenses.findVantage(world, player, this.smile, 8.0, 15.0);
            if (spot != null && this.smile.slipTo(world, Vec3d.ofCenter(spot), player)) {
                this.lastTravelTicks = this.ticks;
            }
        }
    }

    private void actHunt(ServerWorld world, ServerPlayerEntity player, boolean sees, double distance) {
        this.smile.setStandingStill(false);
        SmileDirector.noteHunt(player);
        this.smile.lookAt(player, 70.0f, 70.0f);

        if (sees) {
            this.lastKnown = player.getPos();
            this.hasLastKnown = true;
            this.lostTicks = 0;
        } else {
            this.lostTicks++;
        }

        if (distance < 1.9) {
            this.smile.grab(player, world);
            return;
        }

        if (this.lostTicks > 50) {
            // It can lose you, and it does.
            if (!this.hasLastKnown) {
                this.enter(world, SmileState.RETREAT);
                return;
            }
            if (++this.searchTicks > 60) {
                this.enter(world, SmileState.RETREAT);
                return;
            }
            this.smile.walkTo(this.lastKnown, 1.0);
            return;
        }

        this.searchTicks = 0;
        this.smile.walkTo(this.lastKnown, 1.35);
    }

    private void actRetreat(ServerWorld world, ServerPlayerEntity player) {
        this.smile.setStandingStill(true);
        this.smile.freeze();

        if (this.stateTicks == 1) {
            BlockPos far = SmileSenses.findHiddenSpot(world, player, this.smile, 34.0, 48.0);
            if (far != null) {
                this.smile.slipTo(world, Vec3d.ofCenter(far), null);
            }
        }

        if (this.stateTicks > this.dwell) {
            if (!this.smile.isEncounterSpent()) {
                this.smile.setEncounterSpent(true);
                SmileDirector.noteEncounterEnd(player);
            }
            this.smile.vanish(world);
        }
    }

    // ------------------------------------------------------------------ debug

    public String debugLine() {
        if (this.focus == null) {
            return "no focus, " + this.state;
        }
        return this.state + " d=" + Math.round(this.lastDistance)
                + " att=" + Math.round(SmileDirector.attention(this.focus) * 100.0f)
                + " seen=" + this.smile.memory().sightings();
    }
}
