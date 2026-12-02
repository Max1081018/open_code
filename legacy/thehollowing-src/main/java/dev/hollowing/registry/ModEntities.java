package dev.hollowing.registry;

import dev.hollowing.TheHollowing;
import dev.hollowing.entity.HollowedEntity;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.item.Item;
import net.minecraft.item.SpawnEggItem;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;

public final class ModEntities {
    public static final EntityType<HollowedEntity> HOLLOWED = Registry.register(
            Registries.ENTITY_TYPE,
            TheHollowing.id("hollowed"),
            EntityType.Builder.create(HollowedEntity::new, SpawnGroup.MONSTER)
                    .dimensions(0.8f, 3.4f)
                    .eyeHeight(2.9f)
                    .maxTrackingRange(10)
                    .trackingTickInterval(2)
                    .build("hollowed"));

    private ModEntities() {
    }

    public static void init() {
        FabricDefaultAttributeRegistry.register(HOLLOWED, HollowedEntity.createHollowedAttributes());
        Registry.register(Registries.ITEM, TheHollowing.id("hollowed_spawn_egg"),
                new SpawnEggItem(HOLLOWED, 0x0A0A0C, 0x2A2A33, new Item.Settings()));
    }
}
