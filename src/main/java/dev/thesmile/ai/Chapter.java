package dev.thesmile.ai;

/**
 * The story, as an ordered list of things the player has been through. A chapter
 * is entered by doing the thing that ends the previous one; none can be skipped.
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
    /** The village. Two of them are carrying what it needs. */
    VILLAGE,
    /** The bell, and what is buried underneath it. */
    BELL,
    /** The map has a place on it, and the player is going there. */
    CAVE,
    /** The second ritual. White Smile is whole. */
    SECOND_SUMMONING,
    /** It is still friendly. It is also wrong. */
    BETRAYAL,
    /** It has stopped pretending. Black Smile is trying to finish what it started. */
    TRUTH,
    /** It is over, one way or another. */
    FINAL;

    public byte id() {
        return (byte) this.ordinal();
    }

    public static Chapter byId(int id) {
        Chapter[] values = values();
        return id >= 0 && id < values.length ? values[id] : BEGINNING;
    }

    public boolean atLeast(Chapter other) {
        return this.ordinal() >= other.ordinal();
    }

    public boolean before(Chapter other) {
        return this.ordinal() < other.ordinal();
    }
}
