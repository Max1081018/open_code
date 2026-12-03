package dev.thesmile.client;

import dev.thesmile.net.PresencePayload;
import dev.thesmile.net.QaShotPayload;
import dev.thesmile.registry.ModEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

public class TheSmileClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        // The automatic grade: on for every world, no settings needed.
        SmileAtmosphere.init();

        EntityModelLayerRegistry.registerModelLayer(SmileModel.LAYER, SmileModel::getTexturedModelData);
        EntityRendererRegistry.register(ModEntities.SMILE, SmileRenderer::new);

        EntityModelLayerRegistry.registerModelLayer(WhiteSmileModel.LAYER,
                WhiteSmileModel::getTexturedModelData);
        EntityRendererRegistry.register(ModEntities.WHITE_SMILE, WhiteSmileRenderer::new);

        ClientPlayNetworking.registerGlobalReceiver(PresencePayload.ID, (payload, context) ->
                SmileClientState.update(payload.presence(), payload.glitchTicks(), payload.near()));

        ClientPlayNetworking.registerGlobalReceiver(QaShotPayload.ID, (payload, context) ->
                SmileQa.capture(context.client(), payload.name()));

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            SmileClientState.reset();
            SmileAtmosphere.reset();
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            SmileClientState.tick();
            SmileQa.tick(client);
        });

        HudRenderCallback.EVENT.register(SmileHud::render);
    }
}
