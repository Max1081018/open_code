package dev.thesmile.client.render;

import dev.thesmile.entity.Gesture;
import dev.thesmile.entity.SmileBodyEntity;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import net.minecraft.client.model.Dilation;
import net.minecraft.client.model.ModelData;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.ModelPartBuilder;
import net.minecraft.client.model.ModelPartData;
import net.minecraft.client.model.ModelTransform;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.entity.model.EntityModelLayer;
import net.minecraft.client.render.entity.model.EntityModelPartNames;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.util.math.MathHelper;
import dev.thesmile.TheSmile;

/**
 * A player-shaped body, posed by hand every frame.
 * <p>
 * There are no keyframe files: every pose is a function of time, of what the
 * entity is doing (walking, standing dead still, being hurt) and of the gesture
 * the server asked for. Black Smile moves in small stutters with stiff arms and
 * a head that twitches; White Smile floats while it is spectral and becomes more
 * and more wrong as it turns. A gesture blends in and out so nothing snaps.
 */
public class SmileBodyModel<T extends SmileBodyEntity> extends PlayerEntityModel<T> {
    public static final EntityModelLayer BLACK = new EntityModelLayer(TheSmile.id("black_smile"), "main");
    public static final EntityModelLayer WHITE = new EntityModelLayer(TheSmile.id("white_smile"), "main");

    private final ModelPart leftEar;
    private final ModelPart rightEar;

    public SmileBodyModel(ModelPart root) {
        super(root, false);
        ModelPart head = root.getChild(EntityModelPartNames.HEAD);
        this.leftEar = head.hasChild("smile_left_ear") ? head.getChild("smile_left_ear") : null;
        this.rightEar = head.hasChild("smile_right_ear") ? head.getChild("smile_right_ear") : null;
    }

    /** The vanilla player layout, plus two small pointed ears for Black Smile. */
    public static TexturedModelData texturedModelData(boolean ears) {
        ModelData data = PlayerEntityModel.getTexturedModelData(Dilation.NONE, false);
        if (ears) {
            ModelPartData head = data.getRoot().getChild(EntityModelPartNames.HEAD);
            head.addChild("smile_left_ear", ModelPartBuilder.create().uv(0, 0)
                    .cuboid(-1.0f, -3.0f, -0.5f, 2.0f, 3.0f, 1.0f), ModelTransform.of(2.6f, -8.0f, 0.0f, 0.0f, 0.0f, 0.22f));
            head.addChild("smile_right_ear", ModelPartBuilder.create().uv(0, 0).mirrored()
                    .cuboid(-1.0f, -3.0f, -0.5f, 2.0f, 3.0f, 1.0f), ModelTransform.of(-2.6f, -8.0f, 0.0f, 0.0f, 0.0f, -0.22f));
        }
        return TexturedModelData.of(data, 64, 64);
    }

    @Override
    public void setAngles(T entity, float limbAngle, float limbDistance, float age, float headYaw, float headPitch) {
        boolean black = entity instanceof SmileEntity;
        WhitePhase phase = entity instanceof WhiteSmileEntity white ? white.phase() : null;
        boolean spectral = phase == WhitePhase.SPECTRAL;
        boolean wrong = phase != null && phase.stage() >= WhitePhase.TURNING.stage();
        float delta = age - entity.age;

        if (black) {
            // It walks in held poses, a few frames at a time: a stop-motion gait.
            limbAngle = MathHelper.floor(limbAngle * 1.6f) / 1.6f;
        }
        if (spectral) {
            // Its feet do not quite touch anything.
            limbDistance *= 0.25f;
        }
        // One model instance draws every body of a type, and vanilla never
        // resets these: everything below adds to them, so start from zero or
        // the offsets pile up frame after frame (and from one body to the next).
        this.head.roll = 0.0f;
        this.body.yaw = 0.0f;
        this.body.roll = 0.0f;
        this.rightArm.roll = 0.0f;
        this.leftArm.roll = 0.0f;
        this.rightArm.yaw = 0.0f;
        this.leftArm.yaw = 0.0f;
        super.setAngles(entity, limbAngle, limbDistance, age, headYaw, headPitch);
        this.body.pitch = 0.0f;
        this.rightArm.pivotY = 2.0f;
        this.leftArm.pivotY = 2.0f;

        // Stiff, long arms that barely swing.
        float swing = black ? 0.3f : wrong ? 0.45f : 0.7f;
        this.rightArm.pitch *= swing;
        this.leftArm.pitch *= swing;
        float breath = MathHelper.sin(age * 0.055f + entity.getId());
        this.body.pitch += 0.015f * breath;
        this.rightArm.roll += 0.03f + 0.02f * breath;
        this.leftArm.roll -= 0.03f + 0.02f * breath;

        if (black) {
            this.rightArm.pitch -= 0.06f;
            this.leftArm.pitch -= 0.06f;
            // Now and then the head jerks a few degrees and holds there.
            this.head.roll += twitch(entity.getId(), age) * 0.18f;
        }
        if (spectral) {
            float drift = MathHelper.sin(age * 0.04f + entity.getId() * 0.7f);
            this.rightArm.pitch += -0.18f + 0.1f * drift;
            this.leftArm.pitch += -0.18f - 0.1f * drift;
            this.rightLeg.pitch = 0.12f + 0.05f * drift;
            this.leftLeg.pitch = 0.08f - 0.05f * drift;
            this.body.pitch += 0.04f;
        }
        if (wrong) {
            // Shoulders up, head resting further over than it should.
            this.head.roll += phase == WhitePhase.HOSTILE ? 0.32f : 0.14f;
            this.rightArm.roll += 0.12f;
            this.leftArm.roll -= 0.12f;
            this.rightArm.pivotY -= 1.0f;
            this.leftArm.pivotY -= 1.0f;
        }

        if (entity.isStandingStill() && !entity.isGesturing()) {
            // Stalking: perfectly still. Only the head follows you.
            this.rightArm.pitch = black ? -0.04f : 0.0f;
            this.leftArm.pitch = black ? -0.04f : 0.0f;
            this.rightLeg.pitch = 0.0f;
            this.leftLeg.pitch = 0.0f;
            this.body.pitch = 0.0f;
        }

        this.gesture(entity, entity.gesture(), entity.gestureProgress(delta), age, black);

        if (entity.hurtTime > 0) {
            float flinch = (entity.hurtTime - delta) / 10.0f;
            flinch = MathHelper.clamp(flinch, 0.0f, 1.0f);
            this.body.pitch -= 0.22f * flinch;
            this.head.pitch -= 0.35f * flinch;
            this.rightArm.pitch += 0.3f * flinch;
            this.leftArm.pitch += 0.3f * flinch;
        }

        this.syncLayers();
    }

    /** A held, occasional jerk of the head: 0 most of the time, then a sudden ±1 for a moment. */
    private static float twitch(int seed, float age) {
        int window = MathHelper.floor(age / 23.0f);
        int hash = (window * 734287 + seed * 912931) & 0xFFFF;
        if (hash % 7 != 0) {
            return 0.0f;
        }
        return (hash & 1) == 0 ? 1.0f : -1.0f;
    }

    /** Smooth in over the first fifth of a gesture and out over the last fifth. */
    private static float envelope(float progress) {
        float in = MathHelper.clamp(progress / 0.2f, 0.0f, 1.0f);
        float out = MathHelper.clamp((1.0f - progress) / 0.2f, 0.0f, 1.0f);
        float e = Math.min(in, out);
        return e * e * (3.0f - 2.0f * e);
    }

    private void gesture(T entity, Gesture gesture, float p, float age, boolean black) {
        if (gesture == Gesture.NONE || !entity.isGesturing() && gesture != Gesture.VANISH) {
            return;
        }
        float env = envelope(p);
        float side = (entity.getId() & 1) == 0 ? 1.0f : -1.0f;
        float tau = MathHelper.TAU;
        switch (gesture) {
            case HEAD_TILT -> this.head.roll += 0.6f * env * side;
            case SHAKE_HEAD -> this.head.yaw += 0.55f * env * MathHelper.sin(p * tau * 2.0f);
            case PALM_STOP -> {
                this.rightArm.pitch = MathHelper.lerp(env, this.rightArm.pitch, -1.65f);
                this.rightArm.yaw = MathHelper.lerp(env, this.rightArm.yaw, -0.12f);
                this.rightArm.roll = MathHelper.lerp(env, this.rightArm.roll, 0.0f);
                this.head.pitch += 0.12f * env;
            }
            case POINT -> {
                this.rightArm.pitch = MathHelper.lerp(env, this.rightArm.pitch, -1.5f);
                this.rightArm.yaw = MathHelper.lerp(env, this.rightArm.yaw, -0.4f);
                this.head.yaw += 0.4f * env;
            }
            case LOOK_BEHIND -> {
                float turn = MathHelper.sin(p * MathHelper.PI);
                this.head.yaw += 1.15f * turn * side;
                this.body.yaw += 0.2f * turn * side;
                this.rightArm.pitch = MathHelper.lerp(env, this.rightArm.pitch, -0.9f);
            }
            case BECKON -> {
                this.rightArm.pitch = MathHelper.lerp(env, this.rightArm.pitch,
                        -1.25f + 0.35f * MathHelper.sin(p * tau * 3.0f));
                this.rightArm.yaw = MathHelper.lerp(env, this.rightArm.yaw, -0.2f);
                this.head.roll += 0.12f * env * side;
            }
            case PLEAD -> {
                this.rightArm.pitch = MathHelper.lerp(env, this.rightArm.pitch, -1.05f);
                this.leftArm.pitch = MathHelper.lerp(env, this.leftArm.pitch, -1.05f);
                this.rightArm.yaw = MathHelper.lerp(env, this.rightArm.yaw, -0.45f);
                this.leftArm.yaw = MathHelper.lerp(env, this.leftArm.yaw, 0.45f);
                this.head.pitch += 0.25f * env;
                this.head.roll += 0.15f * env * side;
            }
            case WAVE -> {
                this.rightArm.pitch = MathHelper.lerp(env, this.rightArm.pitch, -2.7f);
                this.rightArm.roll = MathHelper.lerp(env, this.rightArm.roll,
                        0.35f * MathHelper.sin(p * tau * 3.0f));
            }
            case HEAD_SNAP -> {
                float snap = MathHelper.clamp(p * 8.0f, 0.0f, 1.0f);
                float release = MathHelper.clamp((1.0f - p) / 0.25f, 0.0f, 1.0f);
                this.head.roll += 1.4f * snap * release * side;
                this.head.pitch += 0.25f * snap * release;
            }
            case REACH -> {
                this.rightArm.pitch = MathHelper.lerp(env, this.rightArm.pitch, -1.62f);
                this.leftArm.pitch = MathHelper.lerp(env, this.leftArm.pitch, -1.62f);
                this.rightArm.yaw = MathHelper.lerp(env, this.rightArm.yaw, 0.08f);
                this.leftArm.yaw = MathHelper.lerp(env, this.leftArm.yaw, -0.08f);
                this.body.pitch += 0.3f * env;
                this.head.pitch += 0.2f * env;
            }
            case FLINCH -> {
                float hit = MathHelper.sin(p * MathHelper.PI);
                this.body.pitch -= 0.3f * hit;
                this.head.pitch -= 0.4f * hit;
                this.rightArm.pitch += 0.4f * hit;
                this.leftArm.pitch += 0.4f * hit;
            }
            case APPEAR, VANISH -> {
                // Limbs out of joint while the body assembles or comes apart.
                float broken = gesture == Gesture.APPEAR ? 1.0f - p : p;
                float j = age * 1.7f;
                this.head.yaw += broken * 0.9f * MathHelper.sin(j * 1.3f);
                this.head.roll += broken * 0.7f * MathHelper.sin(j * 0.9f + 1.0f);
                this.rightArm.pitch += broken * 1.4f * MathHelper.sin(j + 2.0f);
                this.leftArm.pitch += broken * 1.4f * MathHelper.sin(j * 1.1f + 4.0f);
                this.rightArm.roll += broken * 0.8f;
                this.leftArm.roll -= broken * 0.8f;
                this.rightLeg.pitch += broken * 0.5f * MathHelper.sin(j * 0.7f);
                this.leftLeg.pitch -= broken * 0.5f * MathHelper.sin(j * 0.8f);
            }
            case STRAIN, NONE -> {
            }
        }
        if (black && gesture == Gesture.SHAKE_HEAD) {
            this.head.pitch += 0.08f * env;
        }
    }

    /** The outer layers and ears follow the parts they belong to. */
    protected void syncLayers() {
        this.hat.copyTransform(this.head);
        this.jacket.copyTransform(this.body);
        this.leftSleeve.copyTransform(this.leftArm);
        this.rightSleeve.copyTransform(this.rightArm);
        this.leftPants.copyTransform(this.leftLeg);
        this.rightPants.copyTransform(this.rightLeg);
        if (this.leftEar != null) {
            this.leftEar.visible = true;
            this.rightEar.visible = true;
        }
    }
}
