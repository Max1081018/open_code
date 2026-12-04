package dev.thesmile.net;

import dev.thesmile.TheSmile;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

/**
 * Server -> client: a short screen effect that belongs to a story moment.
 * {@code fade} darkens the screen and lifts it again, {@code flash} is a single
 * frame of a face, {@code pulse} is the ritual's light breathing, {@code static}
 * is interference.
 */
public record CinematicPayload(String kind, int ticks, float strength) implements CustomPayload {
    public static final CustomPayload.Id<CinematicPayload> ID =
            new CustomPayload.Id<>(TheSmile.id("cinematic"));

    public static final PacketCodec<RegistryByteBuf, CinematicPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.STRING, CinematicPayload::kind,
            PacketCodecs.VAR_INT, CinematicPayload::ticks,
            PacketCodecs.FLOAT, CinematicPayload::strength,
            CinematicPayload::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
