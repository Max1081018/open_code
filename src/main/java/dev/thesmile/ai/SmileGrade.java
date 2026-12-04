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
        float end = MathHelper.lerp(shaderDay(timeOfDay), 52.0f, 240.0f);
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

    // ------------------------------------------------------------ the shader

    /**
     * Daylight for the colour grade: fully day soon after sunrise (mornings are
     * meant to be sunny), fully night a while after sunset.
     */
    public static float shaderDay(float timeOfDay) {
        float t = MathHelper.clamp((sun(timeOfDay) + 0.22f) / 0.40f, 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    /**
     * How much dread the picture should carry: from how strongly it is felt,
     * how far the story has gone, and whether one of them is close.
     */
    public static float dread(float presence, int stage, boolean near) {
        float d = presence * 0.75f + Math.max(0, stage - 3) * 0.035f + (near ? 0.18f : 0.0f);
        return MathHelper.clamp(d, 0.0f, 0.85f);
    }

    /** How far towards blood red: a ritual, a red night (worse in the dark), or a lunge. */
    public static float blood(boolean ritual, boolean redNight, float night, String cinematic) {
        float b = 0.0f;
        if (redNight) {
            b = Math.max(b, 0.25f + 0.40f * night);
        }
        if (ritual) {
            b = Math.max(b, 0.70f);
        }
        if ("flash".equals(cinematic) || "blood".equals(cinematic)) {
            b = Math.max(b, 0.90f);
        }
        return MathHelper.clamp(b, 0.0f, 1.0f);
    }
}
