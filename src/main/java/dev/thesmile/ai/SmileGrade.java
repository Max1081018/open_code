package dev.thesmile.ai;

import net.minecraft.util.math.MathHelper;

/**
 * The automatic grade.
 * <p>
 * One small, pure function of the world's time of day: how far you can see and
 * what colour the air is. It is deliberately never the same twice in a day.
 * Mornings are bright, warm and open. Noon is nearly clear. Evenings are warm
 * and then suddenly cool. Night is dark, blue and close, but never flat black,
 * so the world still has depth to it instead of becoming a black screen.
 * <p>
 * Kept free of client classes so the headless run can test the numbers.
 */
public final class SmileGrade {
    private SmileGrade() {
    }

    /** 1 at noon, -1 at midnight, 0 at sunrise and at sunset. */
    public static float sun(float timeOfDay) {
        return (float) Math.cos((timeOfDay - 6000.0) / 24000.0 * Math.PI * 2.0);
    }

    /** 1 in full day, 0 at night. */
    public static float day(float timeOfDay) {
        return MathHelper.clamp((sun(timeOfDay) + 0.15f) / 1.15f, 0.0f, 1.0f);
    }

    /** 1 in the warm band of a sunrise or a sunset. */
    public static float golden(float timeOfDay) {
        return MathHelper.clamp(1.0f - Math.abs(sun(timeOfDay) - 0.22f) * 3.4f, 0.0f, 1.0f);
    }

    public static boolean morning(float timeOfDay) {
        return timeOfDay < 12000.0f;
    }

    /** How far the fog lets you see. Night is close, morning is open. */
    public static float fogEnd(float timeOfDay) {
        float end = MathHelper.lerp(day(timeOfDay), 52.0f, 240.0f);
        if (morning(timeOfDay)) {
            end += golden(timeOfDay) * 70.0f;
        }
        return end;
    }

    public static float fogStart(float timeOfDay) {
        return fogEnd(timeOfDay) * 0.30f;
    }

    /** The colour of the air: {r, g, b}, each 0..1. */
    public static float[] fogColor(float timeOfDay) {
        float day = day(timeOfDay);
        float golden = golden(timeOfDay);
        float r = 0.020f + 0.330f * day;
        float g = 0.030f + 0.400f * day;
        float b = 0.085f + 0.360f * day;
        if (morning(timeOfDay)) {
            r += golden * 0.32f;
            g += golden * 0.16f;
            b -= golden * 0.030f;
        } else {
            r += golden * 0.46f;
            g += golden * 0.11f;
            b -= golden * 0.045f;
        }
        return new float[] {Math.max(0.0f, r), Math.max(0.0f, g), Math.max(0.0f, b)};
    }
}
