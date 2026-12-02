package dev.hollowing.client;

import dev.hollowing.TheHollowing;
import dev.hollowing.entity.HollowedEntity;
import net.minecraft.client.model.Dilation;
import net.minecraft.client.model.ModelData;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.ModelPartBuilder;
import net.minecraft.client.model.ModelPartData;
import net.minecraft.client.model.ModelTransform;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.client.render.entity.model.EntityModelLayer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;

/**
 * A tall, thin, wrong-proportioned figure: legs too long, arms that reach past its
 * knees, a head with no face on it. No external model files, no third-party animation
 * library - the whole skeleton is authored here so it can never break on a mod update.
 */
public class HollowedModel extends EntityModel<HollowedEntity> {
    public static final EntityModelLayer LAYER = new EntityModelLayer(TheHollowing.id("hollowed"), "main");

    private final ModelPart root;
    private final ModelPart torso;
    private final ModelPart head;
    private final ModelPart leftArm;
    private final ModelPart rightArm;
    private final ModelPart leftLeg;
    private final ModelPart rightLeg;

    public HollowedModel(ModelPart root) {
        this.root = root.getChild("root");
        this.torso = this.root.getChild("torso");
        this.head = this.torso.getChild("head");
        this.leftArm = this.torso.getChild("left_arm");
        this.rightArm = this.torso.getChild("right_arm");
        this.leftLeg = this.root.getChild("left_leg");
        this.rightLeg = this.root.getChild("right_leg");
    }

    public static TexturedModelData getTexturedModelData() {
        ModelData data = new ModelData();
        ModelPartData root = data.getRoot().addChild("root",
                ModelPartBuilder.create(),
                ModelTransform.pivot(0.0f, 0.0f, 0.0f));

        ModelPartData torso = root.addChild("torso",
                ModelPartBuilder.create()
                        .uv(16, 16)
                        .cuboid(-3.0f, -28.0f, -2.0f, 6.0f, 28.0f, 4.0f, new Dilation(0.15f)),
                ModelTransform.pivot(0.0f, -18.0f, 0.0f));

        torso.addChild("head",
                ModelPartBuilder.create()
                        .uv(0, 0)
                        .cuboid(-3.0f, -8.0f, -3.0f, 6.0f, 8.0f, 6.0f, new Dilation(0.1f)),
                ModelTransform.pivot(0.0f, -28.0f, 0.0f));

        torso.addChild("left_arm",
                ModelPartBuilder.create()
                        .uv(0, 32)
                        .cuboid(0.0f, 0.0f, -1.0f, 2.0f, 38.0f, 2.0f),
                ModelTransform.pivot(3.2f, -25.0f, 0.0f));

        torso.addChild("right_arm",
                ModelPartBuilder.create()
                        .uv(0, 32)
                        .cuboid(-2.0f, 0.0f, -1.0f, 2.0f, 38.0f, 2.0f),
                ModelTransform.pivot(-3.2f, -25.0f, 0.0f));

        root.addChild("left_leg",
                ModelPartBuilder.create()
                        .uv(12, 32)
                        .cuboid(-1.0f, 0.0f, -1.0f, 2.0f, 18.0f, 2.0f),
                ModelTransform.pivot(1.6f, -18.0f, 0.0f));

        root.addChild("right_leg",
                ModelPartBuilder.create()
                        .uv(12, 32)
                        .cuboid(-1.0f, 0.0f, -1.0f, 2.0f, 18.0f, 2.0f),
                ModelTransform.pivot(-1.6f, -18.0f, 0.0f));

        return TexturedModelData.of(data, 64, 64);
    }

    @Override
    public void setAngles(HollowedEntity entity, float limbAngle, float limbDistance,
                          float animationProgress, float headYaw, float headPitch) {
        float swing = MathHelper.cos(limbAngle * 0.42f) * 0.85f * limbDistance;
        boolean frozen = entity.isHollowFrozen();

        this.head.yaw = headYaw * 0.017453292f;
        this.head.pitch = headPitch * 0.017453292f;

        if (frozen) {
            // Caught mid-step. Perfectly still, head locked on you.
            this.leftArm.pitch = 0.0f;
            this.rightArm.pitch = 0.0f;
            this.leftLeg.pitch = 0.0f;
            this.rightLeg.pitch = 0.0f;
            this.torso.pitch = 0.0f;
            this.torso.yaw = 0.0f;
        } else {
            this.leftLeg.pitch = swing;
            this.rightLeg.pitch = -swing;
            this.leftArm.pitch = -swing * 0.5f;
            this.rightArm.pitch = swing * 0.5f;
            this.leftArm.roll = 0.05f;
            this.rightArm.roll = -0.05f;
            this.torso.pitch = 0.14f;
            this.torso.yaw = MathHelper.sin(animationProgress * 0.045f) * 0.03f;
        }

        // Slow, too-regular breathing. It is the only thing that moves when frozen.
        this.root.pivotY = MathHelper.sin(animationProgress * 0.05f) * 0.3f;
    }

    @Override
    public void render(MatrixStack matrices, VertexConsumer vertices, int light, int overlay, int color) {
        this.root.render(matrices, vertices, light, overlay, color);
    }
}
