package dev.thesmile.net;

import dev.thesmile.TheSmile;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

/**
 * Server -> client: how much of a presence there is right now.
 * <p>
 * The client is told a single number between 0 and 1, plus a short glitch timer.
 * It is never told which state it is in, where it is, or whether the thing it is
 * about to feel is actually there.
 */
public record PresencePayload(float presence, int glitchTicks, boolean near) implements CustomPayload {
    public static final CustomPayload.Id<PresencePayload> ID =
            new CustomPayload.Id<>(TheSmile.id("presence"));

    public static final PacketCodec<RegistryByteBuf, PresencePayload> CODEC = PacketCodec.tuple(
            PacketCodecs.FLOAT, PresencePayload::presence,
            PacketCodecs.VAR_INT, PresencePayload::glitchTicks,
            PacketCodecs.BOOL, PresencePayload::near,
            PresencePayload::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
