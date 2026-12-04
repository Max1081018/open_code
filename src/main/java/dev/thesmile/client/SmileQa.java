package dev.thesmile.client;

import dev.thesmile.TheSmile;
import net.minecraft.client.MinecraftClient;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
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

        try {
            int width = client.getWindow().getFramebufferWidth();
            int height = client.getWindow().getFramebufferHeight();
            if (width <= 0 || height <= 0) {
                return;
            }

            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
            ByteBuffer buffer = BufferUtils.createByteBuffer(width * height * 4);
            GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buffer);

            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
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
                    image.setRGB(x, y, (alpha << 24) | (red << 16) | (green << 8) | blue);
                }
            }

            File directory = new File("screenshots/thesmile");
            if (!directory.exists() && !directory.mkdirs()) {
                TheSmile.LOGGER.warn("[THE SMILE QA] could not create {}", directory.getAbsolutePath());
            }
            File file = new File(directory, name + ".png");
            ImageIO.write(image, "png", file);
            TheSmile.LOGGER.info("[THE SMILE QA] captured {} ({}x{})", file.getAbsolutePath(), width, height);
        } catch (Exception exception) {
            TheSmile.LOGGER.error("[THE SMILE QA] capture failed for {}", name, exception);
        }
    }

    public static void tick(MinecraftClient client) {
        if (client.world != null && enabled()) {
            // Clean frames: no hotbar, no hand, as with F1.
            client.options.hudHidden = true;
            // A scripted run cannot answer a menu: anything that opens (and
            // would pause the integrated server) is logged and closed.
            if (client.currentScreen != null) {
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
