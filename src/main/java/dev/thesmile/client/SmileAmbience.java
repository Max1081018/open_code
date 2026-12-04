package dev.thesmile.client;

import dev.thesmile.SmileConfig;
import dev.thesmile.net.PresencePayload;
import dev.thesmile.registry.ModSounds;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;

/**
 * The bed of sound under everything, played only on this client.
 * <p>
 * Nothing here is an event: the server plays every footstep, whisper and sting
 * at a real position. This is the room tone, chosen from where the player is
 * (underground, in the dark) and how far the story has gone, and it gets
 * denser and lower as the horror stage climbs. It is placed around the player,
 * never on top of them, so it has a direction.
 */
public final class SmileAmbience {
    private static final Random RANDOM = Random.create();
    private static int cooldown = 200;

    private SmileAmbience() {
    }

    public static void tick(MinecraftClient client) {
        if (client.player == null || client.world == null || client.isPaused()) {
            return;
        }
        if (--cooldown > 0) {
            return;
        }
        int stage = SmileClientState.stage();
        int flags = SmileClientState.flags();
        boolean underground = (flags & PresencePayload.UNDERGROUND) != 0;
        boolean dark = (flags & PresencePayload.DARK) != 0;
        // Between ~50 and ~20 seconds, sooner as the stage rises.
        cooldown = 1000 - stage * 80 + RANDOM.nextInt(400);
        if (stage < 1 || (flags & PresencePayload.RITUAL) != 0) {
            return;
        }
        SoundEvent sound;
        if (underground) {
            sound = dark && stage >= 3 && RANDOM.nextInt(3) == 0 ? ModSounds.AMB_DRONE : ModSounds.AMB_CAVE;
        } else if (dark && stage >= 4 && RANDOM.nextInt(4) == 0) {
            sound = ModSounds.AMB_DISTORTION;
        } else {
            sound = RANDOM.nextInt(3) == 0 ? ModSounds.AMB_DRONE : ModSounds.AMB_WIND;
        }
        double angle = RANDOM.nextDouble() * Math.PI * 2.0;
        double distance = 6.0 + RANDOM.nextDouble() * 10.0;
        float volume = MathHelper.clamp(0.25f + stage * 0.05f, 0.0f, 0.7f) * SmileConfig.INSTANCE.volume;
        client.getSoundManager().play(new PositionedSoundInstance(sound, SoundCategory.AMBIENT, volume,
                0.85f + RANDOM.nextFloat() * 0.2f, RANDOM,
                client.player.getX() + Math.cos(angle) * distance,
                client.player.getEyeY() + (RANDOM.nextDouble() - 0.5) * 4.0,
                client.player.getZ() + Math.sin(angle) * distance));
    }

    public static void reset() {
        cooldown = 200;
    }
}
