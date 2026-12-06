package dev.thesmile.client;

import dev.thesmile.SmileConfig;
import dev.thesmile.registry.ModSounds;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundCategory;

/**
 * The turn of the day: a wolf howling far off when night starts, once the
 * haunting has begun. Red night colours are in {@link SmileSky}.
 */
public final class SmileAtmosphere {
    private static float lastTime = -1.0f;

    private SmileAtmosphere() {
    }

    /** Once per client tick. */
    public static void tick(MinecraftClient client) {
        SmileSky.tick(client);
        if (client.world == null || client.player == null) {
            lastTime = -1.0f;
            return;
        }
        float timeOfDay = (float) (client.world.getTimeOfDay() % 24000L);
        boolean nightfall = lastTime >= 0.0f && lastTime < 13000.0f && timeOfDay >= 13000.0f
                && timeOfDay < 13400.0f;
        if (nightfall && SmileClientState.stage() >= 1 && client.world.getDimension().hasSkyLight()) {
            double angle = client.world.random.nextDouble() * Math.PI * 2.0;
            client.getSoundManager().play(new PositionedSoundInstance(ModSounds.NIGHTFALL,
                    SoundCategory.AMBIENT, 0.8f * SmileConfig.INSTANCE.volume,
                    0.9f + client.world.random.nextFloat() * 0.15f, client.world.random,
                    client.player.getX() + Math.cos(angle) * 40.0, client.player.getY() + 6.0,
                    client.player.getZ() + Math.sin(angle) * 40.0));
        }
        lastTime = timeOfDay;
    }

    /** Forget the last tick, so a new world does not fire a stale nightfall. */
    public static void reset() {
        lastTime = -1.0f;
        SmileSky.reset();
    }
}
