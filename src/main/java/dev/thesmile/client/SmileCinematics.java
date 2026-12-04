package dev.thesmile.client;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.MathHelper;

import java.util.Random;

/**
 * Short full-screen moments the server asks for: a fade to black at an ending,
 * a flash when something lunges, a slow pulse during a ritual, a burst of
 * static at the betrayal. One at a time; a new one replaces the old.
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
        switch (kind) {
            case "fade" -> {
                float a = t < 0.25f ? t / 0.25f : t > 0.7f ? (1.0f - t) / 0.3f : 1.0f;
                context.fill(0, 0, width, height, argb(a * strength, 0, 0, 0));
            }
            case "flash" -> {
                float a = (1.0f - t) * (1.0f - t);
                context.fill(0, 0, width, height, argb(a * strength * 0.85f, 40, 0, 0));
            }
            case "pulse" -> {
                float a = 0.5f - 0.5f * MathHelper.cos(t * MathHelper.TAU * 3.0f);
                int band = (int) (Math.min(width, height) * 0.18f);
                for (int i = 0; i < 6; i++) {
                    int inset = band * i / 6;
                    int color = argb(a * strength * 0.12f, 30, 0, 10);
                    context.fill(0, inset, width, inset + band / 6, color);
                    context.fill(0, height - inset - band / 6, width, height - inset, color);
                }
            }
            case "static" -> {
                Random random = new Random(left * 31L + 7L);
                int lines = 20 + (int) (strength * 60.0f);
                float a = (1.0f - t) * strength;
                for (int i = 0; i < lines; i++) {
                    int y = random.nextInt(Math.max(1, height));
                    int h = 1 + random.nextInt(3);
                    int grey = 140 + random.nextInt(115);
                    context.fill(0, y, width, y + h, argb(a * (0.15f + random.nextFloat() * 0.35f), grey, grey, grey));
                }
            }
            default -> {
            }
        }
    }

    private static int argb(float alpha, int r, int g, int b) {
        int a = MathHelper.clamp((int) (alpha * 255.0f), 0, 255);
        return a << 24 | r << 16 | g << 8 | b;
    }
}
