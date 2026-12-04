package dev.thesmile.entity;

import dev.thesmile.TheSmile;
import net.minecraft.util.Identifier;

/**
 * Black Smile's face. The head never changes shape; the face is a texture
 * swapped at runtime, with a separate emissive layer so the eyes and the grin
 * glow in the dark while the body stays a hole in the scenery.
 */
public enum FaceState {
    /** Glowing red eyes, wide white grin. The default, as in the reference. */
    RED("black_smile_red"),
    /** Small white eyes, same grin. Rare, and worse. */
    WHITE("black_smile_white"),
    /** Eyes become thin lines. The grin does not move. */
    BLINK("black_smile_blink"),
    /** No eyes, no mouth. Nothing where the face should be. */
    BLANK("black_smile_blank");

    private final Identifier texture;
    private final Identifier glow;

    FaceState(String file) {
        this.texture = TheSmile.id("textures/entity/" + file + ".png");
        this.glow = TheSmile.id("textures/entity/" + file + "_glow.png");
    }

    public Identifier texture() {
        return this.texture;
    }

    public Identifier glow() {
        return this.glow;
    }

    public byte id() {
        return (byte) this.ordinal();
    }

    public static FaceState byId(byte id) {
        FaceState[] values = values();
        return id >= 0 && id < values.length ? values[id] : RED;
    }

    public boolean showsFace() {
        return this != BLANK;
    }
}
