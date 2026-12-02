package dev.hollowing.client;

import dev.hollowing.net.DreadPayload;
import dev.hollowing.registry.ModEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;

public class HollowingClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EntityModelLayerRegistry.registerModelLayer(HollowedModel.LAYER, HollowedModel::getTexturedModelData);
        EntityRendererRegistry.register(ModEntities.HOLLOWED, HollowedRenderer::new);

        ClientPlayNetworking.registerGlobalReceiver(DreadPayload.ID, (payload, context) ->
                context.client().execute(() -> DreadClientState.accept(payload)));

        HudRenderCallback.EVENT.register(DreadHud::render);
        ClientTickEvents.END_CLIENT_TICK.register(DreadClientState::tick);
    }
}
