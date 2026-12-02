package dev.thesmile.entity;

import dev.thesmile.TheSmile;
import net.minecraft.util.Identifier;

/**
 * The face is the only part of it that is ever clearly readable, and the face is
 * not stable.
 * <p>
 * The default is exactly what people describe when they try to explain it: two
 * dark red eyes and a wide white grin made of disconnected pixel strokes. The
 * eyes can turn white, they can shut, and the whole face can simply stop being
 * there.
 * <p>
 * These are real textures swapped at runtime on the normal Steve skin layout,
 * which is how the facial animation is done: the head never changes shape.
 */
public enum FaceState {
    /** Dark red eyes, white grin. The default. */
    RED("face_red"),
    /** Small white eyes, same grin. Rare, and worse. */
    WHITE("face_white"),
    /** Eyes become thin lines. The grin does not move. */
    BLINK("face_blink"),
    /** No eyes, no mouth. Nothing where the face should be. */
    BLANK("face_blank");

    private final Identifier texture;

    FaceState(String file) {
        this.texture = TheSmile.id("textures/entity/" + file + ".png");
    }

    public Identifier texture() {
        return this.texture;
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
