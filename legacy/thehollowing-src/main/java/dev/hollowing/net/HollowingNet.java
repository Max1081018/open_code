package dev.hollowing.net;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

public final class HollowingNet {
    private HollowingNet() {
    }

    public static void init() {
        PayloadTypeRegistry.playS2C().register(DreadPayload.ID, DreadPayload.CODEC);
    }
}
