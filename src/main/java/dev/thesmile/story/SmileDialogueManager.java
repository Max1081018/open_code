package dev.thesmile.story;

import dev.thesmile.ai.Chapter;
import dev.thesmile.ai.SmileDirector;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What they say.
 * <p>
 * Not a chatbot. Every line is short, chosen from what is actually true about
 * this player at this moment, and delivered after a delay - or not at all. White
 * Smile is the one that can talk; Black Smile can only manage one or two words,
 * and it is the one that was trying to help.
 */
public final class SmileDialogueManager {
    private record Line(long due, UUID player, Text text) {
    }

    private static final Map<World, List<Line>> QUEUE = new HashMap<>();

    private SmileDialogueManager() {
    }

    public static void tick(ServerWorld world) {
        List<Line> lines = QUEUE.get(world);
        if (lines == null || lines.isEmpty()) {
            return;
        }
        long now = world.getTime();
        List<Line> due = new ArrayList<>();
        for (Line line : lines) {
            if (line.due() <= now) {
                due.add(line);
            }
        }
        lines.removeAll(due);
        for (Line line : due) {
            ServerPlayerEntity player = world.getServer().getPlayerManager().getPlayer(line.player());
            if (player != null && player.getEntityWorld() == world) {
                player.sendMessage(line.text(), false);
            }
        }
    }

    public static void clear(World world) {
        QUEUE.remove(world);
    }

    public static int pending(World world) {
        List<Line> lines = QUEUE.get(world);
        return lines == null ? 0 : lines.size();
    }

    // ------------------------------------------------------------- white words

    public static void tell(ServerPlayerEntity player, String text) {
        player.sendMessage(Text.literal("<White Smile> " + text).formatted(Formatting.GRAY), false);
    }

    public static void say(ServerWorld world, ServerPlayerEntity player, String text, int delay) {
        List<Line> lines = QUEUE.computeIfAbsent(world, key -> new ArrayList<>());
        if (lines.size() > 12) {
            return;
        }
        lines.add(new Line(world.getTime() + Math.max(1, delay), player.getUuid(),
                Text.literal("<White Smile> " + text).formatted(Formatting.GRAY)));
    }

    public static void blackSay(ServerWorld world, ServerPlayerEntity player, String text, int delay) {
        List<Line> lines = QUEUE.computeIfAbsent(world, key -> new ArrayList<>());
        if (lines.size() > 12) {
            return;
        }
        lines.add(new Line(world.getTime() + Math.max(1, delay), player.getUuid(),
                Text.literal("<Black Smile> " + text).formatted(Formatting.DARK_RED)));
    }

    public static void narrate(ServerWorld world, ServerPlayerEntity player, String text, int delay) {
        List<Line> lines = QUEUE.computeIfAbsent(world, key -> new ArrayList<>());
        if (lines.size() > 12) {
            return;
        }
        lines.add(new Line(world.getTime() + Math.max(1, delay), player.getUuid(),
                Text.literal(text).formatted(Formatting.DARK_GRAY, Formatting.ITALIC)));
    }

    // ---------------------------------------------------------- player talking

    /** Called by the server chat event for each message the player sends. */
    public static void onChat(ServerWorld world, ServerPlayerEntity player, String raw) {
        SmileStory story = SmileDirector.story(player);
        Chapter chapter = Chapter.byId((byte) story.chapter);
        String message = raw.toLowerCase().trim();
        if (message.isEmpty()) {
            return;
        }

        // Black Smile can only manage warnings, and only after the book is found.
        if (chapter.ordinal() > Chapter.BEGINNING.ordinal()
                && chapter.ordinal() < Chapter.WHITE_HELP.ordinal()) {
            if (world.getRandom().nextInt(3) == 0) {
                blackSay(world, player, warning(), 30 + world.getRandom().nextInt(90));
            }
            return;
        }

        if (story.ended || chapter == Chapter.FINAL) {
            if (message.contains("why") || message.contains("what")) {
                narrate(world, player, "It is already done. The book is closed.", 30);
            }
            return;
        }

        if (chapter == Chapter.BETRAYAL && story.betrayal) {
            if (tryEnding(world, player, story, message)) {
                return;
            }
            hostile(world, player, message);
            return;
        }

        if (chapter == Chapter.WHITE_HELP || chapter == Chapter.VILLAGE
                || chapter == Chapter.BELL || chapter == Chapter.CAVE
                || chapter == Chapter.SECOND_SUMMONING) {
            answer(world, player, story, chapter, message);
        }
    }

    private static void answer(ServerWorld world, ServerPlayerEntity player, SmileStory story,
                               Chapter chapter, String message) {
        int silence = world.getRandom().nextInt(6);
        if (silence == 0) {
            return;
        }
        int delay = 20 + world.getRandom().nextInt(120);

        if (message.contains("why") && (message.contains("help") || message.contains("you")
                || message.contains("should"))) {
            say(world, player, "Because I cannot do this alone.", delay);
            return;
        }
        if (message.contains("where")) {
            if (world.getRandom().nextInt(2) == 0) {
                say(world, player, "Close.", delay);
            } else {
                say(world, player, "Not here.", delay);
            }
            return;
        }
        if (message.contains("black") || (message.contains("who") && message.contains("he"))) {
            say(world, player, "He is the one who stopped it. Do not listen to him.", delay);
            return;
        }
        if (message.contains("danger") || message.contains("hurt") || message.contains("kill")) {
            say(world, player, "Not to you.", delay);
            return;
        }
        if (message.contains("follow")) {
            say(world, player, "I have nowhere else to be.", delay);
            return;
        }
        if (message.contains("bell")) {
            say(world, player, "Look under it. It was never a bell.", delay);
            return;
        }
        if (message.contains("village") || message.contains("villager")) {
            say(world, player, "The ones who work the fields. Not all of them.", delay);
            return;
        }
        if (message.contains("cave") || message.contains("map")) {
            if (story.hasCaveTarget()) {
                say(world, player, "The map already knows.", delay);
            } else {
                say(world, player, "Not yet.", delay);
            }
            return;
        }
        if (message.contains("thank")) {
            say(world, player, "Don't.", delay);
            return;
        }
        if (message.contains("trust") || message.contains("lying")) {
            say(world, player, "You can trust me.", delay);
            return;
        }
        if (message.contains("what") && message.contains("need")) {
            say(world, player, need(chapter), delay);
            return;
        }
        if (message.contains("help")) {
            say(world, player, need(chapter), delay);
            return;
        }
        if (message.contains("stop") || message.contains("leave")) {
            if (world.getRandom().nextInt(2) == 0) {
                say(world, player, "No.", delay);
            }
            return;
        }

        if (world.getRandom().nextInt(3) == 0) {
            say(world, player, oneWord(world), delay);
        }
    }

    private static String need(Chapter chapter) {
        return switch (chapter) {
            case WHITE_HELP -> "Pale fragments. The white ones, from under the ground. Three of them.";
            case VILLAGE -> "The ones who work the fields. Only two of them.";
            case BELL -> "The bell, and what is buried under it.";
            case CAVE -> "Go where the map points. There is a room down there.";
            case SECOND_SUMMONING -> "Nothing. Not any more.";
            default -> "Wait.";
        };
    }

    private static String oneWord(ServerWorld world) {
        String[] words = {"...", "Listen.", "Later.", "No.", "Stay.", "Don't."};
        return words[world.getRandom().nextInt(words.length)];
    }

    private static String warning() {
        String[] words = {"NO.", "STOP.", "WRONG.", "HE LIES.", "DON'T.", "TOO LATE.", "BEHIND YOU."};
        return words[(int) (System.nanoTime() & 7) % words.length];
    }

    private static void hostile(ServerWorld world, ServerPlayerEntity player, String message) {
        int delay = 10 + world.getRandom().nextInt(40);
        if (message.contains("why")) {
            say(world, player, "You already did.", delay);
            return;
        }
        if (message.contains("stop") || message.contains("leave")) {
            say(world, player, "No.", delay);
            return;
        }
        if (message.contains("black") || message.contains("help")) {
            say(world, player, "He is too late.", delay);
            return;
        }
        if (message.contains("trust") || message.contains("sorry")) {
            say(world, player, "You should have read the whole book.", delay);
            return;
        }
        if (world.getRandom().nextInt(3) == 0) {
            say(world, player, oneWord(world), delay);
        }
    }

    private static boolean tryEnding(ServerWorld world, ServerPlayerEntity player,
                                     SmileStory story, String message) {
        int ending = 0;
        if (message.contains("separate") || message.contains("apart")
                || message.contains("put them back")) {
            ending = 1;
        } else if (message.contains("kill it") || message.contains("stop it")
                || message.contains("help me") || message.contains("black")) {
            ending = 2;
        } else if (message.contains("join") || message.contains("stay with")
                || message.contains("trust")) {
            ending = 3;
        } else if (message.contains("third") || message.contains("neither")
                || message.contains("both of them")) {
            ending = 4;
        }
        if (ending == 0) {
            return false;
        }
        SmileChapterManager.ending(world, player, ending);
        return true;
    }

    /** A line said once, ever, at the moment it becomes true. */
    public static void proactive(ServerWorld world, ServerPlayerEntity player,
                                 String key, String text, int delay) {
        SmileStory story = SmileDirector.story(player);
        if (story.saidBefore(key)) {
            return;
        }
        story.markSaid(key);
        say(world, player, text, delay);
    }
}
