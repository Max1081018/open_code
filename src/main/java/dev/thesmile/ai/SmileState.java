package dev.thesmile.ai;

/**
 * The seven things it knows how to do. Escalation is not a state of its own: it
 * is the pressure that eventually unlocks HUNTING and makes every other state
 * bolder. Retiring to RETREAT is what keeps it from feeling like a mob on a timer.
 */
public enum SmileState {
    /** Watching from a distance, motionless when looked at. */
    OBSERVE("observing"),
    /** Following at a believable distance, using cover. */
    STALK("stalking"),
    /** Sounds and impressions, no reliable body to see. */
    DECEIVE("somewhere nearby"),
    /** Small changes in the world: a door, a gate, a lamp. */
    INTERFERE("interfering"),
    /** Coming for you. Only when the pressure is high enough. */
    HUNT("hunting"),
    /** Gone for now. Not killed. Gone. */
    RETREAT("gone"),
    /** After the second ritual: it is trying to warn you, and failing. */
    WARN("trying to tell you something");

    private final String hint;

    SmileState(String hint) {
        this.hint = hint;
    }

    /** What the client is allowed to know about the state. Never exact. */
    public String hint() {
        return this.hint;
    }

    public byte id() {
        return (byte) this.ordinal();
    }

    public static SmileState byId(byte id) {
        SmileState[] values = values();
        return id >= 0 && id < values.length ? values[id] : OBSERVE;
    }

    public boolean isAggressive() {
        return this == HUNT;
    }
}
