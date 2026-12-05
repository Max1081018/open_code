package dev.thesmile.ai;

import dev.thesmile.SmileConfig;
import dev.thesmile.story.SmileStory;

/**
 * How frightening the world is allowed to be for one player right now.
 * <p>
 * There is no quest to push it along: it follows the Minecraft days the
 * player has lived in this world, and the real time they have spent playing.
 * Both have to be reached, so sleeping straight through every night does not
 * skip the build-up, and leaving the game running overnight does not either.
 * Everything that decides what may happen (the encounter director, the two
 * brains, the ambience, the signs) reads this one value, so escalation is
 * consistent and never jumps.
 * <pre>
 * stage          from day   and played   what it means
 * UNCERTAINTY        0         0 min     a sound, a door; nothing you can point at
 * DISTANT            1        15 min     a dark figure, far away, gone when you look again
 * ENVIRONMENT        2        30 min     the world itself: doors, footsteps, the first signs
 * WARNINGS           3        45 min     Black Smile comes closer, and warns
 * ARRIVAL            5        75 min     the white one is here; seen only far off, at night
 * CLOSER             7       100 min     it is nearer every time you turn round
 * STALKING           9       125 min     it follows; Black Smile gets between you
 * DANGER            12       160 min     it can hurt you now, and it wants to
 * </pre>
 * The config's {@code intensity} scales both thresholds (2.0 is twice as fast).
 */
public enum HorrorStage {
    /** Something is wrong, but nothing can be pointed at. */
    UNCERTAINTY(0, 0),
    /** A figure, far away, that is gone when you look again. */
    DISTANT(1, 15),
    /** The world itself: doors, footsteps, signs. */
    ENVIRONMENT(2, 30),
    /** Black Smile comes closer, and starts to warn. */
    WARNINGS(3, 45),
    /** White Smile has arrived. Seen only far off, at night. */
    ARRIVAL(5, 75),
    /** It is closer every time the player turns round. */
    CLOSER(7, 100),
    /** It follows. It is always somewhere behind. */
    STALKING(9, 125),
    /** It can hurt you now, and it wants to. */
    DANGER(12, 160);

    private final int day;
    private final int minutes;

    HorrorStage(int day, int minutes) {
        this.day = day;
        this.minutes = minutes;
    }

    public int level() {
        return this.ordinal() + 1;
    }

    public boolean atLeast(HorrorStage other) {
        return this.ordinal() >= other.ordinal();
    }

    /** The first day this stage can begin, before the intensity setting. */
    public int day() {
        return this.day;
    }

    public int minutes() {
        return this.minutes;
    }

    public static HorrorStage of(SmileStory story) {
        float pace = Math.max(0.25f, SmileConfig.INSTANCE.intensity);
        double played = story.playTicks / 1200.0;
        HorrorStage reached = UNCERTAINTY;
        for (HorrorStage stage : values()) {
            if (story.daysLived * pace >= stage.day && played * pace >= stage.minutes) {
                reached = stage;
            }
        }
        // The white one is only "here" once it has actually been seen.
        if (reached.atLeast(CLOSER) && !story.whiteArrived) {
            reached = ARRIVAL;
        }
        return reached;
    }

    /** Is the white one in the world for this player yet? */
    public static boolean whiteTime(SmileStory story) {
        return of(story).atLeast(ARRIVAL);
    }
}
