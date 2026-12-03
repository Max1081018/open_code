package dev.thesmile.item;

import dev.thesmile.ai.Chapter;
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
 * the stack carries the normal book component. The pages grow as the story does,
 * so opening the book later in the story adds pages the player could not have
 * read at the start, and nothing in it ever tells the whole truth at once.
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
        pages.add(page("Two were born from the same silence."));
        pages.add(page("One remembers.\n\nOne desires."));
        pages.add(page("Do not complete what was never meant to exist."));
        pages.add(page("Find the things that were buried beneath the ordinary world."));
        pages.add(page(
                "The ritual:\n\n"
                        + "- Sealed Ash\n"
                        + "- Forgotten Bone\n"
                        + "- Pale Fragment\n"
                        + "- Bound Essence\n"
                        + "- Ritual Thread\n"
                        + "- Hollow Relic\n\n"
                        + "Place them at an altar. Not on the surface.\n"
                        + "Something was separated once, and it must be put back together "
                        + "long enough to be seen."));

        Chapter chapter = Chapter.byId((byte) story.chapter);
        if (chapter.atLeast(Chapter.RITUAL)) {
            pages.add(page("I was not one thing. There were two of us in one body."));
        }
        if (chapter.atLeast(Chapter.FIRST_SUMMONING)) {
            pages.add(page(
                    "It worked, but it was not finished.\n\n"
                            + "The white one is weak. It cannot stay.\n"
                            + "Help it finish what it started and it will remember you."));
        }
        if (chapter.atLeast(Chapter.WHITE_HELP)) {
            pages.add(page(
                    "Do not trust the black one.\n\n"
                            + "It was the one who stopped me.\n"
                            + "It will try to stop you too."));
        }
        if (chapter.atLeast(Chapter.VILLAGE)) {
            pages.add(page(
                    "The village knows what I need.\n\n"
                            + "Not all of them. Only some.\n"
                            + "The ones who work the fields."));
        }
        if (chapter.atLeast(Chapter.BELL)) {
            pages.add(page(
                    "The bell was never a bell.\n\n"
                            + "Look under it. Take what is buried there."));
        }
        if (chapter.atLeast(Chapter.CAVE)) {
            pages.add(page(
                    "The map knows where the second place is.\n\n"
                            + "A hole that was dug for this a long time ago."));
        }
        if (chapter.atLeast(Chapter.SECOND_SUMMONING) || chapter.atLeast(Chapter.BETRAYAL)) {
            pages.add(page("It is not the same now. Neither am I."));
            pages.add(page("You should have read the whole book."));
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
        if (!world.isClient) {
            SmileQuests.openBook(user, hand);
        }
        return TypedActionResult.success(stack);
    }
}
