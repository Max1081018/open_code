package dev.hollowing.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.hollowing.HollowingConfig;
import dev.hollowing.client.DreadClientState;
import net.minecraft.client.render.BackgroundRenderer;
import net.minecraft.client.render.Camera;
import net.minecraft.util.math.MathHelper;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Pulls the fog in as dread rises, so the world literally closes in around you.
 * require = 0: if a future 1.21.x patch changes this method, the effect quietly
 * stops instead of crashing the game.
 */
@Mixin(BackgroundRenderer.class)
public class FogMixin {
    @Inject(method = "applyFog", at = @At("TAIL"), require = 0)
    private static void hollowing$thickenFog(Camera camera, BackgroundRenderer.FogType fogType, Vector4f color,
                                             float viewDistance, boolean thickFog, float tickDelta, CallbackInfo ci) {
        if (!HollowingConfig.INSTANCE.enableFog) {
            return;
        }

        float dread = DreadClientState.dread();
        if (dread <= 22.0f) {
            return;
        }

        float intensity = MathHelper.clamp((dread - 22.0f) / 78.0f, 0.0f, 1.0f);
        float start = RenderSystem.getShaderFogStart();
        float end = RenderSystem.getShaderFogEnd();

        RenderSystem.setShaderFogStart(Math.max(0.0f, start * (1.0f - 0.72f * intensity)));
        RenderSystem.setShaderFogEnd(Math.min(end, viewDistance * (1.0f - 0.55f * intensity)));
    }
}
