package dev.thesmile.client;

import dev.thesmile.SmileConfig;
import dev.thesmile.entity.FaceState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

import java.util.Random;

/**
 * Screen effects. Everything here is deliberately small: a darkening at the edges,
 * a few frames of static, and very occasionally a face in the corner of your
 * screen for a handful of ticks. Nothing announces itself, nothing shakes the
 * camera, and nothing appears when the presence is low.
 */
public final class SmileHud {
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

        SmileCinematics.render(context, context.getScaledWindowWidth(), context.getScaledWindowHeight(),
                tickCounter.getTickDelta(false));
        float presence = SmileClientState.presence();
        int glitch = SmileClientState.glitchTicks();
        if (!SmileShader.drawn()) {
            nightFallback(context, client, tickCounter.getTickDelta(false));
        }
        if (presence < 0.06f && glitch <= 0) {
            return;
        }

        int width = context.getScaledWindowWidth();
        int height = context.getScaledWindowHeight();

        if (presence > 0.06f) {
            vignette(context, width, height, presence);
        }
        if (presence > 0.45f) {
            staticNoise(context, width, height, presence);
        }
        if (glitch > 0) {
            faceFlash(context, width, height, glitch);
        }
    }

    /**
     * Where the colour grade cannot run (most phone GL drivers), nights still get
     * some of its look from plain rectangles: a faint cold-blue dimming over
     * everything and soft dark corners. Nothing at all by day.
     */
    private static void nightFallback(DrawContext context, MinecraftClient client, float tickDelta) {
        if (client.world == null || !client.world.getDimension().hasSkyLight()) {
            return;
        }
        float time = (float) (client.world.getTimeOfDay() % 24000L) + tickDelta;
        float night = 1.0f - dev.thesmile.ai.SmileGrade.shaderDay(time);
        if (night < 0.02f) {
            return;
        }
        int width = context.getScaledWindowWidth();
        int height = context.getScaledWindowHeight();
        int tint = (int) (night * 58.0f);
        context.fill(0, 0, width, height, (tint << 24) | 0x0A0E18);
        int bands = 8;
        int thickness = Math.max(2, Math.min(width, height) / 40);
        for (int layer = 0; layer < bands; layer++) {
            float f = 1.0f - layer / (float) bands;
            int alpha = (int) (night * 30.0f * f * f);
            if (alpha <= 0) {
                continue;
            }
            int t = layer * thickness;
            int colour = (alpha << 24) | 0x020306;
            context.fill(0, t, width, t + thickness, colour);
            context.fill(0, height - t - thickness, width, height - t, colour);
            context.fill(t, t + thickness, t + thickness, height - t - thickness, colour);
            context.fill(width - t - thickness, t + thickness, width - t, height - t - thickness, colour);
        }
    }

    /** Five nested edge bands, so the darkening falls off instead of stopping. */
    private static void vignette(DrawContext context, int width, int height, float presence) {
        int strength = (int) (MathHelper.clamp(presence, 0.0f, 1.0f) * 118.0f) + 6;
        int thickness = 6;
        for (int layer = 0; layer < 5; layer++) {
            int alpha = (strength * (layer + 1) / 5) << 24;
            int top = layer * thickness;
            context.fill(0, top, width, top + thickness, alpha);
            context.fill(0, height - top - thickness, width, height - top, alpha);
            context.fill(top, 0, top + thickness, height, alpha);
            context.fill(width - top - thickness, 0, width - top, height, alpha);
        }
    }

    /** Thin horizontal lines that are only visible if you are already looking. */
    private static void staticNoise(DrawContext context, int width, int height, float presence) {
        Random random = new Random((long) (MathHelper.floor(presence * 1000.0f)) * 31L + 7L);
        int lines = 1 + (int) (presence * 5.0f);
        for (int i = 0; i < lines; i++) {
            int y = random.nextInt(Math.max(1, height));
            int h = 1 + random.nextInt(2);
            int alpha = ((int) (presence * 40.0f) + 6) << 24;
            context.fill(0, y, width, y + h, alpha);
        }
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
