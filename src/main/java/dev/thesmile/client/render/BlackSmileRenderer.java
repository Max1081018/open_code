package dev.thesmile.client.render;

import dev.thesmile.entity.SmileEntity;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.util.Identifier;

/** Black Smile: solid black, a little too tall, with the face glowing. */
public class BlackSmileRenderer extends SmileBodyRenderer<SmileEntity, SmileBodyModel<SmileEntity>> {
    public BlackSmileRenderer(EntityRendererFactory.Context context) {
        super(context, new SmileBodyModel<>(context.getPart(SmileBodyModel.BLACK)));
    }

    @Override
    public Identifier getTexture(SmileEntity entity) {
        return entity.face().texture();
    }

    @Override
    protected Identifier glowTexture(SmileEntity entity) {
        return entity.face().showsFace() ? entity.face().glow() : null;
    }

    @Override
    protected float[] proportions(SmileEntity entity) {
        return new float[] {0.94f, 1.08f};
    }
}
