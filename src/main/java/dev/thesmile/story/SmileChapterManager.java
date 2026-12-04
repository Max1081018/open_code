package dev.thesmile.story;

import dev.thesmile.ai.Chapter;
import dev.thesmile.ai.SmileDirector;
import dev.thesmile.dialogue.DialogueEngine;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.item.ModItems;
import dev.thesmile.registry.ModSounds;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;

/**
 * Moves the story from one chapter to the next and says what each one means.
 * <p>
 * A chapter only begins when the player has actually done the thing that ends
 * the previous one; the two slow transitions (after the second ritual, and the
 * betrayal itself) are timers in world time. The conflict does not stop at the
 * betrayal: the last chapter, {@link Chapter#TRUTH}, has Black Smile leading the
 * player to the torn pages while White Smile hunts them, and it lasts until the
 * player chooses how it ends.
 */
public final class SmileChapterManager {
    /** Sealed with Black Smile's help, having listened to it. */
    public static final int ENDING_SEALED = 1;
    /** Sealed, and Black Smile is finally understood. */
    public static final int ENDING_UNDERSTOOD = 2;
    /** The book was given to White Smile. */
    public static final int ENDING_JOINED = 3;
    /** Sealed, but blood was spilled in the village on the way. */
    public static final int ENDING_MARGINS = 4;

    private SmileChapterManager() {
    }

    public static void advance(ServerWorld world, ServerPlayerEntity player, Chapter next) {
        SmileStory story = SmileDirector.story(player);
        Chapter current = Chapter.byId(story.chapter);
        if (next.ordinal() <= current.ordinal()) {
            return;
        }
        story.chapter = next.ordinal();
        story.sinceChapter = world.getTime();
        SmileDirector.glitch(player, 8);
        onEnter(world, player, story, next);
    }

    /** Puts the story at a chapter, for commands and tests: runs what entering it does. */
    public static void jump(ServerWorld world, ServerPlayerEntity player, Chapter chapter) {
        SmileStory story = SmileDirector.story(player);
        story.chapter = chapter.ordinal();
        story.sinceChapter = world.getTime();
        onEnter(world, player, story, chapter);
    }

    private static void onEnter(ServerWorld world, ServerPlayerEntity player, SmileStory story, Chapter chapter) {
        switch (chapter) {
            case RITUAL -> SmileDialogueManager.narrate(world, player,
                    "The book does not finish. Something was torn out of the back of it.", 30);
            case FIRST_SUMMONING -> SmileDialogueManager.narrate(world, player,
                    "One body. Two heads. Then only one of them is left.", 20);
            case WHITE_HELP -> DialogueEngine.speak(world, player, "intro", 40);
            case VILLAGE -> {
                DialogueEngine.speak(world, player, "village_intro", 40);
                // It cannot carry anything yet, so it leaves the threads on the ground.
                ItemEntity threads = new ItemEntity(world, player.getX(), player.getY() + 0.5, player.getZ(),
                        new ItemStack(ModItems.RITUAL_THREAD, 2));
                threads.setPickupDelay(20);
                world.spawnEntity(threads);
                SmileDialogueManager.narrate(world, player,
                        "Two lengths of pale thread are lying at your feet.", 80);
            }
            case BELL -> {
                story.bellBuilt = SmileStructures.bellChamber(world, player);
                // The place the map leads to has to exist before the map does.
                if (!story.caveBuilt) {
                    story.caveBuilt = SmileStructures.ritualCave(world, player);
                }
                DialogueEngine.speak(world, player, "bell", 60);
                world.playSound(null, player.getX(), player.getY() - 6.0, player.getZ(), ModSounds.BELL_UNDER,
                        SoundCategory.AMBIENT, 0.8f, 1.0f);
            }
            case CAVE -> DialogueEngine.speak(world, player, "map", 30);
            case SECOND_SUMMONING -> DialogueEngine.speak(world, player, "whole", 60);
            case BETRAYAL -> SmileDialogueManager.narrate(world, player,
                    "It thanks you for the third time today. It has not blinked since the ritual.", 60);
            case TRUTH -> {
                story.betrayal = true;
                story.truthStartedAt = story.playTicks;
                for (WhiteSmileEntity white : world.getEntitiesByClass(WhiteSmileEntity.class,
                        player.getBoundingBox().expand(128.0), Entity::isAlive)) {
                    white.setPhase(WhitePhase.HOSTILE);
                    white.brain().setVisitor(false);
                }
                DialogueEngine.speak(world, player, "truth", 20);
                SmileDialogueManager.blackSay(world, player, "PAGES", 140);
                SmileDialogueManager.narrate(world, player,
                        "The book was never finished. Whoever tore the pages out hid them. Something knows where.",
                        200);
                SmileDirector.cinematic(player, "static", 30, 0.7f);
            }
            case BEGINNING, FINAL -> {
            }
        }
    }

    /** Timed parts of the story, run once a second per player. */
    public static void tick(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        Chapter chapter = Chapter.byId(story.chapter);
        long elapsed = world.getTime() - story.sinceChapter;
        if (chapter == Chapter.SECOND_SUMMONING && elapsed > 20L * 60L * 15L) {
            advance(world, player, Chapter.BETRAYAL);
        } else if (chapter == Chapter.BETRAYAL && !story.betrayal && elapsed > 20L * 60L * 12L) {
            story.betrayal = true;
            for (WhiteSmileEntity white : world.getEntitiesByClass(WhiteSmileEntity.class,
                    player.getBoundingBox().expand(128.0), Entity::isAlive)) {
                white.setPhase(WhitePhase.HOSTILE);
            }
            SmileDialogueManager.narrate(world, player, "It stops smiling at you. It keeps smiling.", 20);
            SmileDirector.cinematic(player, "flash", 8, 0.8f);
        } else if (chapter == Chapter.BETRAYAL && story.betrayal && elapsed > 20L * 60L * 14L) {
            advance(world, player, Chapter.TRUTH);
        }
    }

    /** How it ends. Every ending removes both of them and says what happened. */
    public static void ending(ServerWorld world, ServerPlayerEntity player, int ending) {
        SmileStory story = SmileDirector.story(player);
        if (story.ended) {
            return;
        }
        story.ended = true;
        story.ending = ending;
        story.chapter = Chapter.FINAL.ordinal();
        story.sinceChapter = world.getTime();
        SmileDirector.cinematic(player, "fade", 80, 1.0f);
        if (ending != ENDING_JOINED) {
            SmileDirector.purge(player);
        }
        String text = switch (ending) {
            case ENDING_SEALED -> "The pages go back into the book. The book closes, and does not open again. "
                    + "Somewhere a white face stops smiling for the first time. Ending: Sealed.";
            case ENDING_UNDERSTOOD -> "Before the book closes, the black one looks at you. It does not say anything. "
                    + "It never could. It had been trying to keep the two of them apart since before you were born. "
                    + "Ending: The Black One Was Right.";
            case ENDING_JOINED -> "It takes the book from your hand very gently. It says thank you, and it means it. "
                    + "Then it starts reading aloud, and the black one stops coming. Ending: Joined.";
            default -> "There was a third hand in the margins of the torn pages: whoever wrote it had done this "
                    + "before, and had also gone to the village with a sword. Ending: Margins.";
        };
        SmileDialogueManager.narrate(world, player, text, 60);
        if (ending == ENDING_JOINED) {
            SmileDialogueManager.say(world, player, "I'll see you tonight.", 220);
        } else if (ending == ENDING_UNDERSTOOD) {
            SmileDialogueManager.blackSay(world, player, "THANK YOU", 200);
        }
    }

    /** Which sealed ending this player has earned, from what both of them remember. */
    public static int sealedEnding(SmileStory story) {
        if (story.villagersKilled > 0) {
            return ENDING_MARGINS;
        }
        if (story.black.struck == 0 && story.black.warnings >= 3) {
            return ENDING_UNDERSTOOD;
        }
        return ENDING_SEALED;
    }
}
