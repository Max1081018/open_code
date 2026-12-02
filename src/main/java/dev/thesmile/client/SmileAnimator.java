package dev.thesmile.client;

import dev.thesmile.ai.SmileState;
import dev.thesmile.entity.SmileEntity;
import net.minecraft.util.math.MathHelper;

/**
 * The animation controller.
 * <p>
 * There is no animation file to play. The pose is built every frame from a blend
 * of weights: how fast it is actually moving, whether it has decided to be
 * perfectly still, and whether it is reaching for you. Every weight eases toward
 * its target instead of snapping, which is what stops animation changes from
 * looking like state changes you can watch happen.
 */
public final class SmileAnimator {
    private float walkWeight;
    private float runWeight;
    private float stillWeight;
    private float reachWeight;
    private float peekWeight;

    private float headYawSmooth;
    private float headPitchSmooth;

    public void animate(SmileModel model, SmileEntity entity, float limbAngle, float limbDistance,
                        float progress, float headYawDegrees, float headPitchDegrees) {
        SmileState state = entity.smileState();
        boolean still = entity.isStandingStill();

        double velocityX = entity.getVelocity().x;
        double velocityZ = entity.getVelocity().z;
        double horizontal = Math.sqrt(velocityX * velocityX + velocityZ * velocityZ);
        float speed = (float) Math.min(1.6, horizontal * 9.0);

        boolean moving = still || speed < 0.06 ? false : true;

        float targetRun = moving ? MathHelper.clamp((speed - 0.5f) / 0.6f, 0.0f, 1.0f) : 0.0f;
        float targetWalk = moving ? MathHelper.clamp(speed * 1.5f, 0.0f, 1.0f) * (1.0f - targetRun * 0.7f) : 0.0f;
        float targetStill = still || !moving ? 1.0f : 0.0f;
        float targetReach = state == SmileState.HUNT ? 1.0f : 0.0f;
        // Standing still and watching is not the same pose as standing still. It
        // leans, very slightly, the way a person leans to see into a room.
        float targetPeek = still && (state == SmileState.OBSERVE || state == SmileState.STALK)
                ? 1.0f : 0.0f;

        this.runWeight = ease(this.runWeight, targetRun, 0.16f);
        this.walkWeight = ease(this.walkWeight, targetWalk, 0.16f);
        this.stillWeight = ease(this.stillWeight, targetStill, 0.22f);
        this.reachWeight = ease(this.reachWeight, targetReach, 0.10f);
        this.peekWeight = ease(this.peekWeight, targetPeek, 0.10f);

        // ---- limbs ----
        float amplitude = this.walkWeight * 0.55f + this.runWeight * 1.20f;
        float swing = MathHelper.cos(limbAngle * 0.6662f) * 1.3f * limbDistance;
        float opposite = MathHelper.cos(limbAngle * 0.6662f + (float) Math.PI) * 1.3f * limbDistance;

        model.rightLeg.pitch = swing * amplitude;
        model.leftLeg.pitch = opposite * amplitude;
        model.rightLeg.yaw = 0.0f;
        model.leftLeg.yaw = 0.0f;

        model.rightArm.pitch = opposite * amplitude * 0.8f - this.reachWeight * 1.45f
                - this.peekWeight * 0.16f;
        model.leftArm.pitch = swing * amplitude * 0.8f - this.reachWeight * 1.45f
                - this.peekWeight * 0.16f;
        model.rightArm.roll = -0.04f - this.runWeight * 0.14f;
        model.leftArm.roll = 0.04f + this.runWeight * 0.14f;
        model.rightArm.yaw = this.reachWeight * 0.14f;
        model.leftArm.yaw = -this.reachWeight * 0.14f;

        // ---- torso ----
        model.body.pitch = this.runWeight * 0.17f + this.stillWeight * 0.035f;
        model.body.yaw = MathHelper.sin(progress * 0.019f) * 0.05f * this.stillWeight;
        model.body.roll = MathHelper.sin(progress * 0.011f) * 0.02f * this.stillWeight;
        model.body.pivotY = MathHelper.sin(progress * 0.045f) * 0.22f - this.peekWeight * 1.15f;
        model.body.pitch += this.peekWeight * 0.09f;

        // ---- head ----
        float targetYaw = headYawDegrees * 0.017453292f;
        float targetPitch = headPitchDegrees * 0.017453292f;
        this.headYawSmooth = ease(this.headYawSmooth, targetYaw, still ? 0.30f : 0.22f);
        this.headPitchSmooth = ease(this.headPitchSmooth, targetPitch, 0.30f);

        // Even while it is watching you it keeps scanning the rest of the room, the
        // way anything that is not sure it is alone would.
        float scan = MathHelper.sin(progress * 0.0045f) * 0.34f * this.stillWeight * (1.0f - this.reachWeight);
        model.head.yaw = this.headYawSmooth + this.twitch(progress) + scan;
        model.head.pitch = this.headPitchSmooth + MathHelper.sin(progress * 0.029f) * 0.018f
                + this.peekWeight * 0.07f;
        model.head.roll = MathHelper.sin(progress * 0.0071f) * 0.045f;
    }

    /**
     * A tiny, deterministic head snap every so often. It is the only movement
     * that ever happens while the body is completely still.
     */
    private float twitch(float progress) {
        long slot = (long) (progress / 74.0f);
        long mixed = (slot * 1103515245L + 12345L) & 0x7FFFFFFFL;
        float roll = (float) (mixed % 1000L) / 1000.0f;
        if (roll > 0.82f) {
            float phase = progress - slot * 74.0f;
            float envelope = Math.max(0.0f, 1.0f - phase / 9.0f);
            return MathHelper.sin(phase * 2.1f) * 0.22f * envelope;
        }
        return 0.0f;
    }

    private static float ease(float current, float target, float rate) {
        return current + (target - current) * MathHelper.clamp(rate, 0.0f, 1.0f);
    }
}
