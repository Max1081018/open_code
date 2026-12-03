package dev.thesmile.entity;

import dev.thesmile.TheSmile;
import net.minecraft.util.Identifier;

/**
 * A white head that is physically there, and a body that mostly is not.
 * <p>
 * The spectral texture keeps the body at a low alpha and the face fully opaque:
 * the head is the only solid part, which is exactly how it first appears. Once
 * it is complete the texture is opaque, and once it stops pretending it is both
 * opaque and no longer patient.
 */
public enum WhitePhase {
    /** Incomplete. A real head on a body that is mostly not there. */
    SPECTRAL("face_white_spectral"),
    /** Whole, and quiet about it. */
    COMPLETE("face_white_body"),
    /** It has stopped asking. */
    HOSTILE("face_white_hostile");

    private final Identifier texture;

    WhitePhase(String file) {
        this.texture = TheSmile.id("textures/entity/" + file + ".png");
    }

    public Identifier texture() {
        return this.texture;
    }

    public byte id() {
        return (byte) this.ordinal();
    }

    public static WhitePhase byId(byte id) {
        WhitePhase[] values = values();
        return id >= 0 && id < values.length ? values[id] : SPECTRAL;
    }
}
