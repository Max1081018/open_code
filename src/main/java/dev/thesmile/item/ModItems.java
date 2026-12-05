package dev.thesmile.item;

import dev.thesmile.TheSmile;
import dev.thesmile.registry.ModEntities;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.text.Text;

/**
 * The creative tab. There is nothing to craft and nothing to summon: the two
 * of them are already in the world. The tab only holds their spawn eggs, for
 * testing and for screenshots.
 */
public final class ModItems {
    private ModItems() {
    }

    public static void init() {
        Registry.register(Registries.ITEM_GROUP, TheSmile.id("main"), FabricItemGroup.builder()
                .icon(() -> new ItemStack(ModEntities.SMILE_SPAWN_EGG))
                .displayName(Text.translatable("itemGroup.thesmile"))
                .entries((context, entries) -> {
                    entries.add(ModEntities.SMILE_SPAWN_EGG);
                    entries.add(ModEntities.WHITE_SPAWN_EGG);
                })
                .build());
    }
}
