package dev.thesmile.client;

import dev.thesmile.SmileConfig;
import dev.thesmile.entity.FaceState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

import java.util.Random;

/**
 * Screen effects, kept to what Minecraft itself would draw. When one of them is
 * close, the edges of the screen darken with the game's own vignette texture
 * (on a PC the night filter does this instead), and very occasionally a face
 * shows in the corner of your eye for a handful of ticks. Nothing at all
 * otherwise: no tint over the HUD, no fake static.
 */
public final class SmileHud {
    private static final Identifier VIGNETTE = Identifier.ofVanilla("textures/misc/vignette.png");

    private SmileHud() {
    }

    public static void render(DrawContext context, RenderTickCounter tickCounter) {
        if (!SmileConfig.INSTANCE.hudEffects) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.options.hudHidden) {
            return;
        }
        int width = context.getScaledWindowWidth();
        int height = context.getScaledWindowHeight();
        SmileCinematics.render(context, width, height, tickCounter.getTickDelta(false));
        float presence = SmileClientState.presence();
        if (presence > 0.08f && !SmileShader.active()) {
            vignette(context, width, height, presence);
        }
        int glitch = SmileClientState.glitchTicks();
        if (glitch > 0) {
            faceFlash(context, width, height, glitch);
        }
    }

    /** The vanilla vignette, drawn the way the game draws it, darker the closer it is. */
    private static void vignette(DrawContext context, int width, int height, float presence) {
        float dark = MathHelper.clamp((presence - 0.08f) * 0.9f, 0.0f, 0.75f);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(GlStateManager.SrcFactor.ZERO, GlStateManager.DstFactor.ONE_MINUS_SRC_COLOR,
                GlStateManager.SrcFactor.ONE, GlStateManager.DstFactor.ZERO);
        context.setShaderColor(dark, dark, dark, 1.0f);
        context.drawTexture(VIGNETTE, 0, 0, -90, 0.0f, 0.0f, width, height, width, height);
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        context.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }

    /** A face, very large, out of the corner of your eye, for a moment. */
    private static void faceFlash(DrawContext context, int width, int height, int glitchTicks) {
        int seed = SmileClientState.glitchSeed();
        Random random = new Random(seed * 7919L + 13L);
        float alpha = Math.min(1.0f, glitchTicks / 12.0f) * 0.55f;
        if (alpha <= 0.02f) {
            return;
        }

        int size = 26 + random.nextInt(34);
        int x = random.nextInt(Math.max(1, width - size));
        int y = random.nextInt(Math.max(1, height - size));

        Identifier face = FaceState.RED.texture();
        RenderSystem.enableBlend();
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, alpha);

        context.getMatrices().push();
        context.getMatrices().translate(x, y, 0.0);
        float scale = size / 32.0f;
        context.getMatrices().scale(scale, scale, 1.0f);
        // Only the head's front face: the skins are 256 by 256, four times the
        // vanilla layout, so the face is the 32 by 32 square at (32, 32).
        context.drawTexture(face, 0, 0, 32, 32, 32, 32, 256, 256);
        context.getMatrices().pop();

        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
    }
}
