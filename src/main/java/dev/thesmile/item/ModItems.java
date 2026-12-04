package dev.thesmile.item;

import dev.thesmile.TheSmile;
import dev.thesmile.block.ModBlocks;
import net.minecraft.item.BlockItem;
import dev.thesmile.registry.ModEntities;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.text.Text;

/**
 * Every item in the expansion: the book, the map, the eight ritual ingredients
 * and the two blocks that are placed from the inventory.
 * <p>
 * The recipes for the craftable ones live in data/thesmile/recipe, and the four
 * uncraftable ones are found in the world - underground, on skeletons and
 * zombies, and under a village bell.
 */
public final class ModItems {
    /** The book that starts everything. Picking it up opens it. */
    public static final Item FORGOTTEN_RITUAL = register("the_forgotten_ritual",
            new RitualBookItem(new Item.Settings().maxCount(1)));

    /** The map that is buried under the bell. */
    public static final Item FORGOTTEN_MAP = register("the_forgotten_map",
            new ForgottenMapItem(new Item.Settings().maxCount(1)));

    public static final Item SEALED_ASH = register("sealed_ash", new Item(new Item.Settings()));
    public static final Item FORGOTTEN_BONE = register("forgotten_bone", new Item(new Item.Settings()));
    public static final Item PALE_FRAGMENT = register("pale_fragment", new Item(new Item.Settings()));
    public static final Item BOUND_ESSENCE = register("bound_essence", new Item(new Item.Settings()));
    public static final Item RITUAL_THREAD = register("ritual_thread", new Item(new Item.Settings()));
    public static final Item HOLLOW_RELIC = register("hollow_relic", new Item(new Item.Settings()));
    public static final Item VILLAGER_BLOOD = register("villager_blood", new Item(new Item.Settings()));
    public static final Item VILLAGER_HEART = register("villager_heart", new Item(new Item.Settings()));
    /** One of the pages torn out of the back of the book. Black Smile knows where they are. */
    public static final Item TORN_PAGE = register("torn_page", new Item(new Item.Settings().maxCount(3)));

    public static final Item RITUAL_STONE = register("ritual_stone",
            new BlockItem(ModBlocks.RITUAL_STONE, new Item.Settings()));
    public static final Item RITUAL_ALTAR = register("ritual_altar",
            new BlockItem(ModBlocks.RITUAL_ALTAR, new Item.Settings()));

    private ModItems() {
    }

    private static Item register(String path, Item item) {
        return Registry.register(Registries.ITEM, TheSmile.id(path), item);
    }

    public static void init() {
        // Static initialisers do the item registration; the tab is made here so
        // the spawn eggs (registered with the entities) can be listed in it.
        Registry.register(Registries.ITEM_GROUP, TheSmile.id("main"), FabricItemGroup.builder()
                .icon(() -> new ItemStack(FORGOTTEN_RITUAL))
                .displayName(Text.translatable("itemGroup.thesmile"))
                .entries((context, entries) -> {
                    entries.add(FORGOTTEN_RITUAL);
                    entries.add(FORGOTTEN_MAP);
                    entries.add(TORN_PAGE);
                    entries.add(SEALED_ASH);
                    entries.add(FORGOTTEN_BONE);
                    entries.add(PALE_FRAGMENT);
                    entries.add(BOUND_ESSENCE);
                    entries.add(RITUAL_THREAD);
                    entries.add(HOLLOW_RELIC);
                    entries.add(VILLAGER_BLOOD);
                    entries.add(VILLAGER_HEART);
                    entries.add(RITUAL_STONE);
                    entries.add(RITUAL_ALTAR);
                    entries.add(ModEntities.SMILE_SPAWN_EGG);
                    entries.add(ModEntities.WHITE_SPAWN_EGG);
                })
                .build());
    }
}
