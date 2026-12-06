package dev.thesmile.client;

import dev.thesmile.ai.SmileGrade;
import dev.thesmile.net.PresencePayload;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/**
 * Red nights, done the way the game colours its own sky: the mixins on
 * {@code BackgroundRenderer} (fog and the horizon) and {@code ClientWorld} (sky
 * and clouds) pass Minecraft's colours through {@link #tint}. No post shader,
 * so it looks the same on a phone as on a PC.
 */
public final class SmileSky {
    /** The colour the air sinks towards: dark, not bright red. */
    private static final float R = 0.30f;
    private static final float G = 0.025f;
    private static final float B = 0.03f;

    private static float redness;
    /** Set by the mixins the first time they run, so the tests can see they were applied. */
    public static boolean fogHooked;
    public static boolean skyHooked;

    private SmileSky() {
    }

    /** Once per client tick: eases towards red as a red night falls, and back at dawn. */
    public static void tick(MinecraftClient client) {
        float target = 0.0f;
        if (client.world != null && client.world.getRegistryKey() == World.OVERWORLD
                && (SmileClientState.flags() & PresencePayload.RED_NIGHT) != 0) {
            float time = (float) (client.world.getTimeOfDay() % 24000L);
            target = 0.85f * (1.0f - SmileGrade.shaderDay(time));
        }
        redness += (target - redness) * 0.02f;
        if (redness < 0.001f && target == 0.0f) {
            redness = 0.0f;
        }
    }

    /** 0 on an ordinary night, up to about 0.85 at the middle of a red one. */
    public static float redness() {
        return redness;
    }

    public static float[] tint(float r, float g, float b, float amount) {
        // Keep the brightness the game chose, move the hue: night stays night.
        float brightness = Math.max(r, Math.max(g, b));
        float lift = 0.6f + MathHelper.clamp(brightness * 2.0f, 0.0f, 1.0f);
        return new float[]{
                MathHelper.lerp(amount, r, R * lift),
                MathHelper.lerp(amount, g, G * lift),
                MathHelper.lerp(amount, b, B * lift)};
    }

    public static Vec3d tint(Vec3d colour, float amount) {
        float[] c = tint((float) colour.x, (float) colour.y, (float) colour.z, amount);
        return new Vec3d(c[0], c[1], c[2]);
    }

    public static void reset() {
        redness = 0.0f;
    }

    /** For the tests: force a red night's full colour on or off. */
    public static void force(float amount) {
        redness = amount;
    }
}
