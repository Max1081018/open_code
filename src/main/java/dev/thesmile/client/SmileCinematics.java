package dev.thesmile.client;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.MathHelper;

/**
 * Short full-screen moments the server asks for. There is one: a dark red
 * blink when something lunges.
 */
public final class SmileCinematics {
    private static String kind = "";
    private static int total;
    private static int left;
    private static float strength;

    private SmileCinematics() {
    }

    public static void start(String newKind, int ticks, float newStrength) {
        kind = newKind;
        total = Math.max(1, ticks);
        left = total;
        strength = MathHelper.clamp(newStrength, 0.0f, 1.0f);
    }

    public static void tick() {
        if (left > 0) {
            left--;
        }
    }

    public static boolean active() {
        return left > 0;
    }

    public static String kind() {
        return left > 0 ? kind : "";
    }

    public static void reset() {
        left = 0;
    }

    public static void render(DrawContext context, int width, int height, float tickDelta) {
        if (left <= 0) {
            return;
        }
        float t = 1.0f - (left - tickDelta) / total; // 0 → 1
        t = MathHelper.clamp(t, 0.0f, 1.0f);
        if ("flash".equals(kind)) {
            // A dark red blink when something lunges, gone in a few frames.
            float a = (1.0f - t) * (1.0f - t);
            context.fill(0, 0, width, height, argb(a * strength * 0.85f, 40, 0, 0));
        }
    }

    private static int argb(float alpha, int r, int g, int b) {
        int a = MathHelper.clamp((int) (alpha * 255.0f), 0, 255);
        return a << 24 | r << 16 | g << 8 | b;
    }
}
