package dev.thesmile.mixin.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.thesmile.client.SmileSky;
import net.minecraft.client.render.BackgroundRenderer;
import net.minecraft.client.render.Camera;
import net.minecraft.block.enums.CameraSubmersionType;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Red nights: the fog and the clear colour (the horizon) go dark red. */
@Mixin(BackgroundRenderer.class)
public abstract class BackgroundRendererMixin {
    @Shadow
    private static float red;
    @Shadow
    private static float green;
    @Shadow
    private static float blue;

    @Inject(method = "render", at = @At("TAIL"))
    private static void thesmile$redNight(Camera camera, float tickDelta, ClientWorld world, int viewDistance,
                                          float skyDarkness, CallbackInfo ci) {
        SmileSky.fogHooked = true;
        float amount = SmileSky.redness();
        if (amount <= 0.001f || camera.getSubmersionType() != CameraSubmersionType.NONE) {
            return;
        }
        float[] c = SmileSky.tint(red, green, blue, amount);
        red = c[0];
        green = c[1];
        blue = c[2];
        RenderSystem.clearColor(red, green, blue, 0.0f);
    }
}
