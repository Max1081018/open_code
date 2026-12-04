package dev.thesmile.ai;

import dev.thesmile.story.SmileStory;

/**
 * How frightening the world is allowed to be for one player right now.
 * <p>
 * The stage is derived, never stored: it follows the story chapter, nudged up
 * by how long the player has actually spent in the world and how much has
 * already happened to them. Everything that decides what may happen (the
 * encounter director, the two brains, the ambience) reads this one number, so
 * escalation is consistent and can never jump ahead of the story.
 */
public enum HorrorStage {
    /** Something is wrong, but nothing can be pointed at. */
    UNCERTAINTY,
    /** A figure, far away, that is gone when you look again. */
    DISTANT,
    /** The world itself: doors, footsteps, signs. */
    ENVIRONMENT,
    /** Black Smile starts to warn. */
    WARNINGS,
    /** White Smile asks for things, and the asking has a shape. */
    MANIPULATION,
    /** It is whole now, and it lied. */
    BETRAYAL,
    /** It follows. It is always somewhere behind. */
    STALKING,
    /** It can hurt you now, and it wants to. */
    DANGER;

    public int level() {
        return this.ordinal() + 1;
    }

    public boolean atLeast(HorrorStage other) {
        return this.ordinal() >= other.ordinal();
    }

    public static HorrorStage of(SmileStory story) {
        Chapter chapter = Chapter.byId(story.chapter);
        long hours = story.playTicks / 72000L;
        HorrorStage base = switch (chapter) {
            case BEGINNING -> UNCERTAINTY;
            case RITUAL -> story.encounterCount >= 3 || hours >= 1 ? DISTANT : UNCERTAINTY;
            case FIRST_SUMMONING, WHITE_HELP -> story.encounterCount >= 8 ? ENVIRONMENT : DISTANT;
            case VILLAGE -> ENVIRONMENT;
            case BELL, CAVE -> WARNINGS;
            case SECOND_SUMMONING -> MANIPULATION;
            case BETRAYAL -> story.betrayal ? BETRAYAL : MANIPULATION;
            case TRUTH -> {
                long since = story.playTicks - story.truthStartedAt;
                yield since > 24000L * 2 || story.white.cruelty >= 3 ? DANGER : STALKING;
            }
            // After the joined ending it never stops; after the others, the world is almost quiet.
            case FINAL -> story.ending == 3 ? STALKING : UNCERTAINTY;
        };
        return base;
    }
}
