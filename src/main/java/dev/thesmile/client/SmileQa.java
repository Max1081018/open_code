package dev.thesmile.client;

import dev.thesmile.TheSmile;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.BookScreen;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import net.minecraft.client.texture.NativeImage;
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
    /** The book being leafed through for screenshots: pages to show, and ticks into the sequence. */
    private static int[] bookPages;
    private static int bookTicks = -1;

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
        if (name.startsWith("book:")) {
            // "book:8,9,1": open the held book and photograph those pages.
            String[] parts = name.substring(5).split(",");
            bookPages = new int[parts.length];
            for (int i = 0; i < parts.length; i++) {
                bookPages[i] = Integer.parseInt(parts[i].trim());
            }
            bookTicks = 0;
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
            TheSmile.LOGGER.info("[THE SMILE QA] captured {} ({}x{}), grade drawn={} failed={}", file.getAbsolutePath(),
                    width, height, SmileShader.drawn(), SmileShader.failed());
        } catch (Exception exception) {
            TheSmile.LOGGER.error("[THE SMILE QA] capture failed for {}", name, exception);
        }
    }

    /**
     * Opens the held book, then shows each requested page for half a second
     * and photographs it. The game pauses while the book is open, as it would
     * for a player; this runs on client ticks, so that does not matter.
     */
    private static void leaf(MinecraftClient client) {
        int each = 12;
        // Give the held book a few ticks to arrive: the inventory update can
        // come after the message asking for the screenshot.
        int wait = 6;
        bookTicks++;
        if (bookTicks <= wait) {
            return;
        }
        int t = bookTicks - wait - 1;
        int index = t / each;
        int within = t % each;
        if (index >= bookPages.length) {
            client.setScreen(null);
            bookTicks = -1;
            return;
        }
        if (index == 0 && within == 0) {
            if (client.player == null) {
                bookTicks = -1;
                return;
            }
            BookScreen.Contents contents = BookScreen.Contents.create(client.player.getMainHandStack());
            if (contents == null) {
                TheSmile.LOGGER.warn("[THE SMILE QA] the held item is not a book");
                bookTicks = -1;
                return;
            }
            client.setScreen(new BookScreen(contents));
        }
        if (within == 1 && client.currentScreen instanceof BookScreen screen) {
            screen.setPage(bookPages[index]);
        }
        if (within == each - 1) {
            capture(client, "book_page_" + bookPages[index]);
        }
    }

    public static void tick(MinecraftClient client) {
        if (client.world != null && enabled()) {
            // Clean frames: no hotbar, no hand, as with F1.
            client.options.hudHidden = true;
            // A scripted run cannot answer a menu: anything that opens (and
            // would pause the integrated server) is logged and closed.
            if (bookTicks >= 0) {
                leaf(client);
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
