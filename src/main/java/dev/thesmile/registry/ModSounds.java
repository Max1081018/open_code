package dev.thesmile.registry;

import dev.thesmile.TheSmile;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

/**
 * All of the mod's audio. The mod ships no sound files: every event in
 * {@code sounds.json} plays Minecraft's own sounds (cave noises, the warden's
 * heartbeat, the sculk shrieker, an enderman teleporting...) with its own pitch
 * and volume, so everything sounds like it belongs in the game. SOUNDS.md lists
 * what each event uses.
 */
public final class ModSounds {
    // ---------------------------------------------------------- ambience
    public static final SoundEvent AMB_WIND = register("amb_wind");
    public static final SoundEvent AMB_CAVE = register("amb_cave");
    public static final SoundEvent AMB_DRONE = register("amb_drone");
    public static final SoundEvent AMB_DISTANT = register("amb_distant");
    public static final SoundEvent AMB_DISTORTION = register("amb_distortion");

    // ------------------------------------------------------- black smile
    public static final SoundEvent BLACK_STEP = register("black_step");
    public static final SoundEvent BLACK_BREATH = register("black_breath");
    public static final SoundEvent BLACK_WARN = register("black_warn");
    public static final SoundEvent BLACK_APPEAR = register("black_appear");
    public static final SoundEvent BLACK_VANISH = register("black_vanish");
    public static final SoundEvent BLACK_KNOCK = register("black_knock");

    // ------------------------------------------------------- white smile
    public static final SoundEvent WHITE_STEP = register("white_step");
    public static final SoundEvent WHITE_BREATH = register("white_breath");
    public static final SoundEvent WHITE_APPEAR = register("white_appear");
    public static final SoundEvent WHITE_VANISH = register("white_vanish");
    public static final SoundEvent WHITE_SHRIEK = register("white_shriek");
    public static final SoundEvent WHITE_CLOSE = register("white_close");

    // ------------------------------------------------------------- world
    public static final SoundEvent DOOR_CREAK = register("door_creak");
    public static final SoundEvent DIG_FAR = register("dig_far");

    // ------------------------------------------------------------ shared
    public static final SoundEvent STING = register("sting");
    public static final SoundEvent HEARTBEAT = register("heartbeat");
    public static final SoundEvent PRESENCE = register("presence");
    public static final SoundEvent NIGHTFALL = register("nightfall");

    private ModSounds() {
    }

    private static SoundEvent register(String path) {
        Identifier identifier = TheSmile.id(path);
        return Registry.register(Registries.SOUND_EVENT, identifier, SoundEvent.of(identifier));
    }

    public static void init() {
        // Static initialisers do all of the registration.
    }
}
