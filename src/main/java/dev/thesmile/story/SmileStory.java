package dev.thesmile.story;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything the story remembers about one player.
 * <p>
 * A flat data object on purpose: it is written into the director's save file by
 * Gson, so story progress survives closing the world, restarting the server and
 * reloading a save. No gameplay logic lives here - only what has happened.
 */
public final class SmileStory {
    /** {@link dev.thesmile.ai.Chapter} ordinal. */
    public int chapter;
    /** World time (in ticks) when the current chapter began. */
    public long sinceChapter;

    public boolean bookPlaced;
    public boolean bookFound;
    public boolean bookOpened;
    public boolean ritualComplete;
    public boolean whiteHelped;
    public boolean villageDone;
    public boolean bellFound;
    public boolean mapFound;
    public boolean caveFound;
    public boolean secondDone;
    public boolean betrayal;
    public boolean ended;
    public boolean bellBuilt;
    public boolean caveBuilt;
    public boolean ruinBuilt;

    /** How many pale fragments the player has given to White Smile. */
    public int whiteHelps;
    /** How many of the marked villagers the player has harvested. */
    public int villageMarks;
    /** Which of the two village ingredients has been taken: 0 none, 1 one, 2 both. */
    public int villageParts;
    /** Ending chosen at the end, 0 while the story is still running. */
    public int ending;

    /** Where the forgotten map leads. All zero means it has no destination yet. */
    public int caveX;
    public int caveY;
    public int caveZ;

    public long lastWarningAt;
    public long lastNudgeAt;
    public long lastTalkAt;
    public String lastLine = "";
    /** Short history of what the player has asked, so answers never repeat. */
    public List<String> talked = new ArrayList<>();
    /** Proactive lines that have already been said. */
    public List<String> heard = new ArrayList<>();

    public int caveTargetX() {
        return this.caveX;
    }

    public boolean hasCaveTarget() {
        return this.caveX != 0 || this.caveY != 0 || this.caveZ != 0;
    }

    public void rememberTalk(String key) {
        this.talked.add(key);
        while (this.talked.size() > 24) {
            this.talked.remove(0);
        }
        this.lastTalkAt = System.currentTimeMillis();
    }

    public boolean saidBefore(String key) {
        return this.heard.contains(key);
    }

    public void markSaid(String key) {
        this.heard.add(key);
        while (this.heard.size() > 32) {
            this.heard.remove(0);
        }
    }
}
