package dev.thesmile.entity;

/**
 * A short, authored body animation that the server asks a body to perform.
 * <p>
 * The server only says which gesture and when it started; the client poses the
 * model from that, blending in and out, so a gesture is always a deliberate act
 * and never a twitch caused by a state flicker. Durations are in ticks.
 */
public enum Gesture {
    NONE(0),
    /** Slowly tilts the head to one side while staring. Both entities. */
    HEAD_TILT(70),
    /** Black: shakes its head, slowly, twice. "No." */
    SHAKE_HEAD(50),
    /** Black: one flat palm raised toward the player. "Stop." */
    PALM_STOP(60),
    /** Black: points, long arm, at something away from the player. */
    POINT(70),
    /** Black: turns its head to look behind the player, then back. "Behind you." */
    LOOK_BEHIND(60),
    /** White: one hand beckoning, slow, friendly. */
    BECKON(70),
    /** White: both hands held together in front of its chest. */
    PLEAD(80),
    /** White: a small wave. The friendliest thing it ever does. */
    WAVE(40),
    /** White, later: the head rolls over to one side much further than a neck allows. */
    HEAD_SNAP(50),
    /** A lunge with both arms. */
    REACH(16),
    /** Recoils from a hit. */
    FLINCH(12),
    /** Coming into existence: the body assembles itself. */
    APPEAR(18),
    /** Leaving: the body comes apart. The entity is removed when it ends. */
    VANISH(14),
    /** The vessel's two heads pull apart. Driven by its own progress value. */
    STRAIN(200);

    private final int duration;

    Gesture(int duration) {
        this.duration = duration;
    }

    public int duration() {
        return this.duration;
    }

    public byte id() {
        return (byte) this.ordinal();
    }

    public static Gesture byId(byte id) {
        Gesture[] values = values();
        return id >= 0 && id < values.length ? values[id] : NONE;
    }
}
