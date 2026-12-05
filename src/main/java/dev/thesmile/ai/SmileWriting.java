package dev.thesmile.ai;

import dev.thesmile.ai.SmileSigns.Voice;
import dev.thesmile.story.SmileStory;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What they write, and when they answer.
 * <p>
 * Neither of them ever speaks: everything they have to say is left on a sign,
 * for the player to find. No language model and nothing that pretends to be
 * one: a short list of lines each, picked by what is actually true about this
 * player (how many days they have been here, what they last killed, whether
 * they sleep, where they died), and a handful of plain keyword rules for the
 * rare times one of them answers something typed in chat.
 * <p>
 * Black Smile writes in red capitals, a few words at a time, and only ever to
 * warn. White Smile writes in small letters, friendly, and wrong.
 */
public final class SmileWriting {
    /** At most one sign every this many ticks, from either of them (about seven minutes). */
    public static final long SIGN_GAP = 20L * 60L * 7L;
    /** At most one answer to chat every this many ticks (fifteen minutes). */
    public static final long REPLY_GAP = 20L * 60L * 15L;

    private SmileWriting() {
    }

    /** A line for Black Smile to leave somewhere the player will find it. */
    public static String blackLine(SmileStory story, ServerPlayerEntity player, Random random, boolean underground) {
        HorrorStage stage = HorrorStage.of(story);
        List<String> lines = new ArrayList<>();
        if (!stage.atLeast(HorrorStage.WARNINGS)) {
            lines.add("I SEE YOU");
            lines.add("DAY " + story.daysLived);
            lines.add("YOU ARE NOT ALONE HERE");
        } else if (!story.whiteArrived) {
            // The days before the white one comes: it tries to tell you.
            lines.add("IT IS COMING");
            lines.add("DON'T LET IT IN");
            lines.add("NOT SAFE AT NIGHT");
            lines.add("STAY IN THE LIGHT");
        } else {
            lines.add("IT KNOWS YOUR BED");
            lines.add("STAY IN THE LIGHT");
            lines.add("DON'T LOOK AT IT");
            lines.add("IT LIES");
            lines.add("NOT SAFE");
            if (stage.atLeast(HorrorStage.STALKING)) {
                lines.add("IT IS BEHIND YOU");
                lines.add("RUN");
            }
        }
        if (underground) {
            lines.add("NOT DEEPER");
        }
        if (story.sleeps > 0) {
            lines.add("I WATCHED YOU SLEEP");
        }
        return pick(story, lines, random);
    }

    /** A line for White Smile. Only once it has arrived. */
    public static String whiteLine(SmileStory story, ServerPlayerEntity player, Random random) {
        HorrorStage stage = HorrorStage.of(story);
        String name = player.getName().getString().toLowerCase(Locale.ROOT);
        List<String> lines = new ArrayList<>();
        lines.add("hi " + name);
        lines.add("i found you");
        lines.add("can i come in");
        lines.add("i like your house");
        lines.add("don't listen to him");
        lines.add("day " + story.daysLived + ". still here");
        if (story.sleeps >= 2) {
            lines.add("you sleep a lot");
            lines.add("i was in your bed");
        }
        if (!story.lastKilled.isEmpty()) {
            lines.add("why did you kill the " + story.lastKilled);
        }
        if (story.deepest < 0) {
            lines.add("i saw you down there");
        }
        if (story.deaths > 0) {
            lines.add("does it hurt to die");
        }
        if (story.hasChest) {
            lines.add("i went through your chest");
        }
        if (story.recentEncounters.contains("ECHO_STEPS")) {
            lines.add("why did you stop walking");
        }
        if (story.recentEncounters.contains("AT_THE_DOOR")) {
            lines.add("i waited for you");
        }
        if (jumpy(story)) {
            lines.add("you scare easy");
        }
        if (stage.atLeast(HorrorStage.CLOSER)) {
            lines.add("let me in");
            lines.add("you left the door open");
            lines.add("turn around");
        }
        if (stage.atLeast(HorrorStage.STALKING)) {
            lines.add("i am right behind you");
            lines.add("don't turn the lights off");
        }
        return pick(story, lines, random);
    }

    /** Something has made them jump more often than not. */
    static boolean jumpy(SmileStory story) {
        for (float value : story.reactions.values()) {
            if (value > 0.7f) {
                return true;
            }
        }
        return false;
    }

    /** Never the same line twice in a row of a dozen. */
    private static String pick(SmileStory story, List<String> lines, Random random) {
        List<String> fresh = new ArrayList<>();
        for (String line : lines) {
            if (!story.written.contains(line)) {
                fresh.add(line);
            }
        }
        List<String> from = fresh.isEmpty() ? lines : fresh;
        return from.get(random.nextInt(from.size()));
    }

    /** Is the next sign allowed yet? Signs are rare; that is what makes them land. */
    public static boolean signAllowed(SmileStory story, long now) {
        return now - story.lastSignAt >= SIGN_GAP;
    }

    /**
     * Leaves a sign by the player, out of their sight, and remembers it.
     * Returns where it went, or null.
     */
    @Nullable
    public static BlockPos leave(ServerWorld world, ServerPlayerEntity player, SmileStory story, Voice voice,
                                 String line, int radius) {
        BlockPos at = SmileSigns.placeHidden(world, player, world.getRandom(), radius, voice, line);
        if (at != null) {
            noteSign(story, line, world.getTime());
        }
        return at;
    }

    /** A sign at a known spot (the bed, a death), facing where the player will come from. */
    @Nullable
    public static BlockPos leaveAt(ServerWorld world, BlockPos place, Vec3d facing, SmileStory story, Voice voice,
                                   String line) {
        BlockPos at = SmileSigns.placeAtPlace(world, place, facing, world.getRandom(), voice, line);
        if (at != null) {
            noteSign(story, line, world.getTime());
        }
        return at;
    }

    private static void noteSign(SmileStory story, String line, long now) {
        story.lastSignAt = now;
        story.noteWritten(line);
    }

    // ------------------------------------------------------------ chat

    /**
     * The player typed something. It is always remembered, but only sometimes
     * answered, never at once, and never in chat: a minute or two later there
     * is a sign somewhere near them. Returns true if an answer was scheduled.
     */
    public static boolean heard(ServerWorld world, ServerPlayerEntity player, SmileStory story, String text) {
        String said = text.trim();
        if (said.isEmpty()) {
            return false;
        }
        story.noteHeard(said);
        HorrorStage stage = HorrorStage.of(story);
        long now = world.getTime();
        if (!stage.atLeast(HorrorStage.ENVIRONMENT) || !story.replyText.isEmpty()
                || now - story.lastReplyAt < REPLY_GAP) {
            return false;
        }
        Random random = world.getRandom();
        int chance = stage.atLeast(HorrorStage.ARRIVAL) ? 40 : 25;
        if (random.nextInt(100) >= chance) {
            return false;
        }
        boolean white = story.whiteArrived && random.nextInt(10) < 7;
        String answer = answer(said, white, player.getName().getString(), random);
        story.replyText = answer;
        story.replyFrom = white ? "white" : "black";
        story.replyAt = now + 20L * (40 + random.nextInt(80));
        story.lastReplyAt = now;
        return true;
    }

    /** Leaves the scheduled answer, if it is time. Called once a second. */
    public static void tickReply(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        if (story.replyText.isEmpty() || world.getTime() < story.replyAt) {
            return;
        }
        Voice voice = "white".equals(story.replyFrom) ? Voice.WHITE : Voice.BLACK;
        if (leave(world, player, story, voice, story.replyText, 10) != null
                || world.getTime() - story.replyAt > 20L * 60L * 5L) {
            // Written, or there was nowhere to put it for five minutes: let it go.
            story.replyText = "";
        }
    }

    /** Plain keyword rules. Anything else is said back to the player in their own words. */
    public static String answer(String said, boolean white, String name, Random random) {
        String s = " " + said.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9' ]", " ") + " ";
        String lower = name.toLowerCase(Locale.ROOT);
        if (has(s, "hi", "hello", "hey", "yo", "sup")) {
            return white ? "hi " + lower : "DON'T ANSWER IT";
        }
        if (has(s, "who", "what are you", "what is that", "whats that")) {
            return white ? "your friend" : "I KEEP IT OUT";
        }
        if (has(s, "where")) {
            return white ? "closer than you think" : "BEHIND YOU";
        }
        if (has(s, "help", "save me", "please")) {
            return white ? "i can help. let me in" : "STAY IN THE LIGHT";
        }
        if (has(s, "go away", "leave", "stop", "get out")) {
            return white ? "no" : "I CAN'T";
        }
        if (has(s, "why")) {
            return white ? "because you let me" : "IT WANTS YOU";
        }
        if (has(s, "sorry")) {
            return white ? "i forgive you" : "TOO LATE";
        }
        if (has(s, "kill", "die", "hate", "fight")) {
            return white ? "you can't" : "YOU CAN'T KILL IT";
        }
        if (has(s, "friend", "love", "like you")) {
            return white ? "forever" : "IT IS NOT YOUR FRIEND";
        }
        if (has(s, "scared", "afraid", "creepy", "scary")) {
            return white ? "don't be" : "GOOD";
        }
        if (has(s, "smile", "black", "white", "herobrine", "entity")) {
            return white ? ":)" : "DON'T SAY IT";
        }
        // Your own words, back at you. It was listening.
        String echo = said.trim();
        if (echo.length() > 52) {
            echo = echo.substring(0, 52);
        }
        return white ? "\"" + echo + "\"" : "I HEARD YOU";
    }

    private static boolean has(String text, String... words) {
        for (String word : words) {
            if (text.contains(" " + word + " ")) {
                return true;
            }
        }
        return false;
    }
}
