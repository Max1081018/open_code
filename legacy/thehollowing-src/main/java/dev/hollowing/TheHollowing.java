package dev.hollowing;

import dev.hollowing.command.HollowingCommand;
import dev.hollowing.dread.DreadManager;
import dev.hollowing.net.HollowingNet;
import dev.hollowing.registry.ModBlocks;
import dev.hollowing.registry.ModEntities;
import dev.hollowing.registry.ModItems;
import dev.hollowing.registry.ModSounds;
import net.fabricmc.api.ModInitializer;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TheHollowing implements ModInitializer {
    public static final String MOD_ID = "thehollowing";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static Identifier id(String path) {
        return Identifier.of(MOD_ID, path);
    }

    @Override
    public void onInitialize() {
        HollowingConfig.load();

        ModSounds.init();
        ModBlocks.init();
        ModItems.init();
        ModEntities.init();

        HollowingNet.init();
        DreadManager.init();
        HollowingCommand.init();

        LOGGER.info("[The Hollowing] Something has woken up.");
    }
}
