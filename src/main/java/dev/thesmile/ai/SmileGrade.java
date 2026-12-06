package dev.thesmile.ai;

import net.minecraft.util.math.MathHelper;

/**
 * The numbers behind the night filter: how much it is night, how much dread
 * the picture should carry, and how red. Kept free of client classes so the
 * headless run can test them.
 */
public final class SmileGrade {
    private SmileGrade() {
    }

    /** 1 at noon, -1 at midnight, 0 at sunrise and at sunset. */
    public static float sun(float timeOfDay) {
        return (float) Math.cos((timeOfDay - 6000.0) / 24000.0 * Math.PI * 2.0);
    }

    /** 1 in full day (soon after sunrise), 0 in full night (a while after sunset). */
    public static float shaderDay(float timeOfDay) {
        float t = MathHelper.clamp((sun(timeOfDay) + 0.22f) / 0.40f, 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    /**
     * How much dread the picture should carry: from how strongly it is felt,
     * how far the story has gone, and whether one of them is close.
     */
    public static float dread(float presence, int stage, boolean near) {
        float d = presence * 0.75f + Math.max(0, stage - 3) * 0.02f + (near ? 0.15f : 0.0f);
        return MathHelper.clamp(d, 0.0f, 0.85f);
    }

    /** How far towards blood red: a red night (worse in the dark), or a lunge. */
    public static float blood(boolean redNight, float night, String cinematic) {
        float b = 0.0f;
        if (redNight) {
            b = Math.max(b, 0.20f + 0.35f * night);
        }
        if ("flash".equals(cinematic) || "blood".equals(cinematic)) {
            b = Math.max(b, 0.90f);
        }
        return MathHelper.clamp(b, 0.0f, 1.0f);
    }
}
