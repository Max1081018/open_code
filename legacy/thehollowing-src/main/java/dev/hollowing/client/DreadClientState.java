package dev.hollowing.client;

import dev.hollowing.HollowingConfig;
import dev.hollowing.net.DreadPayload;
import dev.hollowing.registry.ModSounds;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.MathHelper;

/**
 * Client side view of the dread meter. The server is the source of truth; this only
 * keeps the last value it sent and turns it into sound and screen effects.
 */
public final class DreadClientState {
    private static float dread;
    private static int flashTicks;

    private static int heartbeatTimer;
    private static int whisperTimer = 400;
    private static int ambienceTimer = 200;

    private DreadClientState() {
    }

    public static float dread() {
        return dread;
    }

    public static boolean flashing() {
        return flashTicks > 0;
    }

    public static void accept(DreadPayload payload) {
        dread = MathHelper.clamp(payload.dread(), 0.0f, 100.0f);
        if (payload.flash()) {
            flashTicks = 16;
        }
    }

    public static void tick(MinecraftClient client) {
        if (flashTicks > 0) {
            flashTicks--;
        }

        if (client.player == null || client.world == null || client.isPaused()) {
            return;
        }

        // Heartbeat, faster the deeper you are.
        if (dread > 50.0f) {
            heartbeatTimer--;
            if (heartbeatTimer <= 0) {
                play(client, ModSounds.HEARTBEAT, 0.55f + (dread - 50.0f) / 100.0f);
                heartbeatTimer = MathHelper.clamp((int) (78.0f - dread * 0.55f), 16, 70);
            }
        } else {
            heartbeatTimer = 0;
        }

        if (!HollowingConfig.INSTANCE.enableWhispers) {
            return;
        }

        // Whispers creep in before you can see it.
        if (dread > 24.0f) {
            whisperTimer--;
            if (whisperTimer <= 0) {
                play(client, client.world.random.nextBoolean() ? ModSounds.WHISPER_2 : ModSounds.WHISPER_3,
                        0.35f + dread / 250.0f);
                whisperTimer = MathHelper.clamp((int) (1500.0f - dread * 11.0f), 180, 1400);
            }
        } else {
            whisperTimer = 500;
        }

        // Low ambience bed, re-primed every so often.
        ambienceTimer--;
        if (ambienceTimer <= 0) {
            if (dread > 8.0f) {
                play(client, ModSounds.AMBIENCE, HollowingConfig.INSTANCE.ambienceVolume);
            }
            ambienceTimer = 1400;
        }
    }

    private static void play(MinecraftClient client, SoundEvent event, float volume) {
        client.getSoundManager().play(PositionedSoundInstance.master(event, MathHelper.clamp(volume, 0.05f, 1.4f)));
    }
}
