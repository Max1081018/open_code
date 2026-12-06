package dev.thesmile.mixin.client;

import dev.thesmile.client.SmileSky;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Red nights: the sky and the clouds go dark red with the fog. */
@Mixin(ClientWorld.class)
public abstract class ClientWorldMixin {
    @Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true)
    private void thesmile$redSky(Vec3d cameraPos, float tickDelta, CallbackInfoReturnable<Vec3d> cir) {
        SmileSky.skyHooked = true;
        float amount = SmileSky.redness();
        if (amount > 0.001f) {
            cir.setReturnValue(SmileSky.tint(cir.getReturnValue(), amount));
        }
    }

    @Inject(method = "getCloudsColor", at = @At("RETURN"), cancellable = true)
    private void thesmile$redClouds(float tickDelta, CallbackInfoReturnable<Vec3d> cir) {
        float amount = SmileSky.redness();
        if (amount > 0.001f) {
            cir.setReturnValue(SmileSky.tint(cir.getReturnValue(), amount * 0.8f));
        }
    }
}
