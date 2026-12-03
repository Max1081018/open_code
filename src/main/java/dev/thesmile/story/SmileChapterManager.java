package dev.thesmile.story;

import dev.thesmile.ai.Chapter;
import dev.thesmile.ai.SmileDirector;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;

/**
 * Pacing, not a day counter.
 * <p>
 * A chapter is entered when the player actually does the thing that ends the
 * previous one, and the two slow parts of the story - the silence after the
 * second ritual, and the change from watching to hunting - are timers that run
 * in world time and can be paused by staying away. The story is never hard-locked
 * by a missed day.
 */
public final class SmileChapterManager {
    private SmileChapterManager() {
    }

    public static void advance(ServerWorld world, ServerPlayerEntity player, Chapter next) {
        SmileStory story = SmileDirector.story(player);
        Chapter current = Chapter.byId((byte) story.chapter);
        if (next.ordinal() <= current.ordinal()) {
            return;
        }
        story.chapter = next.id();
        story.sinceChapter = world.getTime();
        SmileDirector.glitch(player, 8);
        onEnter(world, player, story, next);
    }

    private static void onEnter(ServerWorld world, ServerPlayerEntity player,
                                SmileStory story, Chapter chapter) {
        switch (chapter) {
            case RITUAL -> SmileDialogueManager.narrate(world, player,
                    "The book does not finish. Something was torn out of it.",
                    30);
            case FIRST_SUMMONING -> SmileDialogueManager.narrate(world, player,
                    "One body. Two heads. Then only one of them is left.",
                    40);
            case WHITE_HELP -> {
                SmileDialogueManager.say(world, player, "Thank you.", 20);
                SmileDialogueManager.say(world, player, "I couldn't do that alone.", 80);
                SmileDialogueManager.say(world, player, "I need something else. Can you help me?", 160);
            }
            case VILLAGE -> {
                SmileDialogueManager.say(world, player, "There's a village nearby.", 30);
                SmileDialogueManager.say(world, player,
                        "Not all of them. Only the ones who work the fields.", 120);
            }
            case BELL -> SmileDialogueManager.say(world, player,
                    "The bell. Look under it.", 40);
            case CAVE -> SmileDialogueManager.say(world, player,
                    "The map knows where the second place is.", 40);
            case SECOND_SUMMONING -> SmileDialogueManager.say(world, player,
                    "It is like standing up after being ill.", 80);
            case BETRAYAL -> SmileDialogueManager.narrate(world, player,
                    "It does not thank you. It looks at you the way it looked at the ritual.",
                    40);
            case FINAL -> {
                // The ending itself is spoken by SmileChapterManager.ending.
            }
        }
    }

    /** Timed parts of the story, run once a second per player. */
    public static void tick(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        Chapter chapter = Chapter.byId((byte) story.chapter);
        long elapsed = world.getTime() - story.sinceChapter;

        if (chapter == Chapter.SECOND_SUMMONING && elapsed > 2400L) {
            advance(world, player, Chapter.BETRAYAL);
        }
        if (chapter == Chapter.BETRAYAL && !story.betrayal && elapsed > 6000L) {
            story.betrayal = true;
            SmileDirector.markBetrayal(player);
            SmileDialogueManager.narrate(world, player,
                    "It has stopped talking. It is still there. It is always still there now.",
                    20);
        }
    }

    /** The decision at the end. Several endings exist; none of them is forced. */
    public static void ending(ServerWorld world, ServerPlayerEntity player, int ending) {
        SmileStory story = SmileDirector.story(player);
        if (story.ended) {
            return;
        }
        story.ended = true;
        story.ending = ending;
        story.chapter = Chapter.FINAL.id();
        story.sinceChapter = world.getTime();
        SmileDirector.purge(player);
        SmileDirector.glitch(player, 30);

        switch (ending) {
            case 1 -> {
                SmileDialogueManager.narrate(world, player,
                        "You put the book back together without either of them in it. "
                                + "The pages were about two things that had been one. "
                                + "Ending 1: the silence was yours.", 20);
            }
            case 2 -> {
                SmileDialogueManager.narrate(world, player,
                        "You believed the one that could not speak. It had been trying to warn you "
                                + "the whole time. It was right about everything except the timing. "
                                + "Ending 2: the black one was right.", 20);
            }
            case 3 -> {
                SmileDialogueManager.narrate(world, player,
                        "You helped it become whole, and then you stayed. "
                                + "It was never helpless. It was patient. "
                                + "Ending 3: it has a shape now, and so do you.", 20);
            }
            default -> {
                SmileDialogueManager.narrate(world, player,
                        "There was a third thing written in the margins, in neither hand: "
                                + "the ritual was not to join them. It was to keep them apart. "
                                + "Ending 4: neither of them wrote that page.", 20);
            }
        }
    }
}
