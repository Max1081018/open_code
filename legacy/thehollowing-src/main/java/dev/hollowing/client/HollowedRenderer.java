package dev.hollowing.client;

import dev.hollowing.TheHollowing;
import dev.hollowing.entity.HollowedEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;

public class HollowedRenderer extends EntityRenderer<HollowedEntity> {
    private static final Identifier TEXTURE = TheHollowing.id("textures/entity/hollowed.png");

    private final HollowedModel model;

    public HollowedRenderer(EntityRendererFactory.Context context) {
        super(context);
        this.model = new HollowedModel(context.getModelLoader().getModelPart(HollowedModel.LAYER));
        this.shadowRadius = 0.0f;
        this.shadowOpacity = 0.0f;
    }

    @Override
    public Identifier getTexture(HollowedEntity entity) {
        return TEXTURE;
    }

    @Override
    public void render(HollowedEntity entity, float yaw, float tickDelta, MatrixStack matrices,
                       VertexConsumerProvider vertexConsumers, int light) {
        matrices.push();

        float limbAngle = entity.limbAnimator.getPos(tickDelta);
        float limbDistance = entity.limbAnimator.getSpeed(tickDelta);
        this.model.setAngles(entity, limbAngle, limbDistance, entity.age + tickDelta, yaw, entity.getPitch());

        VertexConsumer vertices = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(TEXTURE));
        this.model.render(matrices, vertices, light, OverlayTexture.DEFAULT_UV, 0xFFFFFFFF);

        matrices.pop();

        super.render(entity, yaw, tickDelta, matrices, vertexConsumers, light);
    }
}
