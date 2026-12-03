package dev.thesmile.client;

import dev.thesmile.entity.WhiteSmileEntity;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.util.Identifier;

/**
 * One pass, one texture per phase.
 * <p>
 * The spectral texture has a low alpha for everything except the head, so the
 * head is the only physically solid part and the body genuinely reads as a
 * ghost. The complete texture is opaque. Nothing here changes the geometry,
 * which is the point: it is the same shape as the black one.
 */
public class WhiteSmileRenderer extends LivingEntityRenderer<WhiteSmileEntity, WhiteSmileModel> {
    public WhiteSmileRenderer(EntityRendererFactory.Context context) {
        super(context,
                new WhiteSmileModel(context.getModelLoader().getModelPart(WhiteSmileModel.LAYER)),
                0.0f);
        this.shadowRadius = 0.0f;
    }

    @Override
    public Identifier getTexture(WhiteSmileEntity entity) {
        return entity.phase().texture();
    }

    @Override
    protected RenderLayer getRenderLayer(WhiteSmileEntity entity, boolean showBody,
                                         boolean translucent, boolean showOutline) {
        return showBody || showOutline
                ? RenderLayer.getEntityTranslucentEmissive(this.getTexture(entity))
                : null;
    }
}
