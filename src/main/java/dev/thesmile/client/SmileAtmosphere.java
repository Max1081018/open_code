package dev.thesmile.client;

import dev.thesmile.Safe;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.thesmile.ai.SmileGrade;
import dev.thesmile.net.PresencePayload;
import dev.thesmile.registry.ModSounds;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;

/**
 * The automatic shader.
 * <p>
 * Every frame, before the world is drawn, the fog is graded from the time of
 * day: bright, warm and open in the morning, close and cool at night, and
 * sudden at both turning points. No texture or settings are needed to see it and
 * it switches itself on when the mod is installed. It is slight enough that the
 * world still reads, which is the point - it is weather, not a filter.
 */
public final class SmileAtmosphere {
    private static float lastTime = -1.0f;
    private static float red;

    private SmileAtmosphere() {
    }

    public static void init() {
        WorldRenderEvents.START.register(context -> {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.world == null) {
                return;
            }
            Safe.run("fog grade", () -> apply(client, (float) (client.world.getTimeOfDay() % 24000L)));
        });
    }

    /** Grades the fog for one time of day, and plays the two turning points. */
    public static void apply(MinecraftClient client, float timeOfDay) {
        RenderSystem.setShaderFogStart(SmileGrade.fogStart(timeOfDay));
        RenderSystem.setShaderFogEnd(SmileGrade.fogEnd(timeOfDay));
        float[] colour = SmileGrade.fogColor(timeOfDay);
        // Rituals and red nights stain the air.
        int flags = SmileClientState.flags();
        float stain = (flags & PresencePayload.RITUAL) != 0 ? 0.55f
                : (flags & PresencePayload.RED_NIGHT) != 0 ? 0.35f * (1.0f - SmileGrade.shaderDay(timeOfDay)) : 0.0f;
        red += (stain - red) * 0.02f;
        if (red > 0.001f) {
            colour = new float[]{
                    colour[0] + (0.32f - colour[0]) * red,
                    colour[1] + (0.01f - colour[1]) * red,
                    colour[2] + (0.03f - colour[2]) * red};
            RenderSystem.setShaderFogEnd(SmileGrade.fogEnd(timeOfDay) * (1.0f - 0.45f * red));
            RenderSystem.setShaderFogStart(SmileGrade.fogStart(timeOfDay) * (1.0f - 0.6f * red));
        }
        RenderSystem.setShaderFogColor(colour[0], colour[1], colour[2]);

        if (lastTime >= 0.0f && client.player != null) {
            boolean dawn = lastTime > 23300.0f && timeOfDay < 300.0f;
            boolean nightfall = lastTime < 13000.0f && timeOfDay >= 13000.0f
                    && timeOfDay < 13400.0f;
            if (dawn) {
                client.getSoundManager().play(
                        PositionedSoundInstance.master(ModSounds.DAWN, 1.0f));
            } else if (nightfall) {
                client.getSoundManager().play(
                        PositionedSoundInstance.master(ModSounds.NIGHTFALL, 1.0f));
            }
        }
        lastTime = timeOfDay;
    }

    /** Forget the last frame, so a new world does not fire a stale transition. */
    public static void reset() {
        lastTime = -1.0f;
        red = 0.0f;
    }
}
