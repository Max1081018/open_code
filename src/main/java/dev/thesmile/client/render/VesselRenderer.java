package dev.thesmile.client.render;

import dev.thesmile.TheSmile;
import dev.thesmile.entity.FaceState;
import dev.thesmile.entity.VesselEntity;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.util.Identifier;

/** The two-headed body of the first summoning. */
public class VesselRenderer extends SmileBodyRenderer<VesselEntity, VesselModel> {
    private static final Identifier TEXTURE = TheSmile.id("textures/entity/vessel.png");

    public VesselRenderer(EntityRendererFactory.Context context) {
        super(context, new VesselModel(context.getPart(VesselModel.LAYER)));
    }

    @Override
    public Identifier getTexture(VesselEntity entity) {
        return TEXTURE;
    }

    @Override
    protected Identifier glowTexture(VesselEntity entity) {
        return FaceState.RED.glow();
    }

    @Override
    protected float[] proportions(VesselEntity entity) {
        float split = entity.split();
        return new float[] {1.0f + 0.08f * split, 1.08f + 0.04f * split};
    }
}
