package dev.thesmile.dialogue;

import dev.thesmile.ai.Chapter;

/** Which White Smile the player is talking to. Its voice changes with its body. */
public enum Era {
    /** Before it exists. Nothing answers. */
    NONE,
    /** Incomplete, polite, helpless. */
    SPECTRAL,
    /** Whole, warm, grateful, slightly too close. */
    WHOLE,
    /** Still warm. The words and the face stop agreeing. */
    TURNING,
    /** It has stopped pretending. */
    TRUTH;

    public static Era of(Chapter chapter, boolean betrayal) {
        return switch (chapter) {
            case BEGINNING, RITUAL, FIRST_SUMMONING, FINAL -> NONE;
            case WHITE_HELP, VILLAGE, BELL, CAVE -> SPECTRAL;
            case SECOND_SUMMONING -> WHOLE;
            case BETRAYAL -> betrayal ? TRUTH : TURNING;
            case TRUTH -> TRUTH;
        };
    }
}
