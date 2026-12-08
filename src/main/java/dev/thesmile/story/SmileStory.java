package dev.thesmile.story;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Everything the two of them remember about one player.
 * <p>
 * There is no quest and no ritual: they are in the world from the first time
 * the player joins, and what they do follows how many days the player has
 * lived here and what the player has done. This is a flat data object written
 * into the world save by Gson, so all of it survives closing the world and
 * restarting the server. Every time stored here is overworld game time (saved
 * with the world), never server uptime.
 */
public final class SmileStory {
    /** Ticks this player has actually been online in this world. */
    public long playTicks;
    /** Days this player has been here for: every time the world's day changes while they are online. */
    public int daysLived;
    /** The world day (time of day / 24000) last seen, to notice a new one. */
    public long lastDay = -1;

    // ------------------------------------------------------------ the two

    /** The evening Black Smile left the first warning that the white one is coming. */
    public boolean forewarned;
    /** White Smile has been seen for the first time. */
    public boolean whiteArrived;
    public int whiteArrivedDay = -1;

    public BlackMemory black = new BlackMemory();
    public WhiteMemory white = new WhiteMemory();

    // ------------------------------------------------- what they know of you

    /** The last thing the player killed, as a lowercase name ("cow"), or "". */
    public String lastKilled = "";
    public int kills;
    public int deaths;
    public int deathX;
    public int deathY;
    public int deathZ;
    /** The dimension of that death ("minecraft:the_nether"); null in saves from before it was kept. */
    public String deathDim;
    /** Whether the death above has had its sign yet. */
    public boolean deathMarked = true;
    public int sleeps;
    public long lastSleptAt;
    /** The day of the last time something happened at the bed. */
    public int lastBedsideDay = -10;
    /** Deepest the player has been (lowest y). */
    public int deepest = 320;
    /** Things the player typed, newest last, word for word. */
    public List<String> heard = new ArrayList<>();

    // ------------------------------------------------------- answering chat

    /** A sign that will be written in answer to something the player said, or "". */
    public String replyText = "";
    /** Who answers: "black" or "white". */
    public String replyFrom = "";
    /** World time the answer will be left. */
    public long replyAt;
    public long lastReplyAt;

    // ---------------------------------------------------------- encounters

    /** encounter name -> world time it last happened. */
    public Map<String, Long> encounterLast = new HashMap<>();
    /** The last few encounters, newest last, so the director never repeats a pattern. */
    public List<String> recentEncounters = new ArrayList<>();
    public long lastEncounterAt;
    public int encounterCount;
    /** 0..1: how ready the world is to do something. Rises in the dark, drains after an encounter. */
    public float tension;
    /** World time of the last sign either of them left. */
    public long lastSignAt;
    /** Sign lines already used, so a line is not repeated soon. */
    public List<String> written = new ArrayList<>();
    /** The day of the last red night the player was warned about (-1: none). */
    public long redNightAnnounced = -1;
    /**
     * encounter name -> 0..1, how often this player reacted to it (spun round,
     * ran, stopped dead). The director leans on what works on this person.
     */
    public Map<String, Float> reactions = new HashMap<>();
    /** The day sleep was last refused ("there are monsters nearby", with none in sight). */
    public int lastNoSleepDay = -10;
    /** The chest they last opened; it is the one that opens by itself. */
    public boolean hasChest;
    public int chestX;
    public int chestY;
    public int chestZ;
    /** Where the last welcome sign went, so a quick rejoin does not put up a second one beside it. */
    public String welcomeDim;
    public int welcomeX;
    public int welcomeY;
    public int welcomeZ;

    /** Black Smile's view of the player. */
    public static final class BlackMemory {
        public int warnings;
        public int ignored;
        /** Warnings the player visibly acted on. */
        public int heeded;
        public int struck;
        public int interceptions;
        public long lastSeenAt;
        public long lastSpokeAt;
        /** -1 the player is hostile to it, 1 the player listens. */
        public float trust;
    }

    /** White Smile's view of the player. */
    public static final class WhiteMemory {
        public int struck;
        /** How often it has hurt the player. */
        public int strikes;
        public int sightings;
        public long lastSeenAt;
        public boolean knowsHome;
        public int homeX;
        public int homeY;
        public int homeZ;
        public int homeVisits;
    }

    // ------------------------------------------------------------- helpers

    public void noteEncounter(String name, long now) {
        this.encounterLast.put(name, now);
        this.recentEncounters.add(name);
        while (this.recentEncounters.size() > 8) {
            this.recentEncounters.remove(0);
        }
        this.lastEncounterAt = now;
        this.encounterCount++;
    }

    /** How well this encounter has worked on this player: 0.5 until it has been tried. */
    public float reaction(String encounter) {
        return this.reactions.getOrDefault(encounter, 0.5f);
    }

    /** Remembers whether the player reacted, as a running average that favours recent nights. */
    public void noteReaction(String encounter, boolean reacted) {
        float before = this.reaction(encounter);
        this.reactions.put(encounter, before * 0.65f + (reacted ? 0.35f : 0.0f));
    }

    public void noteHeard(String text) {
        this.heard.add(text);
        while (this.heard.size() > 16) {
            this.heard.remove(0);
        }
    }

    public void noteWritten(String line) {
        this.written.add(line);
        while (this.written.size() > 12) {
            this.written.remove(0);
        }
    }

    /** Gson leaves fields of an older save null; this puts every container back. */
    public SmileStory repair() {
        if (this.black == null) this.black = new BlackMemory();
        if (this.white == null) this.white = new WhiteMemory();
        if (this.encounterLast == null) this.encounterLast = new HashMap<>();
        if (this.reactions == null) this.reactions = new HashMap<>();
        if (this.recentEncounters == null) this.recentEncounters = new ArrayList<>();
        if (this.heard == null) this.heard = new ArrayList<>();
        if (this.written == null) this.written = new ArrayList<>();
        if (this.lastKilled == null) this.lastKilled = "";
        if (this.replyText == null) this.replyText = "";
        if (this.replyFrom == null) this.replyFrom = "";
        return this;
    }
}
