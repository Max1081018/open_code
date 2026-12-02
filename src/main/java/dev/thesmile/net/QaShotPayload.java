package dev.thesmile.net;

import dev.thesmile.TheSmile;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

/**
 * Only exists for the automated client test harness: the server script asks the
 * client to capture one frame at an exact moment in the scenario. It is never
 * sent during normal play.
 */
public record QaShotPayload(String name) implements CustomPayload {
    public static final CustomPayload.Id<QaShotPayload> ID =
            new CustomPayload.Id<>(TheSmile.id("qa_shot"));

    public static final PacketCodec<RegistryByteBuf, QaShotPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.STRING, QaShotPayload::name,
            QaShotPayload::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
