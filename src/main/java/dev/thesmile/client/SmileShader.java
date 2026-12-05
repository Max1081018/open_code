package dev.thesmile.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.thesmile.SmileConfig;
import dev.thesmile.TheSmile;
import dev.thesmile.ai.SmileGrade;
import dev.thesmile.net.PresencePayload;
import com.mojang.blaze3d.platform.GlDebugInfo;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.PostEffectProcessor;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * The mod's own shader: one cheap full-screen colour grade
 * ({@code assets/minecraft/shaders/program/thesmile_grade.fsh}; post programs
 * can only be loaded from that namespace in 1.21.1, hence the prefixed name), applied after the world
 * is drawn and before the hand and HUD.
 * <p>
 * Mornings come out warm and bright, nights darker and cooler with torchlight
 * kept warm, and the closer it is the colder and tighter the picture gets.
 * Rituals and red nights sink everything towards blood red. If the shader
 * cannot load on some driver it switches itself off for the session and the
 * game carries on exactly as before.
 * <p>
 * Two guards for drivers that crash instead of reporting an error: on phone
 * launchers (GLES through a translation layer) it stays off unless
 * {@code shaderOnMobile} is set, and a small marker file is written while the
 * grade is first being set up. If the game dies in that window, the marker is
 * still there on the next launch and the grade stays off from then on.
 */
public final class SmileShader {
    private static final Identifier GRADE = Identifier.of(TheSmile.MOD_ID, "shaders/post/grade.json");
    /** Present only while the grade is being set up; left behind means that crashed the game. */
    private static final Path GUARD = FabricLoader.getInstance().getConfigDir().resolve("thesmile_shader_guard");
    /** Frames drawn cleanly before the setup counts as survived and the guard file is removed. */
    private static final int SAFE_FRAMES = 120;

    @Nullable
    private static PostEffectProcessor processor;
    private static boolean failed;
    private static int width = -1;
    private static int height = -1;

    private static float dread;
    private static float blood;

    private SmileShader() {
    }

    /** Why the grade is off before it ever tried, or null. */
    @Nullable
    private static String blocked;
    private static int cleanFrames;

    public static void init() {
        if (Files.exists(GUARD)) {
            blocked = "the game closed while the colour grade was starting last time";
            TheSmile.LOGGER.warn("[THE SMILE] The game closed while the colour grade was starting last time; "
                    + "the grade stays off. Delete config/thesmile_shader_guard to try it again.");
        } else if (mobileLauncher() && !SmileConfig.INSTANCE.shaderOnMobile) {
            blocked = "phone launcher";
            TheSmile.LOGGER.info("[THE SMILE] Phone launcher detected: the colour grade is off "
                    + "(set shaderOnMobile in config/thesmile.json to try it).");
        }
        WorldRenderEvents.LAST.register(context -> render(context.tickCounter().getTickDelta(false)));
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (cleanFrames > 0) {
                guard(false);
            }
        });
    }

    /** Android (Pojav-style launchers) or a GLES translation layer as the GL driver. */
    static boolean mobileLauncher() {
        if (System.getenv("ANDROID_ROOT") != null || System.getenv("ANDROID_DATA") != null
                || System.getenv("POJAV_RENDERER") != null || System.getenv("POJAV_NATIVEDIR") != null
                || new File("/system/build.prop").exists()) {
            return true;
        }
        String vendor = (System.getProperty("java.vendor", "") + " " + System.getProperty("java.vm.name", ""))
                .toLowerCase(Locale.ROOT);
        return vendor.contains("android") || vendor.contains("dalvik");
    }

    /** A GL renderer string that names a GLES translation layer or a mobile GPU. */
    static boolean mobileRenderer(String renderer) {
        String r = renderer.toLowerCase(Locale.ROOT);
        return r.contains("gl4es") || r.contains("ltw") || r.contains("angle") || r.contains("mobileglues")
                || r.contains("adreno") || r.contains("mali") || r.contains("powervr") || r.contains("virgl")
                || r.contains("vulkan zink") && r.contains("turnip");
    }

    @Nullable
    public static String blocked() {
        return blocked;
    }

    /** True once the grade has actually been drawn this session (for the QA report). */
    private static boolean drawn;

    public static boolean drawn() {
        return drawn;
    }

    public static boolean failed() {
        return failed;
    }

    private static int debugLeft = 3;

    private static void render(float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (debugLeft > 0 && SmileQa.enabled()) {
            debugLeft--;
            TheSmile.LOGGER.info("[THE SMILE QA] grade frame: world={} enabled={} shader={} strength={} failed={}",
                    client.world != null, SmileConfig.INSTANCE.enabled, SmileConfig.INSTANCE.shader,
                    SmileConfig.INSTANCE.shaderStrength, failed);
        }
        if (failed || blocked != null || client.world == null || !SmileConfig.INSTANCE.shader
                || SmileConfig.INSTANCE.shaderStrength <= 0.0f) {
            return;
        }
        Framebuffer main = client.getFramebuffer();
        try {
            if (processor == null) {
                String renderer = GlDebugInfo.getRenderer();
                if (renderer != null && mobileRenderer(renderer) && !SmileConfig.INSTANCE.shaderOnMobile) {
                    blocked = "mobile GL driver (" + renderer + ")";
                    TheSmile.LOGGER.info("[THE SMILE] Mobile GL driver {}: the colour grade is off "
                            + "(set shaderOnMobile in config/thesmile.json to try it).", renderer);
                    return;
                }
                guard(true);
                cleanFrames = 0;
                processor = new PostEffectProcessor(client.getTextureManager(), client.getResourceManager(), main, GRADE);
                width = -1;
            }
            if (width != main.textureWidth || height != main.textureHeight) {
                width = main.textureWidth;
                height = main.textureHeight;
                processor.setupDimensions(width, height);
            }
            float[] u = uniforms(client, tickDelta);
            processor.setUniforms("Day", u[0]);
            processor.setUniforms("Golden", u[1]);
            processor.setUniforms("Dread", u[2]);
            processor.setUniforms("Blood", u[3]);
            processor.setUniforms("Strength", MathHelper.clamp(SmileConfig.INSTANCE.shaderStrength, 0.0f, 1.0f));

            RenderSystem.disableBlend();
            RenderSystem.disableDepthTest();
            RenderSystem.resetTextureMatrix();
            // The pass's Time uniform is this running count of ticks, wrapped at 20
            // (vanilla divides by 20): so it must be fed the frame's length in ticks.
            processor.render(client.getRenderTickCounter().getLastFrameDuration());
            main.beginWrite(true);
            RenderSystem.enableDepthTest();
            drawn = true;
            if (cleanFrames < SAFE_FRAMES && ++cleanFrames == SAFE_FRAMES) {
                guard(false);
            }
        } catch (Throwable exception) {
            failed = true;
            guard(false);
            TheSmile.LOGGER.warn("[THE SMILE] The colour grade could not load on this machine; it is off for this session.", exception);
            close();
            main.beginWrite(true);
        }
    }

    private static void guard(boolean on) {
        try {
            if (on) {
                Files.createDirectories(GUARD.getParent());
                Files.writeString(GUARD, "THE SMILE: the colour grade was starting when the game last closed.\n");
            } else {
                Files.deleteIfExists(GUARD);
            }
        } catch (Exception exception) {
            TheSmile.LOGGER.debug("[THE SMILE] shader guard file", exception);
        }
    }

    /** {day, golden, dread, blood}, smoothed so nothing ever snaps. */
    private static float[] uniforms(MinecraftClient client, float tickDelta) {
        float time = (float) (client.world.getTimeOfDay() % 24000L) + tickDelta;
        boolean sky = client.world.getDimension().hasSkyLight();
        float day = sky ? SmileGrade.shaderDay(time) : 0.75f;
        float golden = sky && SmileGrade.morning(time) ? SmileGrade.golden(time) : sky ? SmileGrade.golden(time) * 0.6f : 0.0f;

        int flags = SmileClientState.flags();
        float wantDread = SmileGrade.dread(SmileClientState.presence(), SmileClientState.stage(),
                (flags & (PresencePayload.WHITE_NEAR | PresencePayload.BLACK_NEAR)) != 0);
        float wantBlood = SmileGrade.blood((flags & PresencePayload.RED_NIGHT) != 0, 1.0f - day,
                SmileCinematics.kind());
        dread += (wantDread - dread) * 0.03f;
        blood += (wantBlood - blood) * 0.02f;
        return new float[]{day, golden, dread, blood};
    }

    public static void close() {
        if (processor != null) {
            processor.close();
            processor = null;
        }
        width = -1;
        height = -1;
    }

    /** Reload with resource packs, and after leaving a world. */
    public static void reset() {
        // Reaching here means the game is still alive: whatever was set up did not crash it.
        if (cleanFrames > 0) {
            guard(false);
        }
        close();
        dread = 0.0f;
        blood = 0.0f;
    }
}
