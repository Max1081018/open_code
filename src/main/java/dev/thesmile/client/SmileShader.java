package dev.thesmile.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.thesmile.SmileConfig;
import dev.thesmile.TheSmile;
import dev.thesmile.ai.SmileGrade;
import dev.thesmile.net.PresencePayload;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.PostEffectProcessor;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.jetbrains.annotations.Nullable;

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
 */
public final class SmileShader {
    private static final Identifier GRADE = Identifier.of(TheSmile.MOD_ID, "shaders/post/grade.json");

    @Nullable
    private static PostEffectProcessor processor;
    private static boolean failed;
    private static int width = -1;
    private static int height = -1;

    private static float dread;
    private static float blood;

    private SmileShader() {
    }

    public static void init() {
        WorldRenderEvents.LAST.register(context -> render(context.tickCounter().getTickDelta(false)));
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
        if (failed || client.world == null || !SmileConfig.INSTANCE.shader
                || SmileConfig.INSTANCE.shaderStrength <= 0.0f) {
            return;
        }
        Framebuffer main = client.getFramebuffer();
        try {
            if (processor == null) {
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
            processor.render(tickDelta);
            main.beginWrite(true);
            RenderSystem.enableDepthTest();
            drawn = true;
        } catch (Exception exception) {
            failed = true;
            TheSmile.LOGGER.warn("[THE SMILE] The colour grade could not load on this machine; it is off for this session.", exception);
            close();
            main.beginWrite(true);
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
        float wantBlood = SmileGrade.blood((flags & PresencePayload.RITUAL) != 0,
                (flags & PresencePayload.RED_NIGHT) != 0, 1.0f - day, SmileCinematics.kind());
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
        close();
        dread = 0.0f;
        blood = 0.0f;
    }
}
