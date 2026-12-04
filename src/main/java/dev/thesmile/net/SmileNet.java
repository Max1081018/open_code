package dev.thesmile.net;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

public final class SmileNet {
    private SmileNet() {
    }

    public static void init() {
        PayloadTypeRegistry.playS2C().register(PresencePayload.ID, PresencePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(QaShotPayload.ID, QaShotPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(CinematicPayload.ID, CinematicPayload.CODEC);
    }
}
