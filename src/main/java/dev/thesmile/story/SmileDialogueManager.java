package dev.thesmile.story;

import dev.thesmile.SmileConfig;
import dev.thesmile.ai.SmileDirector;
import dev.thesmile.dialogue.DialogueEngine;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.registry.ModSounds;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * How the voices reach the player.
 * <p>
 * Everything spoken goes through one small queue per world, so lines arrive
 * after a pause and in pieces rather than all at once. White Smile speaks in
 * grey chat with a soft whisper at its own position. Black Smile only ever has
 * one or two words; they come in dark red, on screen as well as in chat, with a
 * low voice from wherever it is standing. The narrator is italic and has no
 * sound at all.
 */
public final class SmileDialogueManager {
    public enum Voice { WHITE, BLACK, NARRATOR }

    private record Line(long due, UUID player, Voice voice, String text) {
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
            if (player == null) {
                player = SmileDirector.offlineTestPlayer(line.player());
            }
            if (player != null && player.getEntityWorld() == world) {
                deliver(world, player, line.voice(), line.text());
            }
        }
    }

    private static void deliver(ServerWorld world, ServerPlayerEntity player, Voice voice, String text) {
        SmileStory story = SmileDirector.story(player);
        story.lastLine = voice.name() + ": " + text;
        switch (voice) {
            case WHITE -> {
                player.sendMessage(Text.literal("White Smile: ").formatted(Formatting.WHITE)
                        .append(Text.literal(text).formatted(Formatting.GRAY)), false);
                WhiteSmileEntity white = DialogueEngine.nearestWhite(world, player);
                if (white != null && !text.equals("...")) {
                    world.playSound(null, white.getX(), white.getEyeY(), white.getZ(), ModSounds.WHITE_WHISPER,
                            SoundCategory.HOSTILE, 0.45f * SmileConfig.INSTANCE.volume,
                            0.95f + world.getRandom().nextFloat() * 0.1f);
                }
            }
            case BLACK -> {
                Text word = Text.literal(text).formatted(Formatting.DARK_RED, Formatting.BOLD);
                player.sendMessage(Text.literal("? ").formatted(Formatting.DARK_GRAY).append(word), false);
                player.sendMessage(word, true);
                SmileEntity black = DialogueEngine.nearestBlack(world, player);
                double x = black != null ? black.getX() : player.getX();
                double y = black != null ? black.getEyeY() : player.getEyeY();
                double z = black != null ? black.getZ() : player.getZ();
                world.playSound(null, x, y, z, ModSounds.BLACK_VOCAL, SoundCategory.HOSTILE,
                        0.8f * SmileConfig.INSTANCE.volume, 0.9f);
                story.black.lastSpokeAt = world.getTime();
            }
            case NARRATOR -> player.sendMessage(Text.literal(text)
                    .formatted(Formatting.DARK_GRAY, Formatting.ITALIC), false);
        }
    }

    private static void queue(ServerWorld world, ServerPlayerEntity player, Voice voice, String text, int delay) {
        List<Line> lines = QUEUE.computeIfAbsent(world, key -> new ArrayList<>());
        if (lines.size() > 24) {
            return;
        }
        lines.add(new Line(world.getTime() + Math.max(1, delay), player.getUuid(), voice, text));
    }

    public static void clear(World world) {
        QUEUE.remove(world);
    }

    public static int pending(World world) {
        List<Line> lines = QUEUE.get(world);
        return lines == null ? 0 : lines.size();
    }

    // ---------------------------------------------------------------- voices

    /** One White Smile line. */
    public static void say(ServerWorld world, ServerPlayerEntity player, String text, int delay) {
        queue(world, player, Voice.WHITE, text, delay);
    }

    /** A White Smile line in pieces, each after a pause that fits the one before it. */
    public static void whiteParts(ServerWorld world, ServerPlayerEntity player, String[] parts, int delay) {
        int at = delay;
        for (String part : parts) {
            String text = part.trim();
            if (text.isEmpty()) {
                continue;
            }
            queue(world, player, Voice.WHITE, text, at);
            at += text.equals("...") ? 50 : 22 + text.length() * 2;
        }
    }

    /** One or two words from Black Smile. */
    public static void blackSay(ServerWorld world, ServerPlayerEntity player, String word, int delay) {
        queue(world, player, Voice.BLACK, word, delay);
    }

    public static void narrate(ServerWorld world, ServerPlayerEntity player, String text, int delay) {
        queue(world, player, Voice.NARRATOR, text, delay);
    }

    /** Normal chat, routed to whoever is close enough to hear it. */
    public static void onChat(ServerWorld world, ServerPlayerEntity player, String raw) {
        remember(world, player, raw);
        DialogueEngine.onChat(world, player, raw);
    }

    /**
     * White Smile keeps what the player says near it, word for word, when it is
     * the kind of thing worth saying back to them later.
     */
    static void remember(ServerWorld world, ServerPlayerEntity player, String raw) {
        String text = raw.trim();
        if (text.length() < 6 || text.length() > 64 || text.split("\\s+").length < 2) {
            return;
        }
        boolean near = !world.getEntitiesByClass(dev.thesmile.entity.WhiteSmileEntity.class,
                player.getBoundingBox().expand(dev.thesmile.dialogue.DialogueEngine.HEARING),
                net.minecraft.entity.Entity::isAlive).isEmpty();
        if (!near) {
            return;
        }
        SmileStory story = SmileDirector.story(player);
        story.white.quotes.remove(text);
        story.white.quotes.add(text);
        while (story.white.quotes.size() > 12) {
            story.white.quotes.remove(0);
        }
    }
}
