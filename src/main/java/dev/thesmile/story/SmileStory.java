package dev.thesmile.story;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Everything the story remembers about one player.
 * <p>
 * A flat data object written into the world save by Gson, so progress, both
 * entities' memories and the encounter history survive closing the world and
 * restarting the server. All times are overworld game time (which is saved with
 * the world), never server uptime, so a cooldown means the same thing after a
 * restart as before it.
 */
public final class SmileStory {
    /** {@link dev.thesmile.ai.Chapter} ordinal. */
    public int chapter;
    /** World time when the current chapter began. */
    public long sinceChapter;
    /** Ticks this player has actually been online in this world. */
    public long playTicks;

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
    /** White Smile's requests in chapter 3: 0 fragments, 1 show it home, 2 done. */
    public int whiteRequest;
    /** How many of the marked villagers have given what it wanted. */
    public int villageMarks;
    /** Which of the two village ingredients has been taken: 0 none, 1 one, 2 both. */
    public int villageParts;
    /** Torn pages of the book recovered from Black Smile, 0..3. */
    public int pagesFound;
    /** Ending chosen at the end, 0 while the story is still running. */
    public int ending;
    /** Play time (see {@link #playTicks}) at which the last chapter, the truth, began. */
    public long truthStartedAt;
    /** Steps of the sealing ritual done in the last chapter: 0..3. */
    public int sealSteps;
    /** Villagers the player killed in the village chapter instead of using the thread. */
    public int villagersKilled;

    /** Where the forgotten map leads. All zero means it has no destination yet. */
    public int caveX;
    public int caveY;
    public int caveZ;
    /** The bell the chamber was built under. */
    public int bellX;
    public int bellY;
    public int bellZ;

    // ------------------------------------------------------------- rituals

    /** item id -> how many have been laid on the altar for the ritual in progress. */
    public Map<String, Integer> offerings = new HashMap<>();
    public int altarX;
    public int altarY;
    public int altarZ;
    /** Which ritual is currently playing ("first", "second", "seal") or "". */
    public String ritualRunning = "";
    public long ritualStartedAt;

    // ---------------------------------------------------------- the village

    /** UUIDs of villagers White Smile has marked. */
    public List<String> marked = new ArrayList<>();
    /** UUID -> world time when a hollowed villager recovers. */
    public Map<String, Long> hollowed = new HashMap<>();

    // ------------------------------------------------------------ memories

    public BlackMemory black = new BlackMemory();
    public WhiteMemory white = new WhiteMemory();

    // ---------------------------------------------------------- encounters

    /** encounter name -> world time it last happened. */
    public Map<String, Long> encounterLast = new HashMap<>();
    /** The last few encounters, newest last, so the director never repeats a pattern. */
    public List<String> recentEncounters = new ArrayList<>();
    public long lastEncounterAt;
    /** The day of the last red night the player was told about (-1: none). */
    public long redNightAnnounced = -1;
    public int encounterCount;
    /** 0..1: how ready the world is to do something. Rises in the dark, drains after an encounter. */
    public float tension;
    /** Signs the entities left, as x, y, z and the world time they may be cleaned up. */
    public List<long[]> signs = new ArrayList<>();

    // ------------------------------------------------- legacy chat history

    public long lastWarningAt;
    public long lastTalkAt;
    public String lastLine = "";
    public List<String> talked = new ArrayList<>();
    public List<String> heard = new ArrayList<>();

    /** Black Smile's view of the player. */
    public static final class BlackMemory {
        public int warnings;
        public int ignored;
        /** Warnings the player visibly acted on. */
        public int heeded;
        public int struck;
        public int interceptions;
        public int guided;
        public int pagesGiven;
        public long lastSeenAt;
        public long lastSpokeAt;
        /** -1 the player is hostile to it, 1 the player listens. */
        public float trust;
    }

    /** White Smile's view of the player, and what it has said. */
    public static final class WhiteMemory {
        public int helps;
        public int refusals;
        public int agreements;
        public int struck;
        /** How often the player has been cruel to it (struck it while it was helpless). */
        public int cruelty;
        /** How often it has hurt the player. */
        public int strikes;
        public int conversations;
        public long lastSpokeAt;
        public long lastSeenAt;
        /** How much it believes the player trusts it, -1..1. */
        public float rapport = 0.2f;
        public boolean knowsHome;
        public int homeX;
        public int homeY;
        public int homeZ;
        public int homeVisits;
        /** A question it asked and is waiting for an answer to, or "". */
        public String pending = "";
        public long pendingAt;
        /** intent name -> how many times the player has asked it. */
        public Map<String, Integer> asked = new HashMap<>();
        /** Things it has claimed, so it can later contradict them. */
        public Set<String> claims = new HashSet<>();
        /** Line ids already used, so a once-only line is never repeated. */
        public List<String> spoken = new ArrayList<>();
        public String lastLineId = "";
        /** Things the player typed near it, word for word. It uses them later. */
        public List<String> quotes = new ArrayList<>();
        /** How many times it has said one of them back. */
        public int quoted;
    }

    // ------------------------------------------------------------- helpers

    public boolean hasCaveTarget() {
        return this.caveX != 0 || this.caveY != 0 || this.caveZ != 0;
    }

    public boolean hasAltar() {
        return this.altarX != 0 || this.altarY != 0 || this.altarZ != 0;
    }

    public void rememberTalk(String key) {
        this.talked.add(key);
        while (this.talked.size() > 24) {
            this.talked.remove(0);
        }
    }

    public boolean saidBefore(String key) {
        return this.heard.contains(key);
    }

    public void markSaid(String key) {
        this.heard.add(key);
        while (this.heard.size() > 64) {
            this.heard.remove(0);
        }
    }

    public void noteEncounter(String name, long now) {
        this.encounterLast.put(name, now);
        this.recentEncounters.add(name);
        while (this.recentEncounters.size() > 8) {
            this.recentEncounters.remove(0);
        }
        this.lastEncounterAt = now;
        this.encounterCount++;
    }

    /** Gson leaves fields of an older save null; this puts every container back. */
    public SmileStory repair() {
        if (this.offerings == null) this.offerings = new HashMap<>();
        if (this.marked == null) this.marked = new ArrayList<>();
        if (this.hollowed == null) this.hollowed = new HashMap<>();
        if (this.black == null) this.black = new BlackMemory();
        if (this.white == null) this.white = new WhiteMemory();
        if (this.white.asked == null) this.white.asked = new HashMap<>();
        if (this.white.claims == null) this.white.claims = new HashSet<>();
        if (this.white.spoken == null) this.white.spoken = new ArrayList<>();
        if (this.white.pending == null) this.white.pending = "";
        if (this.white.lastLineId == null) this.white.lastLineId = "";
        if (this.white.quotes == null) this.white.quotes = new ArrayList<>();
        if (this.encounterLast == null) this.encounterLast = new HashMap<>();
        if (this.recentEncounters == null) this.recentEncounters = new ArrayList<>();
        if (this.signs == null) this.signs = new ArrayList<>();
        if (this.talked == null) this.talked = new ArrayList<>();
        if (this.heard == null) this.heard = new ArrayList<>();
        if (this.ritualRunning == null) this.ritualRunning = "";
        if (this.lastLine == null) this.lastLine = "";
        return this;
    }
}
