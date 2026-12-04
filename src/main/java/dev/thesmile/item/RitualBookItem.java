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
import net.minecraft.text.MutableText;
import net.minecraft.text.RawFilteredPair;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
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
                        + "It is easy. That is "
                        + "the problem with it.\n\n"
                        + "Read every page before "
                        + "you start."));
        pages.add(page(
                "WHAT YOU NEED\n\n"
                        + "To offer:\n"
                        + " " + COAL + " 3 coal\n"
                        + " " + IRON + " 2 raw iron\n"
                        + " " + COPPER + " 2 raw copper\n"
                        + " " + COBBLE + " 4 cobblestone\n\n"
                        + "To build:\n"
                        + " " + ALTAR + " 1 ritual altar\n"
                        + " " + STONE + " 4 ritual stones"));
        pages.add(page(
                "HOW TO MAKE THEM\n"
                        + "Ritual stones (x2):\n"
                        + CRAFT_STONE + "\n\n"
                        + "Ritual altar:\n"
                        + CRAFT_ALTAR + "\n\n\n\n\n\n"
                        + "Make the stones twice."));
        pages.add(page(
                "ALL TOGETHER\n\n"
                        + " " + COBBLE + " 14 cobblestone\n"
                        + " " + COAL + "  5 coal\n"
                        + " " + IRON + "  3 raw iron\n"
                        + " " + COPPER + "  2 raw copper\n\n"
                        + "A stone pickaxe and a "
                        + "short walk into any "
                        + "cave or cliff is enough.\n\n"
                        + "Charcoal counts as coal."));
        pages.add(page(
                "WHERE THEY GO\n"
                        + CIRCLE_ABOVE + "\n\n\n\n\n\n\n\n\n\n\n"
                        + ALTAR + " altar in the middle.\n"
                        + "X = leave it empty."));
        pages.add(page(
                "HOW IT LOOKS\n"
                        + CIRCLE_VIEW + "\n\n\n\n\n\n\n\n\n"
                        + "Put the altar down.\n"
                        + "Walk 2 blocks out each\n"
                        + "way and put a stone.\n"
                        + "All on the same floor."));
        pages.add(page(
                "THE OFFERING\n\n"
                        + "Hold the coal.\n"
                        + "Right click the altar.\n"
                        + "It takes what it needs.\n\n"
                        + "Then the iron, the "
                        + "copper, the stone.\n\n"
                        + "It tells you what is "
                        + "still missing.\n\n"
                        + "When it is full, watch."));
        pages.add(page(
                "IF NOTHING HAPPENS\n\n"
                        + "- four stones near it?\n"
                        + "  (click the altar: it "
                        + "marks where they go)\n"
                        + "- holding something it "
                        + "asked for?\n"
                        + "- read this book first? "
                        + "It only listens after.\n\n"
                        + "The answer is written "
                        + "above your hotbar."));
        pages.add(page(
                "A last note\n\n"
                        + "The book is not lost "
                        + "if you die with it.\n"
                        + "It comes back.\n\n"
                        + "It always comes back."));
        // The page somebody tore out in a hurry: only the corner is left.
        pages.add(tornPage());
        // And the one after it is gone completely: a stub along the spine.
        pages.add(rippedStub());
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
                            + "Follow the map.\n\n"
                            + "There: the altar again, "
                            + "the circle again, and "
                            + "what the village gave you, "
                            + "two essence and one ash."));
        }
        if (chapter.atLeast(Chapter.SECOND_SUMMONING)) {
            pages.add(page(
                    "It is quiet now.\n\n"
                            + "Quiet is not calm.\n\n"
                            + "You should have read the "
                            + "whole book."));
        }
        if (chapter.atLeast(Chapter.TRUTH)) {
            pages.add(page(
                    "(another hand)\n\n"
                            + "Three pages. The dark one "
                            + "knows where. Let it lead.\n\n"
                            + "Bring them to the altar "
                            + "with a relic and two ash, "
                            + "and it closes.\n\n"
                            + "Or give him the book. "
                            + "He will ask."));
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

    // Pictures are glyphs in the mod's own book font (tools/build_book_pictures.py).
    private static final Identifier PICTURES = Identifier.of("thesmile", "book");
    private static final String CIRCLE_ABOVE = "\ue000";
    private static final String CIRCLE_VIEW = "\ue001";
    private static final String CRAFT_STONE = "\ue002";
    private static final String CRAFT_ALTAR = "\ue003";
    private static final String COAL = "\ue010";
    private static final String IRON = "\ue011";
    private static final String COPPER = "\ue012";
    private static final String COBBLE = "\ue013";
    private static final String ALTAR = "\ue014";
    private static final String STONE = "\ue015";

    /**
     * A page of plain text in which every picture character is drawn from the
     * book font, untinted (the book screen would otherwise ink it black).
     */
    private static RawFilteredPair<Text> page(String text) {
        MutableText out = Text.empty();
        StringBuilder run = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\ue000' && c <= '\ue0ff') {
                if (!run.isEmpty()) {
                    out.append(Text.literal(run.toString()));
                    run.setLength(0);
                }
                out.append(Text.literal(String.valueOf(c))
                        .styled(style -> style.withFont(PICTURES).withColor(0xFFFFFF)));
            } else {
                run.append(c);
            }
        }
        if (!run.isEmpty()) {
            out.append(Text.literal(run.toString()));
        }
        return RawFilteredPair.of(out);
    }

    /** The top corner of a page, torn diagonally; three words survive. */
    private static RawFilteredPair<Text> tornPage() {
        MutableText text = Text.empty();
        text.append(Text.literal("whatever it says\n").formatted(Formatting.DARK_GRAY));
        text.append(Text.literal("when it is whole,\n").formatted(Formatting.DARK_GRAY));
        text.append(Text.literal("do not\n\n").formatted(Formatting.DARK_GRAY));
        text.append(Text.literal("be careful-\n").formatted(Formatting.DARK_RED, Formatting.BOLD));
        text.append(Text.literal("\n"));
        text.append(Text.literal("\\/\\/\\/\\/\\/\\/\\/\\/\\\n").formatted(Formatting.GRAY));
        text.append(Text.literal(" \\/  \\/\\/  \\/  \\/\n").formatted(Formatting.GRAY));
        text.append(Text.literal("\n\n\n\n\n").formatted(Formatting.GRAY));
        return RawFilteredPair.of(text);
    }

    /**
     * A page ripped out at the spine. What is left is a ragged strip with the
     * first letters of each line still on it.
     */
    private static RawFilteredPair<Text> rippedStub() {
        String[] stub = {
                "th|", "it /", "wh\\", "he|", "no /", "ne\\", "ru|",
                "do /", "it\\", "th|", "be /", "|", "\\", "/"};
        MutableText text = Text.empty();
        for (int i = 0; i < stub.length; i++) {
            String line = stub[i];
            int edge = Math.max(0, line.length() - 1);
            text.append(Text.literal(line.substring(0, edge)).formatted(Formatting.DARK_GRAY));
            text.append(Text.literal(line.substring(edge) + "\n").formatted(Formatting.GRAY));
        }
        return RawFilteredPair.of(text);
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
