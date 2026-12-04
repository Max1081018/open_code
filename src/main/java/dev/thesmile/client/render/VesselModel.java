package dev.thesmile.client.render;

import dev.thesmile.TheSmile;
import dev.thesmile.entity.VesselEntity;
import net.minecraft.client.model.Dilation;
import net.minecraft.client.model.ModelData;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.ModelPartBuilder;
import net.minecraft.client.model.ModelTransform;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.entity.model.EntityModelLayer;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.util.math.MathHelper;

/**
 * What the first altar makes: one body with two heads.
 * <p>
 * The black head sits where a head should; the white one grows out of the same
 * neck, using the texture's hat slot. As the ritual goes on ({@link VesselEntity#split()})
 * the two heads lean away from each other, the arms pull outward and the whole
 * body shudders, until the server replaces it with the two of them.
 */
public class VesselModel extends SmileBodyModel<VesselEntity> {
    public static final EntityModelLayer LAYER = new EntityModelLayer(TheSmile.id("vessel"), "main");

    private final ModelPart secondHead;

    public VesselModel(ModelPart root) {
        super(root);
        this.secondHead = root.getChild("second_head");
    }

    public static TexturedModelData texturedModelData() {
        ModelData data = PlayerEntityModel.getTexturedModelData(Dilation.NONE, false);
        data.getRoot().addChild("second_head", ModelPartBuilder.create().uv(32, 0)
                .cuboid(-4.0f, -8.0f, -4.0f, 8.0f, 8.0f, 8.0f), ModelTransform.NONE);
        return TexturedModelData.of(data, 64, 64);
    }

    @Override
    public void setAngles(VesselEntity entity, float limbAngle, float limbDistance, float age,
                          float headYaw, float headPitch) {
        super.setAngles(entity, 0.0f, 0.0f, age, headYaw * 0.3f, headPitch * 0.3f);
        float split = entity.split();
        float shudder = split * split * 0.06f;
        float s = MathHelper.sin(age * 2.9f) * shudder;
        float t = MathHelper.cos(age * 3.7f) * shudder;

        this.head.xScale = this.head.yScale = this.head.zScale = 0.82f;
        this.secondHead.xScale = this.secondHead.yScale = this.secondHead.zScale = 0.82f;
        this.head.pivotX = -2.4f - 3.2f * split;
        this.head.pivotY = 0.4f;
        this.head.roll = -0.18f - 0.55f * split + s;
        this.head.yaw = -0.25f * split + t;
        this.secondHead.copyTransform(this.head);
        this.secondHead.pivotX = 2.4f + 3.2f * split;
        this.secondHead.roll = 0.18f + 0.55f * split - t;
        this.secondHead.yaw = 0.25f * split - s;

        this.body.roll = s * 0.6f;
        this.rightArm.pitch = -0.2f - 0.6f * split;
        this.leftArm.pitch = -0.2f - 0.6f * split;
        this.rightArm.roll = 0.25f + 1.0f * split + t;
        this.leftArm.roll = -0.25f - 1.0f * split + s;
        this.rightLeg.roll = 0.05f + 0.12f * split;
        this.leftLeg.roll = -0.05f - 0.12f * split;
        this.hat.visible = false;
        this.syncLayers();
        this.hat.visible = false;
    }

    @Override
    protected Iterable<ModelPart> getHeadParts() {
        return com.google.common.collect.ImmutableList.of(this.head, this.secondHead);
    }
}
