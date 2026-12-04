package dev.thesmile.block;

import dev.thesmile.TheSmile;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;

/**
 * The mod's own blocks. Deliberately ordinary-looking: the ritual stones are made
 * of the same dark stone the caves are, and the altar is shaped like something a
 * person might actually have built in a hole in the ground.
 */
public final class ModBlocks {
    /**
     * The dark, faintly marked stone a ritual is built out of. It carries a
     * soft light of its own, so the stones keep their colour in the dark and a
     * room you built is still a room you can find again.
     */
    public static final Block RITUAL_STONE = register("ritual_stone",
            new RitualStoneBlock(AbstractBlock.Settings.copy(Blocks.DEEPSLATE)
                    .luminance(state -> 6)));

    /** The altar. The only block in the mod you can use. */
    public static final Block RITUAL_ALTAR = register("ritual_altar",
            new RitualAltarBlock(AbstractBlock.Settings.copy(Blocks.DEEPSLATE)
                    .luminance(state -> 11)));

    private ModBlocks() {
    }

    private static Block register(String path, Block block) {
        return Registry.register(Registries.BLOCK, TheSmile.id(path), block);
    }

    public static void init() {
        // Static initialisers do all of the registration.
    }
}
