package dev.hollowing.client;

import dev.hollowing.HollowingConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;

/**
 * Screen effects: a creeping vignette that closes in as dread rises, a heartbeat
 * pulse, and a short burst of static when it touches you.
 */
public final class DreadHud {
    private static final int BANDS = 16;
    private static final Random RANDOM = Random.create();

    private DreadHud() {
    }

    public static void render(DrawContext context, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.options.hudHidden || client.world == null) {
            return;
        }

        float dread = DreadClientState.dread();
        int width = context.getScaledWindowWidth();
        int height = context.getScaledWindowHeight();

        if (HollowingConfig.INSTANCE.enableVignette && dread > 6.0f) {
            float intensity = MathHelper.clamp((dread - 6.0f) / 94.0f, 0.0f, 1.0f);
            float pulse = 0.82f + 0.18f * MathHelper.sin(client.player.age * 0.09f);
            if (dread > 55.0f) {
                float heartbeatPulse = MathHelper.clamp((dread - 55.0f) / 45.0f, 0.0f, 1.0f);
                pulse *= 0.88f + 0.24f * heartbeatPulse * MathHelper.sin(client.player.age * 0.35f);
            }

            int bandHeight = Math.max(4, height / 24);
            for (int i = 0; i < BANDS; i++) {
                float falloff = 1.0f - (i / (float) BANDS);
                int alpha = (int) (intensity * falloff * falloff * 165.0f * pulse);
                if (alpha <= 0) {
                    continue;
                }
                int color = (MathHelper.clamp(alpha, 0, 255) << 24) | 0x06060B;
                int offset = i * bandHeight;
                context.fill(0, offset, width, offset + bandHeight, color);
                context.fill(0, height - offset - bandHeight, width, height - offset, color);
            }

            // Side walls of the tunnel, so the edges close in too.
            int sideWidth = Math.max(6, width / 26);
            for (int i = 0; i < BANDS; i++) {
                float falloff = 1.0f - (i / (float) BANDS);
                int alpha = (int) (intensity * falloff * 110.0f * pulse);
                if (alpha <= 0) {
                    continue;
                }
                int color = (MathHelper.clamp(alpha, 0, 255) << 24) | 0x06060B;
                int offset = i * sideWidth;
                context.fill(offset, 0, offset + sideWidth, height, color);
                context.fill(width - offset - sideWidth, 0, width - offset, height, color);
            }
        }

        if (DreadClientState.flashing()) {
            context.fill(0, 0, width, height, 0x9A2A0A0A);
            for (int i = 0; i < 200; i++) {
                int x = RANDOM.nextInt(width);
                int y = RANDOM.nextInt(height);
                int shade = 20 + RANDOM.nextInt(80);
                context.fill(x, y, x + 2 + RANDOM.nextInt(4), y + 1, (200 << 24) | (shade << 16) | (shade << 8) | shade);
            }
        }
    }
}
