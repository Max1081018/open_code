package dev.hollowing;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Dangerously simple JSON config, saved next to the other mod configs.
 * Edit while the game is closed, or run /hollowing reload in game.
 */
public final class HollowingConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("thehollowing.json");

    public static HollowingConfig INSTANCE = new HollowingConfig();

    // ---- dread / sanity tuning ----
    public float dreadGainInDarkness = 0.012f;
    public float dreadGainWhenStalked = 0.03f;
    public float dreadDecay = 0.018f;
    public float candleWardRadius = 16.0f;
    public float lanternSoftCap = 45.0f;

    // ---- the stalker ----
    public float stalkerSpeed = 0.24f;
    public float stalkerTrackingRange = 64.0f;
    public boolean allowStalkerTeleports = true;
    public boolean disableSpawning = false;
    public int stalkerSpawnChanceOneIn = 25;

    // ---- presentation ----
    public boolean enableFog = true;
    public boolean enableVignette = true;
    public boolean enableWhispers = true;
    public float ambienceVolume = 0.7f;

    public static void load() {
        try {
            if (Files.exists(PATH)) {
                try (Reader reader = Files.newBufferedReader(PATH)) {
                    HollowingConfig loaded = GSON.fromJson(reader, HollowingConfig.class);
                    if (loaded != null) {
                        INSTANCE = loaded;
                    }
                }
            } else {
                save();
            }
        } catch (Exception e) {
            TheHollowing.LOGGER.warn("[The Hollowing] Could not read config, using defaults", e);
        }
    }

    public static void save() {
        try {
            Files.createDirectories(PATH.getParent());
            try (Writer writer = Files.newBufferedWriter(PATH)) {
                GSON.toJson(INSTANCE, writer);
            }
        } catch (IOException e) {
            TheHollowing.LOGGER.warn("[The Hollowing] Could not save config", e);
        }
    }
}
