package dev.thesmile.client.render;

import dev.thesmile.entity.Gesture;
import dev.thesmile.entity.SmileBodyEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.ColorHelper;
import net.minecraft.util.math.MathHelper;
import org.jetbrains.annotations.Nullable;

/**
 * Draws one of them in up to three passes, all inside the same pose:
 * <ol>
 *   <li>the body, translucent, so it can fade in, fade out, or be half there;</li>
 *   <li>an echo: a second, fainter copy a little out of step (White Smile, once it starts to turn);</li>
 *   <li>the glow: eyes and grin, full bright, so the face is visible in total darkness.</li>
 * </ol>
 * The scale is distorted too: a little too tall and too thin, and while it
 * assembles or comes apart it stretches and narrows instead of popping.
 */
public abstract class SmileBodyRenderer<T extends SmileBodyEntity, M extends SmileBodyModel<T>>
        extends LivingEntityRenderer<T, M> {

    protected SmileBodyRenderer(EntityRendererFactory.Context context, M model) {
        super(context, model, 0.0f);
        this.shadowRadius = 0.0f;
        this.addFeature(new Layers(this));
    }

    /** The glowing face, or null for none. */
    @Nullable
    protected abstract Identifier glowTexture(T entity);

    /** 0..1 how solid the body is, before appearing and vanishing are applied. */
    protected float solidity(T entity, float tickDelta) {
        return 1.0f;
    }

    /** How strongly the out-of-step echo shows, 0 for none. */
    protected float echo(T entity, float tickDelta) {
        return 0.0f;
    }

    /** Base proportions: (width, height). */
    protected float[] proportions(T entity) {
        return new float[] {0.95f, 1.06f};
    }

    /** Multiplies solidity by how far the body is through appearing or vanishing. */
    protected float presence(T entity, float tickDelta) {
        Gesture gesture = entity.gesture();
        float p = entity.gestureProgress(tickDelta);
        if (gesture == Gesture.APPEAR && entity.isGesturing()) {
            return p * p;
        }
        if (gesture == Gesture.VANISH) {
            return 1.0f - p;
        }
        return 1.0f;
    }

    @Override
    protected RenderLayer getRenderLayer(T entity, boolean showBody, boolean translucent, boolean showOutline) {
        // Everything is drawn by the feature below, where the colour can carry alpha.
        return null;
    }

    @Override
    protected boolean hasLabel(T entity) {
        return false;
    }

    @Override
    protected void scale(T entity, MatrixStack matrices, float tickDelta) {
        float[] base = this.proportions(entity);
        float width = base[0];
        float height = base[1];
        Gesture gesture = entity.gesture();
        float p = entity.gestureProgress(tickDelta);
        if (gesture == Gesture.APPEAR && entity.isGesturing()) {
            float grow = 1.0f - (1.0f - p) * (1.0f - p);
            height *= 0.35f + 0.65f * grow + 0.25f * (1.0f - p);
            width *= 0.4f + 0.6f * grow;
        } else if (gesture == Gesture.VANISH) {
            height *= 1.0f + 0.5f * p;
            width *= 1.0f - 0.85f * p;
        }
        matrices.scale(width, height, width);
    }

    private final class Layers extends FeatureRenderer<T, M> {
        Layers(SmileBodyRenderer<T, M> context) {
            super(context);
        }

        @Override
        public void render(MatrixStack matrices, VertexConsumerProvider consumers, int light, T entity,
                           float limbAngle, float limbDistance, float tickDelta, float animationProgress,
                           float headYaw, float headPitch) {
            if (entity.isInvisible()) {
                return;
            }
            M model = this.getContextModel();
            float alpha = MathHelper.clamp(SmileBodyRenderer.this.solidity(entity, tickDelta)
                    * SmileBodyRenderer.this.presence(entity, tickDelta), 0.0f, 1.0f);
            if (alpha <= 0.01f) {
                return;
            }
            int overlay = LivingEntityRenderer.getOverlay(entity, 0.0f);
            Identifier texture = SmileBodyRenderer.this.getTexture(entity);

            VertexConsumer body = consumers.getBuffer(RenderLayer.getEntityTranslucent(texture));
            model.render(matrices, body, light, overlay, ColorHelper.Argb.getArgb((int) (alpha * 255.0f), 255, 255, 255));

            float echo = SmileBodyRenderer.this.echo(entity, tickDelta) * alpha;
            if (echo > 0.01f) {
                float time = animationProgress * 0.21f + entity.getId();
                matrices.push();
                matrices.translate(MathHelper.sin(time) * 0.06f, MathHelper.sin(time * 1.7f) * 0.03f,
                        MathHelper.cos(time * 1.3f) * 0.06f);
                model.render(matrices, consumers.getBuffer(RenderLayer.getEntityTranslucent(texture)),
                        light, OverlayTexture.DEFAULT_UV,
                        ColorHelper.Argb.getArgb((int) (echo * 90.0f), 255, 255, 255));
                matrices.pop();
            }

            Identifier glow = SmileBodyRenderer.this.glowTexture(entity);
            if (glow != null) {
                // The eyes layer is additive, so brightness is the alpha.
                int level = (int) (255.0f * alpha);
                model.render(matrices, consumers.getBuffer(RenderLayer.getEyes(glow)), 0xF000F0,
                        OverlayTexture.DEFAULT_UV, ColorHelper.Argb.getArgb(255, level, level, level));
            }
        }
    }
}
