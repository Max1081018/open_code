package dev.thesmile.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.thesmile.ai.SmileGrade;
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

    private SmileAtmosphere() {
    }

    public static void init() {
        WorldRenderEvents.START.register(context -> {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.world == null) {
                return;
            }
            apply(client, (float) (client.world.getTimeOfDay() % 24000L));
        });
    }

    /** Grades the fog for one time of day, and plays the two turning points. */
    public static void apply(MinecraftClient client, float timeOfDay) {
        RenderSystem.setShaderFogStart(SmileGrade.fogStart(timeOfDay));
        RenderSystem.setShaderFogEnd(SmileGrade.fogEnd(timeOfDay));
        float[] colour = SmileGrade.fogColor(timeOfDay);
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
    }
}
