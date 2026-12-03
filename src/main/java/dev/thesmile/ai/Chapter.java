package dev.thesmile.ai;

/**
 * The story, as a small ordered list of things the player has already been
 * through. Every chapter can be reached without the previous one being finished
 * on a particular world day, but no chapter can be skipped.
 */
public enum Chapter {
    /** Nothing has happened yet. The book is still lying in the grass. */
    BEGINNING,
    /** The book has been read and the ritual's materials are being gathered. */
    RITUAL,
    /** The two were one thing, and then they were not. */
    FIRST_SUMMONING,
    /** White Smile is incomplete and asking the player for help. */
    WHITE_HELP,
    /** The village. Some of them are carrying what it needs. */
    VILLAGE,
    /** The bell, and what is buried underneath it. */
    BELL,
    /** The map has a place on it, and the player is going there. */
    CAVE,
    /** The second ritual, and what it really completes. */
    SECOND_SUMMONING,
    /** White Smile is whole, and no longer what the player thought. */
    BETRAYAL,
    /** A decision, and an ending. */
    FINAL;

    public byte id() {
        return (byte) this.ordinal();
    }

    public static Chapter byId(byte id) {
        Chapter[] values = values();
        return id >= 0 && id < values.length ? values[id] : BEGINNING;
    }

    public boolean atLeast(Chapter other) {
        return this.ordinal() >= other.ordinal();
    }
}
