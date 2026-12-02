package dev.thesmile.client;

import dev.thesmile.TheSmile;
import dev.thesmile.entity.SmileEntity;
import net.minecraft.client.model.Dilation;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.EntityModelLayer;

/**
 * Exactly a player model: same skull, same shoulders, same limb lengths, same
 * 64x64 skin layout as Steve. Nothing exotic is added to the geometry, because
 * the point is that it reads as a person standing there. The only things that
 * make it wrong are its skin and what it does.
 */
public class SmileModel extends BipedEntityModel<SmileEntity> {
    public static final EntityModelLayer LAYER = new EntityModelLayer(TheSmile.id("smile"), "main");

    private final SmileAnimator animator = new SmileAnimator();

    public SmileModel(ModelPart root) {
        super(root);
        // There is no hat layer. A second, slightly larger head would only hide
        // the one thing about it that is worth seeing.
        this.hat.visible = false;
    }

    public static TexturedModelData getTexturedModelData() {
        // The vanilla Steve geometry and UVs, unmodified: this model is exactly a
        // player in every dimension, because that is what the entity has to be.
        return TexturedModelData.of(BipedEntityModel.getModelData(Dilation.NONE, 0.0f), 64, 64);
    }

    @Override
    public void setAngles(SmileEntity entity, float limbAngle, float limbDistance,
                          float animationProgress, float headYaw, float headPitch) {
        this.animator.animate(this, entity, limbAngle, limbDistance, animationProgress, headYaw, headPitch);
    }

    public SmileAnimator animator() {
        return this.animator;
    }
}
