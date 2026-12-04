package dev.thesmile.client;

import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.resource.ResourceManager;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;

import dev.thesmile.Safe;
import dev.thesmile.client.render.BlackSmileRenderer;
import dev.thesmile.client.render.SmileBodyModel;
import dev.thesmile.client.render.SmileParticle;
import dev.thesmile.client.render.VesselModel;
import dev.thesmile.client.render.VesselRenderer;
import dev.thesmile.client.render.WhiteSmileRenderer;
import dev.thesmile.net.CinematicPayload;
import dev.thesmile.net.PresencePayload;
import dev.thesmile.net.QaShotPayload;
import dev.thesmile.registry.ModEntities;
import dev.thesmile.registry.ModParticles;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;

public class TheSmileClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        // The automatic grade: on for every world, no settings needed.
        SmileAtmosphere.init();

        EntityModelLayerRegistry.registerModelLayer(SmileBodyModel.BLACK, () -> SmileBodyModel.texturedModelData(true));
        EntityModelLayerRegistry.registerModelLayer(SmileBodyModel.WHITE, () -> SmileBodyModel.texturedModelData(false));
        EntityModelLayerRegistry.registerModelLayer(VesselModel.LAYER, VesselModel::texturedModelData);
        EntityRendererRegistry.register(ModEntities.SMILE, BlackSmileRenderer::new);
        EntityRendererRegistry.register(ModEntities.WHITE_SMILE, WhiteSmileRenderer::new);
        EntityRendererRegistry.register(ModEntities.VESSEL, VesselRenderer::new);

        ParticleFactoryRegistry particles = ParticleFactoryRegistry.getInstance();
        particles.register(ModParticles.SPECTRAL_WISP, sprites -> new SmileParticle.Factory(sprites, SmileParticle.Kind.WISP));
        particles.register(ModParticles.VOID_ASH, sprites -> new SmileParticle.Factory(sprites, SmileParticle.Kind.ASH));
        particles.register(ModParticles.RITUAL_GLYPH, sprites -> new SmileParticle.Factory(sprites, SmileParticle.Kind.GLYPH));

        ClientPlayNetworking.registerGlobalReceiver(PresencePayload.ID, (payload, context) ->
                SmileClientState.update(payload.presence(), payload.glitchTicks(), payload.near(),
                        payload.stage(), payload.flags()));
        ClientPlayNetworking.registerGlobalReceiver(CinematicPayload.ID, (payload, context) ->
                SmileCinematics.start(payload.kind(), payload.ticks(), payload.strength()));
        ClientPlayNetworking.registerGlobalReceiver(QaShotPayload.ID, (payload, context) ->
                SmileQa.capture(context.client(), payload.name()));

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            SmileClientState.reset();
            SmileAtmosphere.reset();
            SmileShader.reset();
            SmileCinematics.reset();
            SmileAmbience.reset();
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            Safe.run("client state", SmileClientState::tick);
            Safe.run("cinematics", SmileCinematics::tick);
            Safe.run("ambience", () -> SmileAmbience.tick(client));
            SmileQa.tick(client);
        });

        HudRenderCallback.EVENT.register((context, tickCounter) ->
                Safe.run("hud", () -> SmileHud.render(context, tickCounter)));
        SmileShader.init();
        ResourceManagerHelper.get(ResourceType.CLIENT_RESOURCES).registerReloadListener(
                new SimpleSynchronousResourceReloadListener() {
                    @Override
                    public Identifier getFabricId() {
                        return Identifier.of("thesmile", "grade");
                    }

                    @Override
                    public void reload(ResourceManager manager) {
                        SmileShader.reset();
                    }
                });
    }
}
