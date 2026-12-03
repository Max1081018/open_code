package dev.thesmile.client;

import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import net.minecraft.util.math.MathHelper;

/**
 * The white animation.
 * <p>
 * Incomplete, it floats: the legs hang, the arms drift out, the body rises and
 * falls by a couple of centimetres and the head tilts as if listening. Whole,
 * it mostly stops floating. Hostile, it reaches both arms forward and leans
 * into a walk.
 */
public final class WhiteSmileAnimator {
    private float floatWeight = 1.0f;
    private float headYawSmooth;
    private float headPitchSmooth;

    public void animate(WhiteSmileModel model, WhiteSmileEntity entity, float limbAngle,
                        float limbDistance, float progress, float headYawDegrees,
                        float headPitchDegrees) {
        WhitePhase phase = entity.phase();
        boolean hostile = phase == WhitePhase.HOSTILE;
        boolean ghost = phase == WhitePhase.SPECTRAL;

        this.floatWeight = ease(this.floatWeight, ghost ? 1.0f : hostile ? 0.0f : 0.35f, 0.08f);

        double speed = Math.sqrt(entity.getVelocity().x * entity.getVelocity().x
                + entity.getVelocity().z * entity.getVelocity().z);
        float walk = MathHelper.clamp((float) speed * 5.0f, 0.0f, 1.0f);

        float swing = MathHelper.cos(limbAngle * 0.5f) * limbDistance * 0.6f;
        float opposite = MathHelper.cos(limbAngle * 0.5f + (float) Math.PI) * limbDistance * 0.6f;

        model.rightLeg.pitch = swing * walk * 0.7f + this.floatWeight * 0.06f;
        model.leftLeg.pitch = opposite * walk * 0.7f - this.floatWeight * 0.04f;
        model.rightLeg.yaw = 0.0f;
        model.leftLeg.yaw = 0.0f;

        float reach = hostile ? 1.0f : 0.0f;
        model.rightArm.pitch = -reach * 1.35f - this.floatWeight * 0.10f + swing * walk * 0.2f;
        model.leftArm.pitch = -reach * 1.35f - this.floatWeight * 0.10f + opposite * walk * 0.2f;
        model.rightArm.roll = -0.16f * this.floatWeight + 0.06f * reach;
        model.leftArm.roll = 0.16f * this.floatWeight - 0.06f * reach;

        model.body.pitch = 0.03f * this.floatWeight + reach * 0.14f;
        model.body.pivotY = MathHelper.sin(progress * 0.035f) * 0.75f * this.floatWeight;
        model.body.roll = MathHelper.sin(progress * 0.011f) * 0.03f * this.floatWeight;

        float targetYaw = headYawDegrees * 0.017453292f;
        float targetPitch = headPitchDegrees * 0.017453292f;
        this.headYawSmooth = ease(this.headYawSmooth, targetYaw, 0.25f);
        this.headPitchSmooth = ease(this.headPitchSmooth, targetPitch, 0.25f);

        // It keeps tilting its head while it listens, which is the one thing
        // that makes it look like it is trying rather than hunting.
        float tilt = MathHelper.sin(progress * 0.0063f) * 0.16f * this.floatWeight;
        model.head.yaw = this.headYawSmooth + tilt;
        model.head.pitch = this.headPitchSmooth + MathHelper.sin(progress * 0.021f) * 0.02f;
        model.head.roll = tilt * 0.6f;
    }

    private static float ease(float current, float target, float rate) {
        return current + (target - current) * MathHelper.clamp(rate, 0.0f, 1.0f);
    }
}
