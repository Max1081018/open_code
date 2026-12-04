package dev.thesmile.registry;

import dev.thesmile.TheSmile;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.particle.SimpleParticleType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;

/**
 * The mod's own particles. Each one is drawn by {@code tools/build_character_skins.py}
 * and animated on the client by {@code dev.thesmile.client.SmileParticles}.
 */
public final class ModParticles {
    /** Pale, slow, upward wisps that come off White Smile's spectral body. */
    public static final SimpleParticleType SPECTRAL_WISP = register("spectral_wisp");
    /** Black flakes that drift down from Black Smile as it arrives and leaves. */
    public static final SimpleParticleType VOID_ASH = register("void_ash");
    /** Faint glowing marks that rise from an active ritual circle. */
    public static final SimpleParticleType RITUAL_GLYPH = register("ritual_glyph");

    private ModParticles() {
    }

    private static SimpleParticleType register(String name) {
        return Registry.register(Registries.PARTICLE_TYPE, TheSmile.id(name), FabricParticleTypes.simple(true));
    }

    public static void init() {
    }
}
