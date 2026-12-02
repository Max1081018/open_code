package dev.thesmile.client;

import dev.thesmile.entity.SmileEntity;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.util.Identifier;

/**
 * One render pass, one skin. The skin itself is the face animation: four 64x64
 * skins that differ only in the pixels of the head's front face.
 * <p>
 * The layer is emissive on purpose. Its body is almost pure black, so shading
 * barely changes it, but the eyes and the grin stay bright when there is no light
 * at all - which is exactly when you are most likely to be looking for it.
 */
public class SmileRenderer extends LivingEntityRenderer<SmileEntity, SmileModel> {
    public SmileRenderer(EntityRendererFactory.Context context) {
        super(context, new SmileModel(context.getModelLoader().getModelPart(SmileModel.LAYER)), 0.0f);
        this.shadowRadius = 0.0f;
    }

    @Override
    public Identifier getTexture(SmileEntity entity) {
        return entity.faceState().texture();
    }

    @Override
    protected RenderLayer getRenderLayer(SmileEntity entity, boolean showBody, boolean translucent, boolean showOutline) {
        Identifier texture = this.getTexture(entity);
        return showBody || showOutline
                ? RenderLayer.getEntityTranslucentEmissive(texture)
                : null;
    }
}
