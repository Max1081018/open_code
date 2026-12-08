package dev.thesmile.client;

import net.minecraft.util.math.MathHelper;

/**
 * The client is only ever told a number. Everything on screen is derived from
 * that number, and it decays on its own so the silence between packets is part
 * of the effect rather than a gap in it.
 */
public final class SmileClientState {
    private static float smoothed;
    private static float target;
    private static int glitchTicks;
    private static int glitchSeed = 3;
    private static boolean near;
    private static int stage;
    private static int flags;

    private SmileClientState() {
    }

    public static void update(float presence, int glitch, boolean isNear, int newStage, int newFlags) {
        stage = newStage;
        flags = newFlags;
        target = MathHelper.clamp(presence, 0.0f, 1.0f);
        if (glitch > glitchTicks + 1) {
            glitchSeed++;
        }
        glitchTicks = Math.max(glitchTicks, glitch);
        near = isNear;
    }

    public static void tick() {
        smoothed += (target - smoothed) * 0.08f;
        target *= 0.985f;
        if (glitchTicks > 0) {
            glitchTicks--;
        }
        if (smoothed < 0.005f) {
            smoothed = 0.0f;
        }
    }

    public static float presence() {
        return smoothed;
    }

    public static int glitchTicks() {
        return glitchTicks;
    }

    public static int glitchSeed() {
        return glitchSeed;
    }

    public static boolean isNear() {
        return near;
    }

    /** The horror stage, 1 to 8 (0 before the first report), as the server last reported it. */
    public static int stage() {
        return stage;
    }

    /** {@link dev.thesmile.net.PresencePayload} flags: underground, dark, who is near. */
    public static int flags() {
        return flags;
    }

    /** The server has the mod switched off: draw and play nothing of it. */
    public static boolean off() {
        return (flags & dev.thesmile.net.PresencePayload.OFF) != 0;
    }

    public static void reset() {
        stage = 0;
        flags = 0;
        smoothed = 0.0f;
        target = 0.0f;
        glitchTicks = 0;
        near = false;
    }
}
