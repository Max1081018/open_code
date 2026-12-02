package dev.hollowing.registry;

import dev.hollowing.TheHollowing;
import dev.hollowing.item.HollowLanternItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;

public final class ModItems {
    /** Held or in the offhand, soft-caps dread so it can never drag you all the way under. */
    public static final Item HOLLOW_LANTERN = new HollowLanternItem(new Item.Settings().maxCount(1));

    private ModItems() {
    }

    public static void init() {
        Registry.register(Registries.ITEM, TheHollowing.id("hollow_lantern"), HOLLOW_LANTERN);
    }
}
