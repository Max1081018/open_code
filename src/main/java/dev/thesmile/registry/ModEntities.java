package dev.thesmile.registry;

import dev.thesmile.TheSmile;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.VesselEntity;
import dev.thesmile.entity.WhiteSmileEntity;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.item.Item;
import net.minecraft.item.SpawnEggItem;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;

public final class ModEntities {
    /**
     * Exactly a player: 0.6 x 1.8, Steve's own hitbox, because the whole point
     * is that from a distance it reads as a person standing there in black.
     * Tracking is deliberately generous: the silhouette is the horror.
     */
    public static final EntityType<SmileEntity> SMILE = Registry.register(
            Registries.ENTITY_TYPE,
            TheSmile.id("smile"),
            EntityType.Builder.create(SmileEntity::new, SpawnGroup.MONSTER)
                    .dimensions(0.6f, 1.8f)
                    .eyeHeight(1.62f)
                    .maxTrackingRange(16)
                    .trackingTickInterval(2)
                    .build("smile"));

    public static final Item SMILE_SPAWN_EGG = Registry.register(
            Registries.ITEM,
            TheSmile.id("smile_spawn_egg"),
            new SpawnEggItem(SMILE, 0x050507, 0xE8E8E8, new Item.Settings()));

    /**
     * The same hitbox and the same tracking range as the black one. From a
     * distance they read the same; the difference is which one is following you
     * and which one is trying to reach you.
     */
    public static final EntityType<WhiteSmileEntity> WHITE_SMILE = Registry.register(
            Registries.ENTITY_TYPE,
            TheSmile.id("white_smile"),
            EntityType.Builder.create(WhiteSmileEntity::new, SpawnGroup.MONSTER)
                    .dimensions(0.6f, 1.8f)
                    .eyeHeight(1.62f)
                    .maxTrackingRange(16)
                    .trackingTickInterval(2)
                    .build("white_smile"));

    public static final Item WHITE_SPAWN_EGG = Registry.register(
            Registries.ITEM,
            TheSmile.id("white_smile_spawn_egg"),
            new SpawnEggItem(WHITE_SMILE, 0xE4E4E0, 0x9A9A96, new Item.Settings()));

    /**
     * The body that comes out of the first altar: one body, two heads, which
     * separates into the two of them. It only exists during the ritual.
     */
    public static final EntityType<VesselEntity> VESSEL = Registry.register(
            Registries.ENTITY_TYPE,
            TheSmile.id("vessel"),
            EntityType.Builder.create(VesselEntity::new, SpawnGroup.MISC)
                    .dimensions(0.9f, 2.1f)
                    .eyeHeight(1.85f)
                    .maxTrackingRange(16)
                    .trackingTickInterval(1)
                    .build("vessel"));

    private ModEntities() {
    }

    public static void init() {
        FabricDefaultAttributeRegistry.register(SMILE, SmileEntity.createSmileAttributes());
        FabricDefaultAttributeRegistry.register(WHITE_SMILE, WhiteSmileEntity.createAttributes());
        FabricDefaultAttributeRegistry.register(VESSEL, VesselEntity.createAttributes());
    }
}
