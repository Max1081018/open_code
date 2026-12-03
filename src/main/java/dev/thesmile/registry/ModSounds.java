package dev.thesmile.registry;

import dev.thesmile.TheSmile;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

/**
 * All of the mod's audio. Every sound here was synthesised for this mod, not
 * sampled from anywhere, and every one of them is quiet on purpose: the horror
 * comes from almost not hearing something.
 */
public final class ModSounds {
    /** Its footstep. Barely audible, and wrong. */
    public static final SoundEvent STEP = register("step");
    /** Slow, too regular breathing. */
    public static final SoundEvent BREATH = register("breath");
    /** Low distant rumble that could be anything. */
    public static final SoundEvent DISTANT = register("distant");
    /** A whisper where nobody is standing. */
    public static final SoundEvent WHISPER = register("whisper");
    /** The rare sting when it is right there. */
    public static final SoundEvent STING = register("sting");
    /** A low swell when it starts watching. */
    public static final SoundEvent OBSERVE_START = register("observe_start");
    /** The quiet click of it deciding to stop watching. */
    public static final SoundEvent OBSERVE_END = register("observe_end");
    /** Rising pressure when it starts hunting. */
    public static final SoundEvent HUNT = register("hunt");
    /** Downward sweep as it leaves. */
    public static final SoundEvent VANISH = register("vanish");
    /** Barely-there air tone when it is close. */
    public static final SoundEvent PRESENCE = register("presence");
    /** The sound a face makes when nothing is behind it. */
    public static final SoundEvent SILENCE = register("silence");
    /** White Smile, talking just under the edge of hearing. */
    public static final SoundEvent WHITE_WHISPER = register("white_whisper");
    /** A white step, which is almost the same sound as a black one. */
    public static final SoundEvent WHITE_STEP = register("white_step");
    /** White Smile leaving, which does not sound like the black one leaving. */
    public static final SoundEvent WHITE_VANISH = register("white_vanish");
    /** The room tone at an altar. Low, regular, wrong. */
    public static final SoundEvent RITUAL_HUM = register("ritual_hum");
    /** Black Smile trying to warn somebody who cannot understand it. */
    public static final SoundEvent BLACK_WARN = register("black_warn");
    /** A bell, under the ground, that nobody rang. */
    public static final SoundEvent BELL_TONE = register("bell_tone");
    /** Your own heartbeat, a little too fast for the situation. */
    public static final SoundEvent HEARTBEAT = register("heartbeat");
    /** The altar waking up when a ritual really begins. */
    public static final SoundEvent RITUAL_START = register("ritual_start");
    /** The moment White Smile is called out of the second altar. */
    public static final SoundEvent WHITE_SUMMON = register("white_summon");
    /** Morning arriving: warm, open, as if nothing had happened. */
    public static final SoundEvent DAWN = register("dawn");
    /** The light going: low, cold, and closer than the horizon. */
    public static final SoundEvent NIGHTFALL = register("nightfall");
    /** A page turning in a book that should have been closed. */
    public static final SoundEvent BOOK_OPEN = register("book_open");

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
