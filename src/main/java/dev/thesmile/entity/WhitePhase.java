package dev.thesmile.entity;

import dev.thesmile.TheSmile;
import net.minecraft.util.Identifier;

/**
 * How far White Smile has come back into the world.
 * <p>
 * The ids are stored in saves, so a new phase is appended rather than inserted:
 * TURNING sits between COMPLETE and HOSTILE in the story, which {@link #stage()}
 * expresses, but has the id 3.
 */
public enum WhitePhase {
    /** Incomplete: a solid white head on a translucent, fading body. */
    SPECTRAL("white_smile_spectral", 0),
    /** Whole, and friendly about it. */
    COMPLETE("white_smile_complete", 1),
    /** It has stopped asking. Taller, thinner, the smile too wide. */
    HOSTILE("white_smile_hostile", 3),
    /** Still friendly. The face no longer quite agrees with the voice. */
    TURNING("white_smile_turning", 2);

    private final Identifier texture;
    private final Identifier glow;
    private final int stage;

    WhitePhase(String file, int stage) {
        this.texture = TheSmile.id("textures/entity/" + file + ".png");
        this.glow = TheSmile.id("textures/entity/" + file + "_glow.png");
        this.stage = stage;
    }

    public Identifier texture() {
        return this.texture;
    }

    public Identifier glow() {
        return this.glow;
    }

    /** Position in the story: 0 spectral, 1 complete, 2 turning, 3 hostile. */
    public int stage() {
        return this.stage;
    }

    public byte id() {
        return (byte) this.ordinal();
    }

    public static WhitePhase byId(byte id) {
        WhitePhase[] values = values();
        return id >= 0 && id < values.length ? values[id] : SPECTRAL;
    }
}
