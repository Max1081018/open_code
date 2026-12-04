package dev.thesmile.item;

import dev.thesmile.TheSmile;
import dev.thesmile.block.ModBlocks;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;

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
        // Static initialisers do all of the registration.
    }
}
