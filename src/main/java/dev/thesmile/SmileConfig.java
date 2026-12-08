package dev.thesmile;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Everything a player might reasonably want to change, in one small JSON file
 * next to the other mod configs. The defaults are the intended experience; you
 * should not have to touch this to play.
 */
public final class SmileConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE =
            FabricLoader.getInstance().getConfigDir().resolve("thesmile.json");

    public static SmileConfig INSTANCE = new SmileConfig();

    /** Master switch. When false nothing spawns and no ambience plays. */
    public boolean enabled = true;
    /** It cannot be killed by weapons. Only /kill reaches it. */
    public boolean invulnerable = true;
    /**
     * How long the world stays quiet after an encounter, in minutes, early in
     * the story. Later stages shorten the quiet in proportion.
     */
    public int quietMinutesAfterEncounter = 6;
    /** Seconds after joining (or respawning) before it is allowed to find you. */
    public int graceSeconds = 90;
    /** Scales how fast encounters build. 0.5 is patient, 2.0 is relentless. */
    public float intensity = 1.0f;
    /** Screen effects: dark edges when one of them is close, the rare face flash. */
    public boolean hudEffects = true;
    /**
     * The night filter: day is left as the game draws it, nights a little colder
     * (torchlight stays warm), and the colour drains when one of them is close.
     * One cheap full-screen pass.
     */
    public boolean shader = true;
    /** 0 = off, 1 = full. */
    public float shaderStrength = 1.0f;
    /**
     * Phone launchers (Pojav-style, running Minecraft on GLES through a
     * translation layer) can crash outright on a post shader instead of
     * reporting an error, so the grade stays off there unless this is set.
     */
    public boolean shaderOnMobile = false;
    /** Red nights (later in the story): some nights the moon is wrong. */
    public boolean redNights = true;
    /**
     * A sign in front of you a few seconds after you join a world, so you know
     * the mod is running. It takes itself away again after three minutes.
     */
    public boolean welcomeSign = true;
    /** Master audio volume multiplier for mod sounds. */
    public float volume = 1.0f;
    /** Show the current state and attention in the action bar (for testing). */
    public boolean debug = false;

    private SmileConfig() {
    }

    public static void load() {
        try {
            if (Files.exists(FILE)) {
                SmileConfig loaded = GSON.fromJson(Files.readString(FILE), SmileConfig.class);
                if (loaded != null) {
                    INSTANCE = loaded;
                }
            } else {
                Files.createDirectories(FILE.getParent());
                Files.writeString(FILE, GSON.toJson(INSTANCE));
            }
        } catch (Exception e) {
            // Keep what they wrote (one typo should not cost them every setting), then use defaults.
            Path kept = FILE.resolveSibling("thesmile.json.broken");
            try {
                Files.copy(FILE, kept, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception ignored) {
                kept = null;
            }
            TheSmile.LOGGER.warn("[THE SMILE] Could not read {} - using defaults{}.", FILE,
                    kept == null ? "" : " (your file is kept as " + kept.getFileName() + ")", e);
        }
        INSTANCE.clamp();
        // Write it back so settings added in a newer version show up in the file.
        INSTANCE.save();
    }

    /** Puts every setting back to how the mod ships, and saves that. */
    public static void resetToDefaults() {
        INSTANCE = new SmileConfig();
        INSTANCE.save();
    }

    public void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(this));
        } catch (Exception e) {
            TheSmile.LOGGER.warn("[THE SMILE] Could not save {}.", FILE, e);
        }
    }

    /** Keeps every number in the range the mod is built for. */
    public void clamp() {
        quietMinutesAfterEncounter = Math.max(1, Math.min(60, quietMinutesAfterEncounter));
        graceSeconds = Math.max(0, Math.min(1800, graceSeconds));
        intensity = Math.max(0.1f, Math.min(4.0f, intensity));
        volume = Math.max(0.0f, Math.min(4.0f, volume));
        shaderStrength = Math.max(0.0f, Math.min(1.0f, shaderStrength));
    }
}
