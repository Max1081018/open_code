package dev.thesmile.dialogue;

import dev.thesmile.ai.Chapter;
import dev.thesmile.ai.SmileDirector;
import dev.thesmile.ai.SmileSenses;
import dev.thesmile.entity.Gesture;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.story.SmileDialogueManager;
import dev.thesmile.story.SmileStory;
import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Talking to White Smile.
 * <p>
 * The player types in normal chat. If White Smile is close enough to hear, the
 * message is classified ({@link IntentClassifier}), and an answer is chosen from
 * {@link DialogueBank} by what is true about this player right now: the
 * chapter, what it has already claimed, how many times this was asked, how it
 * feels about the player, and whether Black Smile is nearby. Its answers arrive
 * after a pause, in pieces, and sometimes not at all. Everything it says and
 * every question it has asked is remembered in the save.
 */
public final class DialogueEngine {
    /** How far away it can hear the player. */
    public static final double HEARING = 28.0;
    /** A question waits for an answer for two minutes. */
    private static final long PENDING_TIMEOUT = 2400L;

    private DialogueEngine() {
    }

    /** The result of one exchange, for tests. */
    public record Reply(Intent intent, @Nullable DialogueLine line, String outcome) {
    }

    public static Reply onChat(ServerWorld world, ServerPlayerEntity player, String text) {
        SmileStory story = SmileDirector.story(player);
        Chapter chapter = Chapter.byId(story.chapter);
        Era era = Era.of(chapter, story.betrayal);
        Intent intent = IntentClassifier.classify(text);
        if (era == Era.NONE) {
            return new Reply(intent, null, "nobody to hear");
        }
        WhiteSmileEntity white = nearestWhite(world, player);
        if (white == null) {
            return new Reply(intent, null, "not in earshot");
        }
        SmileStory.WhiteMemory memory = story.white;
        memory.conversations++;
        memory.lastSpokeAt = world.getTime();
        int asked = memory.asked.merge(intent.name(), 1, Integer::sum);
        white.faceTowards(player.getEyePos());

        // An answer to the question it asked last takes priority over everything.
        if ((intent == Intent.AGREE || intent == Intent.REFUSE) && !memory.pending.isEmpty()
                && world.getTime() - memory.pendingAt < PENDING_TIMEOUT) {
            String question = memory.pending;
            memory.pending = "";
            return answerPending(world, player, white, story, question, intent == Intent.AGREE);
        }

        boolean blackNearby = nearestBlack(world, player) != null;
        DialogueContext context = new DialogueContext(story, chapter, era, intent, asked, blackNearby,
                !world.isDay(), SmileSenses.isUnderground(world, player.getBlockPos()));

        // Silence is an answer. It gets more common the more you push.
        Random random = world.getRandom();
        float silence = 0.06f;
        if (asked >= 4) {
            silence += 0.25f;
        }
        if (era == Era.TRUTH) {
            silence += 0.2f;
        }
        if (blackNearby && era == Era.SPECTRAL) {
            silence += 0.15f;
        }
        if (intent != Intent.UNKNOWN && asked == 1) {
            silence *= 0.3f;
        }
        if (random.nextFloat() < silence) {
            white.gesture(Gesture.HEAD_TILT);
            return new Reply(intent, null, "silence");
        }

        DialogueLine line = pick(context, DialogueBank.answers(), intent, null, random);
        if (line == null) {
            line = pick(context, DialogueBank.answers(), Intent.UNKNOWN, null, random);
        }
        if (line == null) {
            white.gesture(Gesture.HEAD_TILT);
            return new Reply(intent, null, "no line");
        }
        deliver(world, player, white, story, line, 30 + random.nextInt(30));

        // Black Smile does not let some things go unanswered.
        SmileEntity black = nearestBlack(world, player);
        if (black != null && (intent == Intent.WHO_BLACK || intent == Intent.TRUST || intent == Intent.DANGEROUS)
                && era != Era.TRUTH && random.nextFloat() < 0.6f) {
            black.brain().interrupt(world, player, "HE LIES", 60 + random.nextInt(40));
        }
        return new Reply(intent, line, "answered");
    }

    /** Something it says without being asked. Returns false if it had nothing to say. */
    public static boolean speak(ServerWorld world, ServerPlayerEntity player, String topic, int delay) {
        SmileStory story = SmileDirector.story(player);
        Chapter chapter = Chapter.byId(story.chapter);
        Era era = Era.of(chapter, story.betrayal);
        if (era == Era.NONE) {
            return false;
        }
        DialogueContext context = new DialogueContext(story, chapter, era, Intent.UNKNOWN, 0,
                nearestBlack(world, player) != null, !world.isDay(),
                SmileSenses.isUnderground(world, player.getBlockPos()));
        DialogueLine line = pick(context, DialogueBank.topics(), null, topic, world.getRandom());
        if (line == null) {
            return false;
        }
        deliver(world, player, nearestWhite(world, player), story, line, delay);
        return true;
    }

    private static Reply answerPending(ServerWorld world, ServerPlayerEntity player, WhiteSmileEntity white,
                                       SmileStory story, String question, boolean agreed) {
        SmileStory.WhiteMemory memory = story.white;
        if (agreed) {
            memory.agreements++;
            memory.rapport = MathHelper.clamp(memory.rapport + 0.1f, -1.0f, 1.0f);
        } else {
            memory.refusals++;
            memory.rapport = MathHelper.clamp(memory.rapport - 0.08f, -1.0f, 1.0f);
        }
        String[] parts = switch (question) {
            case "fetch_fragments" -> agreed
                    ? new String[]{"Thank you.", "They're pale, like me. In old stone, deep down."}
                    : new String[]{"Oh.", "Then I'll stay like this.", "...", "I'll ask again later."};
            case "follow_home" -> agreed
                    ? new String[]{"Walk. I'll follow you.", "Don't go too fast."}
                    : new String[]{"Why not?", "...", "It doesn't matter. I'll find it anyway."};
            case "village_ok" -> agreed
                    ? new String[]{"Thank you. Gently.", "Use the thread. Not your sword."}
                    : new String[]{"It's the only way I can be whole.", "Please."};
            case "give_book" -> agreed
                    ? new String[]{"Then give it to me.", "Hold it out. I'll take it from your hand."}
                    : new String[]{"You'll give it to me eventually."};
            default -> agreed ? new String[]{"Good."} : new String[]{"..."};
        };
        if (!agreed) {
            white.gesture(Gesture.HEAD_TILT);
        } else if (story.white.rapport > 0.0f) {
            white.gesture(Gesture.WAVE);
        }
        SmileDialogueManager.whiteParts(world, player, parts, 30);
        return new Reply(agreed ? Intent.AGREE : Intent.REFUSE, null, (agreed ? "agreed " : "refused ") + question);
    }

    private static void deliver(ServerWorld world, ServerPlayerEntity player, @Nullable WhiteSmileEntity white,
                                SmileStory story, DialogueLine line, int delay) {
        SmileStory.WhiteMemory memory = story.white;
        memory.lastLineId = line.id();
        if (!memory.spoken.contains(line.id())) {
            memory.spoken.add(line.id());
            while (memory.spoken.size() > 200) {
                memory.spoken.remove(0);
            }
        }
        if (line.claims() != null) {
            memory.claims.add(line.claims());
        }
        if (line.asks() != null) {
            memory.pending = line.asks();
            memory.pendingAt = world.getTime();
        }
        memory.rapport = MathHelper.clamp(memory.rapport + line.rapport(), -1.0f, 1.0f);
        if (white != null && line.asks() != null) {
            white.gesture(Gesture.PLEAD);
        }
        SmileDialogueManager.whiteParts(world, player, line.parts(), delay);
    }

    @Nullable
    static DialogueLine pick(DialogueContext context, List<DialogueLine> lines, @Nullable Intent intent,
                             @Nullable String topic, Random random) {
        List<DialogueLine> options = new ArrayList<>();
        int total = 0;
        String last = context.white().lastLineId;
        for (DialogueLine line : lines) {
            if (intent != null && line.intent() != intent) {
                continue;
            }
            if (topic != null && !topic.equals(line.topic())) {
                continue;
            }
            if (!line.fits(context)) {
                continue;
            }
            options.add(line);
            total += line.weight;
        }
        if (options.isEmpty()) {
            return null;
        }
        // Never the same thing twice in a row if there is anything else to say.
        if (options.size() > 1) {
            options.removeIf(line -> line.id().equals(last));
            total = 0;
            for (DialogueLine line : options) {
                total += line.weight;
            }
        }
        int roll = random.nextInt(Math.max(1, total));
        for (DialogueLine line : options) {
            roll -= line.weight;
            if (roll < 0) {
                return line;
            }
        }
        return options.get(options.size() - 1);
    }

    @Nullable
    public static WhiteSmileEntity nearestWhite(ServerWorld world, ServerPlayerEntity player) {
        WhiteSmileEntity best = null;
        double bestDistance = HEARING * HEARING;
        for (WhiteSmileEntity white : world.getEntitiesByClass(WhiteSmileEntity.class,
                player.getBoundingBox().expand(HEARING), Entity::isAlive)) {
            double distance = white.squaredDistanceTo(player);
            if (!white.isLeaving() && distance < bestDistance) {
                best = white;
                bestDistance = distance;
            }
        }
        return best;
    }

    @Nullable
    public static SmileEntity nearestBlack(ServerWorld world, ServerPlayerEntity player) {
        SmileEntity best = null;
        double bestDistance = 24.0 * 24.0;
        for (SmileEntity black : world.getEntitiesByClass(SmileEntity.class,
                player.getBoundingBox().expand(24.0), Entity::isAlive)) {
            double distance = black.squaredDistanceTo(player);
            if (!black.isLeaving() && distance < bestDistance) {
                best = black;
                bestDistance = distance;
            }
        }
        return best;
    }
}
