package dev.thesmile.ai;

import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.story.SmileDialogueManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import org.jetbrains.annotations.Nullable;

/**
 * White Smile's own mind.
 * <p>
 * It does not share the black entity's brain, its memory or its objectives. It
 * wants a body, it uses the player to get one, it is perfectly capable of
 * speaking, and once it is whole it stops being interested in the answer to any
 * question except where the player is.
 */
public final class WhiteSmileBrain {
    private static final String[] SPECTRAL_LINES = {
            "You can see me, can't you.",
            "Don't tell the other one.",
            "I can't stay long.",
            "It's cold.",
            "You came back.",
            "I'm sorry about this."
    };

    private final WhiteSmileEntity white;
    private final Random random;
    private int ticks;
    private int repath;
    private int speakCooldown = 400;
    private int attackCooldown;
    private int observedTicks;

    @Nullable
    private ServerPlayerEntity focus;

    public WhiteSmileBrain(WhiteSmileEntity white) {
        this.white = white;
        this.random = white.getRandom();
    }

    public void setFocus(@Nullable ServerPlayerEntity player) {
        this.focus = player;
    }

    public void tick(ServerWorld world) {
        this.ticks++;
        if (this.repath > 0) {
            this.repath--;
        }
        if (this.speakCooldown > 0) {
            this.speakCooldown--;
        }
        if (this.attackCooldown > 0) {
            this.attackCooldown--;
        }

        if (this.focus == null || !this.focus.isAlive() || this.focus.isSpectator()
                || this.focus.getEntityWorld() != world
                || this.focus.squaredDistanceTo(this.white) > 72.0 * 72.0) {
            this.focus = this.acquire(world);
        }
        if (this.focus == null) {
            this.white.getNavigation().stop();
            return;
        }

        ServerPlayerEntity player = this.focus;
        double distance = Math.sqrt(this.white.squaredDistanceTo(player));
        boolean observed = SmileSenses.isObservedBy(player, this.white);

        switch (this.white.phase()) {
            case HOSTILE -> this.hunt(world, player, distance, observed);
            case COMPLETE -> this.whole(world, player, distance, observed);
            default -> this.spectral(world, player, distance, observed);
        }
    }

    @Nullable
    private ServerPlayerEntity acquire(ServerWorld world) {
        ServerPlayerEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (ServerPlayerEntity player : world.getPlayers()) {
            if (!player.isAlive() || player.isSpectator() || player.isCreative()) {
                continue;
            }
            double distance = Math.sqrt(player.squaredDistanceTo(this.white));
            if (distance > 72.0) {
                continue;
            }
            double score = distance;
            if (!SmileSenses.isAlone(world, player, 24.0)) {
                score += 12.0;
            }
            if (score < bestScore) {
                bestScore = score;
                best = player;
            }
        }
        return best;
    }

    // ---------------------------------------------------------------- spectral

    private void spectral(ServerWorld world, ServerPlayerEntity player,
                          double distance, boolean observed) {
        this.white.lookAtEntity(player, 70.0f, 70.0f);

        if (observed) {
            this.white.getNavigation().stop();
            this.observedTicks++;
            if (this.observedTicks > 140) {
                // It does not like being inspected, so it stops being there.
                this.observedTicks = 0;
                this.white.vanishAfter(1);
            }
            return;
        }
        this.observedTicks = 0;

        if (this.repath <= 0) {
            this.repath = 30;
            double goal = 6.0 + this.random.nextDouble() * 5.0;
            Vec3d target = SmileSenses.between(this.white, player, goal);
            BlockPos predicted = SmileDirector.places(player).predict();
            if (distance > 20.0 && predicted != null
                    && predicted.getSquaredDistance(player.getBlockPos()) > 18.0 * 18.0) {
                // It has learned where the player goes, so it goes there first
                // and is already standing in the room when they arrive.
                target = new Vec3d(predicted.getX() + 0.5, player.getY(),
                        predicted.getZ() + 0.5);
            }
            this.white.getNavigation().startMovingTo(target.x, target.y, target.z,
                    distance > 16.0 ? 0.9 : 0.45);
        }

        if (distance < 16.0 && this.speakCooldown == 0) {
            this.speakCooldown = 2400 + this.random.nextInt(2400);
            String line = SPECTRAL_LINES[this.random.nextInt(SPECTRAL_LINES.length)];
            SmileDialogueManager.say(world, player, line, 30 + this.random.nextInt(40));
            this.white.playSound(dev.thesmile.registry.ModSounds.WHITE_WHISPER,
                    0.5f * dev.thesmile.SmileConfig.INSTANCE.volume, 0.85f);
        }
    }

    // ----------------------------------------------------------------- complete

    private void whole(ServerWorld world, ServerPlayerEntity player,
                       double distance, boolean observed) {
        this.white.lookAtEntity(player, 90.0f, 90.0f);
        if (observed) {
            this.white.getNavigation().stop();
            return;
        }
        if (this.repath <= 0) {
            this.repath = 40;
            Vec3d target = SmileSenses.between(this.white, player, 4.5 + this.random.nextDouble() * 3.0);
            this.white.getNavigation().startMovingTo(target.x, target.y, target.z, 0.4);
        }
    }

    // ------------------------------------------------------------------ hostile

    private void hunt(ServerWorld world, ServerPlayerEntity player,
                      double distance, boolean observed) {
        this.white.lookAtEntity(player, 90.0f, 90.0f);

        if (this.attackCooldown == 0 && distance < 2.4) {
            this.attackCooldown = 400 + this.random.nextInt(200);
            this.white.strike(player, world);
            return;
        }

        if (this.repath <= 0) {
            this.repath = 20;
            Vec3d target = player.getPos();
            this.white.getNavigation().startMovingTo(target.x, target.y, target.z, 1.25);
        }

        // It stands completely still while you look at it, then it is closer.
        if (observed && this.random.nextInt(90) == 0) {
            Vec3d behind = SmileSenses.behind(player, 5.0 + this.random.nextDouble() * 5.0,
                    (this.random.nextDouble() - 0.5) * 8.0, this.random);
            if (!SmileSenses.inViewCone(player, behind, 0.5)) {
                this.white.refreshPositionAndAngles(behind.x, behind.y, behind.z, this.white.getYaw(), 0.0f);
                world.playSound(null, behind.x, behind.y, behind.z,
                        dev.thesmile.registry.ModSounds.PRESENCE, SoundCategory.HOSTILE,
                        0.4f * dev.thesmile.SmileConfig.INSTANCE.volume, 0.6f);
            }
        }
    }

    public String debugLine() {
        if (this.focus == null) {
            return this.white.phase() + " focus=none";
        }
        return this.white.phase() + " focus=" + this.focus.getName().getString()
                + " d=" + Math.round(Math.sqrt(this.white.squaredDistanceTo(this.focus)))
                + " observed=" + SmileSenses.isObservedBy(this.focus, this.white);
    }
}
