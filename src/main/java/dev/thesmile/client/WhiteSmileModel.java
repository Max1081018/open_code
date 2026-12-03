package dev.thesmile.client;

import dev.thesmile.TheSmile;
import dev.thesmile.entity.WhiteSmileEntity;
import net.minecraft.client.model.Dilation;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.EntityModelLayer;

/**
 * The same person-shaped skeleton as the black one, on purpose: it is the same
 * kind of thing, and it should be immediately recognisable as one. The white
 * head sits on it exactly where the black head sits on the other.
 */
public class WhiteSmileModel extends BipedEntityModel<WhiteSmileEntity> {
    public static final EntityModelLayer LAYER =
            new EntityModelLayer(TheSmile.id("white_smile"), "main");

    private final WhiteSmileAnimator animator = new WhiteSmileAnimator();

    public WhiteSmileModel(ModelPart root) {
        super(root);
        this.hat.visible = false;
    }

    public static TexturedModelData getTexturedModelData() {
        return TexturedModelData.of(BipedEntityModel.getModelData(Dilation.NONE, 0.0f), 64, 64);
    }

    @Override
    public void setAngles(WhiteSmileEntity entity, float limbAngle, float limbDistance,
                          float animationProgress, float headYaw, float headPitch) {
        this.animator.animate(this, entity, limbAngle, limbDistance,
                animationProgress, headYaw, headPitch);
    }
}
