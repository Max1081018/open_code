package dev.thesmile.client.render;

import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

/**
 * White Smile. While it is spectral only the head is really there and the body
 * thickens as it is helped; once it is whole it is opaque; as it turns, an echo
 * of it lags a fraction behind and the proportions stretch.
 */
public class WhiteSmileRenderer extends SmileBodyRenderer<WhiteSmileEntity, SmileBodyModel<WhiteSmileEntity>> {
    public WhiteSmileRenderer(EntityRendererFactory.Context context) {
        super(context, new SmileBodyModel<>(context.getPart(SmileBodyModel.WHITE)));
    }

    @Override
    public Identifier getTexture(WhiteSmileEntity entity) {
        return entity.phase().texture();
    }

    @Override
    protected Identifier glowTexture(WhiteSmileEntity entity) {
        return entity.phase().glow();
    }

    @Override
    protected float solidity(WhiteSmileEntity entity, float tickDelta) {
        if (entity.phase() == WhitePhase.SPECTRAL) {
            // The texture already makes the body faint; this makes all of it waver.
            float waver = 0.08f * MathHelper.sin((entity.age + tickDelta) * 0.09f);
            return MathHelper.clamp(0.55f + 0.45f * entity.materialized() + waver, 0.3f, 1.0f);
        }
        if (entity.phase() == WhitePhase.TURNING) {
            // Every so often, for a frame or two, it is not entirely there.
            return ((entity.age / 3) * 2654435761L & 0x3F) == 0 ? 0.55f : 1.0f;
        }
        return 1.0f;
    }

    @Override
    protected float echo(WhiteSmileEntity entity, float tickDelta) {
        return switch (entity.phase()) {
            case SPECTRAL -> 0.6f;
            case COMPLETE -> 0.0f;
            case TURNING -> 0.7f;
            case HOSTILE -> 1.0f;
        };
    }

    @Override
    protected float[] proportions(WhiteSmileEntity entity) {
        return switch (entity.phase()) {
            case SPECTRAL -> new float[] {0.93f, 1.02f};
            case COMPLETE -> new float[] {0.95f, 1.03f};
            case TURNING -> new float[] {0.92f, 1.07f};
            case HOSTILE -> new float[] {0.9f, 1.13f};
        };
    }
}
