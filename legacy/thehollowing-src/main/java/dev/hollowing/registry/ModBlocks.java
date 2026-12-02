package dev.hollowing.registry;

import dev.hollowing.block.WardingCandleBlock;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.MapColor;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.BlockSoundGroup;
import dev.hollowing.TheHollowing;

public final class ModBlocks {
    public static final Block WARDING_CANDLE = new WardingCandleBlock(AbstractBlock.Settings.create()
            .mapColor(MapColor.BLACK)
            .strength(0.1f)
            .sounds(BlockSoundGroup.CANDLE)
            .luminance(state -> state.get(WardingCandleBlock.LIT) ? 13 : 0)
            .nonOpaque()
            .ticksRandomly());

    private ModBlocks() {
    }

    public static void init() {
        Registry.register(Registries.BLOCK, TheHollowing.id("warding_candle"), WARDING_CANDLE);
        Registry.register(Registries.ITEM, TheHollowing.id("warding_candle"),
                new BlockItem(WARDING_CANDLE, new Item.Settings()));
    }
}
