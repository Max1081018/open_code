package dev.thesmile.ai;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.random.Random;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Chat.
 * <p>
 * Not a chatbot, and never a paragraph. A single short line, at most once in
 * hours, when the player is alone in the dark and has already met it. Most of the
 * time there is nothing at all, which is the entire point: a message that turns
 * up while you are playing normally is worse than one that turns up on cue.
 */
public final class SmileChat {
    private static final List<String> LINES = List.of(
            "hello.",
            "still there?",
            "I see you.",
            "nice house.",
            "wrong tunnel.",
            "you came back.",
            "...",
            "don't look.",
            "it's dark in here.",
            "you stopped.",
            "I was waiting.",
            "not yet.",
            "listen.",
            "you closed the door."
    );

    private static final Map<UUID, Long> LAST = new HashMap<>();
    private static final Map<UUID, String> LAST_LINE = new HashMap<>();

    private SmileChat() {
    }

    /**
     * Called when the director rolls something that is not a body. Returns true
     * if something was actually said.
     */
    public static boolean maybeSend(ServerWorld world, ServerPlayerEntity player,
                                    int sightings, long now, @Nullable Random random) {
        Random rng = random == null ? world.getRandom() : random;
        if (player.getEntityWorld().isClient() || player.networkHandler == null) {
            return false;
        }
        Long last = LAST.get(player.getUuid());
        // In game ticks. Between four minutes and about two hours.
        if (last != null && now - last < 4800L + rng.nextInt(20000)) {
            return false;
        }
        if (!SmileSenses.isDark(world, player.getBlockPos())
                || !SmileSenses.isAlone(world, player, 40.0)) {
            return false;
        }
        if (sightings < 1) {
            return false;
        }
        if (rng.nextInt(3) != 0) {
            return false;
        }

        String line = LINES.get(rng.nextInt(LINES.size()));
        player.sendMessage(Text.literal(line), false);
        LAST.put(player.getUuid(), now);
        LAST_LINE.put(player.getUuid(), line);
        return true;
    }

    /** The last line said to this player, for commands and tests. */
    @Nullable
    public static String lastLine(ServerPlayerEntity player) {
        return LAST_LINE.get(player.getUuid());
    }

    public static void clear(ServerPlayerEntity player) {
        LAST.remove(player.getUuid());
        LAST_LINE.remove(player.getUuid());
    }
}
