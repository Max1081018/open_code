package dev.thesmile.item;

import dev.thesmile.ai.Chapter;
import dev.thesmile.registry.ModSounds;
import dev.thesmile.story.SmileQuests;
import dev.thesmile.story.SmileStory;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.WrittenBookContentComponent;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.WrittenBookItem;
import net.minecraft.text.RawFilteredPair;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

/**
 * The Forgotten Ritual.
 * <p>
 * A real written book: the client opens the normal Minecraft book screen because
 * the stack carries the normal book component. The first pages are a plain,
 * step-by-step guide with pictures, written so that anybody can follow it on the
 * first try. The later pages only appear once the player has actually reached
 * that part of the story, and nothing in it ever tells the whole truth at once.
 */
public class RitualBookItem extends WrittenBookItem {
    public RitualBookItem(Settings settings) {
        super(settings);
    }

    @Override
    public ItemStack getDefaultStack() {
        return this.stackFor(new SmileStory());
    }

    /** The book as it exists at this point in one player's story. */
    public ItemStack stackFor(SmileStory story) {
        List<RawFilteredPair<Text>> pages = new ArrayList<>();

        // ------------------------------------------------------- the guide
        pages.add(page(
                "THE FORGOTTEN RITUAL\n\n"
                        + "A guide.\n\n"
                        + "Written by somebody who "
                        + "did this and is still "
                        + "here to write it down.\n\n"
                        + "Read all of it first."));
        pages.add(page(
                "START HERE\n\n"
                        + "1. Gather six things.\n"
                        + "2. Dig under ground.\n"
                        + "3. Place the altar.\n"
                        + "4. Hold all six.\n"
                        + "5. Right click it.\n"
                        + "6. Stand back.\n\n"
                        + "You need a dark room. "
                        + "Not the surface."));
        pages.add(page(
                "PICTURE 1: the six\n\n"
                        + " ~~  ~~   sealed ash\n"
                        + " --  --   bone\n"
                        + " **  **   pale piece\n"
                        + " @@       bound essence\n"
                        + " ||       ritual thread\n"
                        + " ()       hollow relic\n\n"
                        + "x2  x2  x2  x1  x1  x1"));
        pages.add(page(
                "PICTURE 2: where\n\n"
                        + " ash .... mine stone\n"
                        + " bone ... skeletons\n"
                        + " pale ... zombies\n"
                        + " ess. ... zombies\n"
                        + " thread . make it\n"
                        + " relic .. deep caves\n\n"
                        + "None of them are rare."));
        pages.add(page(
                "PICTURE 3: the altar\n\n"
                        + "Put it down like any\n"
                        + "normal block.\n\n"
                        + " +----------+\n"
                        + " |   (A)    |\n"
                        + " +----------+\n\n"
                        + "A = ritual altar\n\n"
                        + "It glows a little.\n"
                        + "You will see it in "
                        + "the dark."));
        pages.add(page(
                "PICTURE 3b: the room\n\n"
                        + "[ ][ ][ ][ ][ ]\n"
                        + "[ ] . . . [ ]\n"
                        + "[ ] . (A) . [ ]\n"
                        + "[ ] . . . [ ]\n"
                        + "[ ][ ][ ][ ][ ]\n\n"
                        + "A = altar\n"
                        + "[ ] = ritual stone\n\n"
                        + "The stones are only "
                        + "for looks. They glow "
                        + "so you can find the "
                        + "room again."));
        pages.add(page(
                "PICTURE 4: the steps\n\n"
                        + "1. dig down\n"
                        + "2. place the altar\n"
                        + "3. hold all six\n"
                        + "4. right click\n"
                        + "5. wait\n\n"
                        + "The room gets loud "
                        + "before it goes quiet.\n"
                        + "Do not run. Watch."));
        pages.add(page(
                "IF NOTHING HAPPENS\n\n"
                        + "- are you under ground?\n"
                        + "- are all six with you?\n"
                        + "- is the altar in front?\n"
                        + "- is the book open?\n\n"
                        + "The altar tells you "
                        + "exactly what is still "
                        + "missing. The line "
                        + "appears twice."));
        pages.add(page(
                "A last note\n\n"
                        + "The book is not lost "
                        + "if you die with it.\n"
                        + "It comes back.\n\n"
                        + "It always comes back.\n\n"
                        + "Everything else can be "
                        + "found again. Look at "
                        + "page two."));

        Chapter chapter = Chapter.byId((byte) story.chapter);
        if (chapter.atLeast(Chapter.RITUAL)) {
            pages.add(page(
                    "This book had more pages.\n\n"
                            + "They were taken, not lost.\n"
                            + "The altar wants the rest."));
        }
        if (chapter.atLeast(Chapter.FIRST_SUMMONING)) {
            pages.add(page(
                    "It worked, but it was not "
                            + "finished.\n\n"
                            + "What came out of the altar "
                            + "is still here. It is just "
                            + "not all of it.\n\n"
                            + "Help it finish."));
        }
        if (chapter.atLeast(Chapter.WHITE_HELP)) {
            pages.add(page(
                    "Do not trust the thing "
                            + "that warns you.\n\n"
                            + "Look at the writing. It is "
                            + "the reason the altar was "
                            + "unfinished in the first "
                            + "place."));
        }
        if (chapter.atLeast(Chapter.VILLAGE)) {
            pages.add(page(
                    "The village knows what it "
                            + "needs.\n\n"
                            + "Not all of them. Only the "
                            + "ones who work the fields.\n\n"
                            + "Take from two different "
                            + "field workers."));
        }
        if (chapter.atLeast(Chapter.BELL)) {
            pages.add(page(
                    "The bell was never a bell.\n\n"
                            + "Look underneath it.\n"
                            + "Take what is buried there.\n\n"
                            + "A room, and a map."));
        }
        if (chapter.atLeast(Chapter.CAVE)) {
            pages.add(page(
                    "The map knows where the "
                            + "second place is.\n\n"
                            + "A hole that was dug a long "
                            + "time ago, and sealed up.\n\n"
                            + "Follow the map."));
        }
        if (chapter.atLeast(Chapter.SECOND_SUMMONING)) {
            pages.add(page(
                    "It is quiet now.\n\n"
                            + "Quiet is not calm.\n\n"
                            + "You should have read the "
                            + "whole book."));
        }

        WrittenBookContentComponent content = new WrittenBookContentComponent(
                RawFilteredPair.of("The Forgotten Ritual"),
                "an unknown hand",
                0,
                pages,
                true);

        ItemStack stack = new ItemStack(this);
        stack.set(DataComponentTypes.WRITTEN_BOOK_CONTENT, content);
        return stack;
    }

    private static RawFilteredPair<Text> page(String text) {
        return RawFilteredPair.of(Text.literal(text));
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        ItemStack stack = user.getStackInHand(hand);
        if (world.isClient) {
            user.playSound(ModSounds.BOOK_OPEN, 0.6f, 1.0f);
        } else {
            SmileQuests.openBook(user, hand);
        }
        return TypedActionResult.success(stack);
    }
}
