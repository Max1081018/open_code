package dev.hollowing.net;

import dev.hollowing.TheHollowing;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

/**
 * Server -> client: how much dread this player is carrying, and whether a
 * jumpscare flash is currently on screen.
 */
public record DreadPayload(float dread, boolean flash) implements CustomPayload {
    public static final CustomPayload.Id<DreadPayload> ID =
            new CustomPayload.Id<>(TheHollowing.id("dread"));

    public static final PacketCodec<RegistryByteBuf, DreadPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.FLOAT, DreadPayload::dread,
            PacketCodecs.BOOL, DreadPayload::flash,
            DreadPayload::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
