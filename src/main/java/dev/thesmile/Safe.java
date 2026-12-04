package dev.thesmile;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A fence round the mod's per-tick and per-frame hooks. A bug in a horror
 * effect should cost that effect for one tick, never the player's game: the
 * error is logged in full the first time (so it can be reported and fixed) and
 * then counted quietly instead of flooding the log every frame.
 */
public final class Safe {
    private static final Map<String, Integer> FAILURES = new ConcurrentHashMap<>();

    private Safe() {
    }

    public static void run(String what, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException | LinkageError | AssertionError error) {
            int count = FAILURES.merge(what, 1, Integer::sum);
            if (count == 1) {
                TheSmile.LOGGER.error("[THE SMILE] {} failed; skipping it this tick so the game keeps running. "
                        + "Please report this with your latest.log.", what, error);
            } else if (count % 2000 == 0) {
                TheSmile.LOGGER.error("[THE SMILE] {} has failed {} times: {}", what, count, error.toString());
            }
        }
    }

    /** How many times a hook has failed (for the QA report). */
    public static int failures(String what) {
        return FAILURES.getOrDefault(what, 0);
    }

    public static int totalFailures() {
        return FAILURES.values().stream().mapToInt(Integer::intValue).sum();
    }
}
