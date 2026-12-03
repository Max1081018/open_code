package dev.thesmile.net;

import net.minecraft.network.packet.s2c.play.OpenWrittenBookS2CPacket;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;

/**
 * Opens the normal Minecraft book screen on the client.
 * <p>
 * The client's {@code onOpenWrittenBook} handler reads the written book component
 * from the stack in the given hand, so the server only has to say which hand and
 * how many pages the player has earned. The test harness has a player with no
 * connection at all, so this is a no-op there rather than an exception.
 */
public final class OpenBookBridge {
    private OpenBookBridge() {
    }

    public static void open(ServerPlayerEntity player, Hand hand) {
        if (player.networkHandler == null) {
            return;
        }
        player.networkHandler.sendPacket(new OpenWrittenBookS2CPacket(hand));
    }
}
