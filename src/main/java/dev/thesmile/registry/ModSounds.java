package dev.thesmile.registry;

import dev.thesmile.TheSmile;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

/**
 * All of the mod's audio. Every file is cut from a real recording released as
 * CC0 on Freesound (footsteps, breathing, a fox screaming at night, wind in a
 * stairwell...) by {@code tools/fetch_sounds.py}, which also writes SOUNDS.md
 * crediting each one. Nothing is synthesised and nothing is AI-made. There are
 * no voices at all. Most events have several variants so no single sound
 * becomes recognisable through repetition.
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
    public static final SoundEvent BLACK_SCRATCH = register("black_scratch");
    public static final SoundEvent BLACK_DRAG = register("black_drag");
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
    public static final SoundEvent OBJECT_MOVE = register("object_move");
    public static final SoundEvent IMPACT_FAR = register("impact_far");
    public static final SoundEvent DIG_FAR = register("dig_far");

    // ------------------------------------------------------------ shared
    public static final SoundEvent STING = register("sting");
    public static final SoundEvent HEARTBEAT = register("heartbeat");
    public static final SoundEvent PRESENCE = register("presence");
    public static final SoundEvent DAWN = register("dawn");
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
