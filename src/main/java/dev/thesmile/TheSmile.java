package dev.thesmile;

import dev.thesmile.ai.SmileDirector;
import dev.thesmile.ai.SmileQaHeadless;
import dev.thesmile.ai.SmileQaClient;
import dev.thesmile.command.SmileCommand;
import dev.thesmile.net.SmileNet;
import dev.thesmile.block.ModBlocks;
import dev.thesmile.item.ModItems;
import dev.thesmile.registry.ModEntities;
import dev.thesmile.registry.ModParticles;
import dev.thesmile.story.SmileVillage;
import dev.thesmile.registry.ModSounds;
import net.fabricmc.api.ModInitializer;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * THE SMILE.
 * <p>
 * A horror mod about an intelligence that lives inside the world. It is not a
 * mob that spawns and runs at you. It observes, it remembers, it deceives you,
 * and every so often it lets you see it - just enough that you are never sure
 * whether the thing in the trees was really THE SMILE.
 */
public class TheSmile implements ModInitializer {
    public static final String MOD_ID = "thesmile";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static Identifier id(String path) {
        return Identifier.of(MOD_ID, path);
    }

    @Override
    public void onInitialize() {
        SmileConfig.load();

        ModSounds.init();
        ModBlocks.init();
        ModItems.init();
        ModEntities.init();
        ModParticles.init();

        SmileNet.init();
        SmileDirector.init();
        SmileVillage.init();
        SmileQaHeadless.init();
        SmileQaClient.init();
        SmileCommand.init();

        LOGGER.info("[THE SMILE] Something in the world has noticed you.");
    }
}
