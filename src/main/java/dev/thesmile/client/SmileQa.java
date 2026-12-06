package dev.thesmile.client;

import dev.thesmile.SmileConfig;
import dev.thesmile.TheSmile;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import net.minecraft.client.texture.NativeImage;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;

/**
 * The visual side of the automated test harness.
 * <p>
 * It is only ever active when the client is started with -Dthesmile.qa=1. It
 * reads the real framebuffer, so what it saves is what a player would actually
 * be looking at; there is no synthetic image anywhere in this class.
 */
public final class SmileQa {
    private static int stopIn = -1;
    /** The menu screen being photographed, and ticks into that. */
    private static String screenName = "";
    private static int screenTicks = -1;
    private static boolean hauntingWas;

    private SmileQa() {
    }

    public static boolean enabled() {
        String property = System.getProperty("thesmile.qa", "");
        return property.equals("1") || property.equalsIgnoreCase("true")
                || "1".equals(System.getenv("THESMILE_QA"));
    }

    public static void capture(MinecraftClient client, String name) {
        if (!enabled()) {
            return;
        }
        if (name.equals("done")) {
            TheSmile.LOGGER.info("[THE SMILE QA] scenario complete, stopping the client");
            stopIn = 40;
            return;
        }
        if (name.startsWith("screen:")) {
            // "screen:mods" or "screen:config": open that menu and photograph it.
            screenName = name.substring(7);
            screenTicks = 0;
            return;
        }

        try {
            int width = client.getWindow().getFramebufferWidth();
            int height = client.getWindow().getFramebufferHeight();
            if (width <= 0 || height <= 0) {
                return;
            }

            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
            ByteBuffer buffer = BufferUtils.createByteBuffer(width * height * 4);
            GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buffer);

            // Minecraft's own image class, not java.awt: phone Java runtimes have no AWT.
            NativeImage image = new NativeImage(width, height, false);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int index = ((height - 1 - y) * width + x) * 4;
                    int red = buffer.get(index) & 0xFF;
                    int green = buffer.get(index + 1) & 0xFF;
                    int blue = buffer.get(index + 2) & 0xFF;
                    int alpha = buffer.get(index + 3) & 0xFF;
                    if (alpha == 0) {
                        alpha = 255;
                    }
                    image.setColor(x, y, (alpha << 24) | (blue << 16) | (green << 8) | red);
                }
            }

            File directory = new File("screenshots/thesmile");
            if (!directory.exists() && !directory.mkdirs()) {
                TheSmile.LOGGER.warn("[THE SMILE QA] could not create {}", directory.getAbsolutePath());
            }
            File file = new File(directory, name + ".png");
            try (image) {
                image.writeTo(file);
            }
            TheSmile.LOGGER.info("[THE SMILE QA] captured {} ({}x{}), grade drawn={} failed={} fog hook={} sky hook={}"
                            + " redness={}", file.getAbsolutePath(), width, height, SmileShader.drawn(),
                    SmileShader.failed(), SmileSky.fogHooked, SmileSky.skyHooked, SmileSky.redness());
        } catch (Exception exception) {
            TheSmile.LOGGER.error("[THE SMILE QA] capture failed for {}", name, exception);
        }
    }

    /**
     * Opens a menu screen, gives it a moment to lay itself out, photographs it
     * and closes it again. "mods" is Mod Menu's list (only if Mod Menu is
     * installed), searched for this mod and with it selected; "config" is the
     * mod's own settings screen.
     */
    private static void showScreen(MinecraftClient client) {
        int t = ++screenTicks;
        if (t == 1) {
            try {
                if (screenName.equals("mods")) {
                    Class<?> mods = Class.forName("com.terraformersmc.modmenu.gui.ModsScreen");
                    client.setScreen((Screen) mods.getConstructor(Screen.class).newInstance((Screen) null));
                } else {
                    // The scripted run switches the haunting off so nothing unscripted walks into
                    // frame; show the settings as a player would see them.
                    hauntingWas = SmileConfig.INSTANCE.enabled;
                    SmileConfig.INSTANCE.enabled = true;
                    client.setScreen(new SmileConfigScreen(null));
                }
            } catch (Throwable exception) {
                TheSmile.LOGGER.info("[THE SMILE QA] screen {} not available: {}", screenName, exception.toString());
                screenTicks = -1;
            }
            return;
        }
        Screen screen = client.currentScreen;
        if (t == 6 && screen != null && screenName.equals("mods")) {
            for (Field field : screen.getClass().getDeclaredFields()) {
                if (TextFieldWidget.class.isAssignableFrom(field.getType())) {
                    try {
                        field.setAccessible(true);
                        ((TextFieldWidget) field.get(screen)).setText("smile");
                    } catch (Exception exception) {
                        TheSmile.LOGGER.info("[THE SMILE QA] could not search Mod Menu: {}", exception.toString());
                    }
                }
            }
        }
        if (t == 12 && screen != null && screenName.equals("mods")) {
            // The first entry of the filtered list: click it to show its page.
            int entryY = 48 + 36;  // below the search box and the "Showing" line: the first entry
            screen.mouseClicked(60.0, entryY, 0);
        }
        if (t == 30) {
            capture(client, screenName.equals("mods") ? "40_mod_menu" : "41_settings");
        }
        if (t >= 32) {
            client.setScreen(null);
            screenTicks = -1;
            if (screenName.equals("config")) {
                SmileConfig.INSTANCE.enabled = hauntingWas;
            }
        }
    }

    public static void tick(MinecraftClient client) {
        if (client.world != null && enabled()) {
            // Clean frames: no hotbar, no hand, as with F1.
            client.options.hudHidden = true;
            // A scripted run cannot answer a menu: anything that opens (and
            // would pause the integrated server) is logged and closed.
            if (screenTicks >= 0) {
                showScreen(client);
            } else if (client.currentScreen != null) {
                TheSmile.LOGGER.info("[THE SMILE QA] closing screen {}", client.currentScreen.getClass().getName());
                client.setScreen(null);
            }
        }
        if (stopIn < 0) {
            return;
        }
        if (--stopIn == 0) {
            client.scheduleStop();
        }
    }
}
