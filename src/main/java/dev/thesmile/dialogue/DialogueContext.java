package dev.thesmile.dialogue;

import dev.thesmile.ai.Chapter;
import dev.thesmile.story.SmileStory;

/** What is true right now, as far as a line of dialogue is concerned. */
public record DialogueContext(SmileStory story, Chapter chapter, Era era, Intent intent, int asked,
                              boolean blackNearby, boolean night, boolean underground) {
    public SmileStory.WhiteMemory white() {
        return this.story.white;
    }

    public boolean claimed(String key) {
        return this.story.white.claims.contains(key);
    }
}
