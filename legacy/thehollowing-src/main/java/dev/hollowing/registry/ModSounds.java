package dev.hollowing.registry;

import dev.hollowing.TheHollowing;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

public final class ModSounds {
    public static final SoundEvent WHISPER_1 = register("whisper1");
    public static final SoundEvent WHISPER_2 = register("whisper2");
    public static final SoundEvent WHISPER_3 = register("whisper3");
    public static final SoundEvent HEARTBEAT = register("heartbeat");
    public static final SoundEvent STING = register("sting");
    public static final SoundEvent AMBIENCE = register("ambience");
    public static final SoundEvent PRESENCE = register("presence");
    public static final SoundEvent FREEZE = register("freeze");
    public static final SoundEvent STEP = register("step");
    public static final SoundEvent CANDLE_SNuff = register("candle_snuff");

    private ModSounds() {
    }

    private static SoundEvent register(String path) {
        Identifier identifier = TheHollowing.id(path);
        return Registry.register(Registries.SOUND_EVENT, identifier, SoundEvent.of(identifier));
    }

    public static void init() {
        // Loading the class registers everything.
    }
}
