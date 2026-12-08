package dev.thesmile.net;

import dev.thesmile.TheSmile;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

/**
 * Server -> client, four times a second: how much of a presence there is, the
 * horror stage, and a few bits of context the client ambience needs
 * ({@link #UNDERGROUND}, {@link #DARK}, {@link #WHITE_NEAR}, {@link #BLACK_NEAR},
 * {@link #RED_NIGHT}). The client is never told where either of them is.
 */
public record PresencePayload(float presence, int glitchTicks, boolean near, int stage, int flags)
        implements CustomPayload {
    public static final int UNDERGROUND = 1;
    public static final int DARK = 2;
    public static final int WHITE_NEAR = 4;
    public static final int BLACK_NEAR = 8;
    /** A red night: the moon is wrong and everything is closer. */
    public static final int RED_NIGHT = 32;
    /** The mod is switched off on the server: no filter, no sounds, nothing. */
    public static final int OFF = 64;

    public static final CustomPayload.Id<PresencePayload> ID =
            new CustomPayload.Id<>(TheSmile.id("presence"));

    public static final PacketCodec<RegistryByteBuf, PresencePayload> CODEC = PacketCodec.tuple(
            PacketCodecs.FLOAT, PresencePayload::presence,
            PacketCodecs.VAR_INT, PresencePayload::glitchTicks,
            PacketCodecs.BOOL, PresencePayload::near,
            PacketCodecs.VAR_INT, PresencePayload::stage,
            PacketCodecs.VAR_INT, PresencePayload::flags,
            PresencePayload::new);

    public boolean has(int flag) {
        return (this.flags & flag) != 0;
    }

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
