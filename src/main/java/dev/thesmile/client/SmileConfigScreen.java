package dev.thesmile.client;

import dev.thesmile.SmileConfig;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.CyclingButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.screen.ScreenTexts;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.jetbrains.annotations.Nullable;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

/**
 * THE SMILE's settings, behind Mod Menu's "Configure" button. Plain vanilla
 * widgets: switches and sliders for everything a player might want to change,
 * each with a tooltip saying what it does. Changes apply at once and are saved
 * to config/thesmile.json when the screen closes.
 */
public final class SmileConfigScreen extends Screen {
    private static final Identifier ICON = Identifier.of("thesmile", "icon.png");
    private static final int COLUMN = 150;
    private static final int ROW = 24;

    @Nullable
    private final Screen parent;

    public SmileConfigScreen(@Nullable Screen parent) {
        super(Text.literal("THE SMILE"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        SmileConfig c = SmileConfig.INSTANCE;
        int left = this.width / 2 - COLUMN - 5;
        int right = this.width / 2 + 5;
        int top = Math.max(52, this.height / 2 - 78);

        // ---- left: the haunting
        addDrawableChild(toggle(left, top, "Haunting", c.enabled,
                "Turns the whole mod on or off.",
                v -> SmileConfig.INSTANCE.enabled = v));
        addDrawableChild(slider(left, top + ROW, (c.intensity - 0.25) / 2.75,
                v -> {
                    float i = (float) (0.25 + v * 2.75);
                    String word = i < 0.7f ? "slow" : i < 1.4f ? "normal" : i < 2.2f ? "fast" : "very fast";
                    return Text.literal("Intensity: " + String.format(java.util.Locale.ROOT, "%.1f", i) + "x (" + word + ")");
                },
                v -> SmileConfig.INSTANCE.intensity = (float) (0.25 + v * 2.75),
                "How fast it gets worse."));
        addDrawableChild(toggle(left, top + ROW * 2, "Red nights", c.redNights,
                "Some nights the moon goes red. Those nights are worse.",
                v -> SmileConfig.INSTANCE.redNights = v));
        addDrawableChild(toggle(left, top + ROW * 3, "Screen effects", c.hudEffects,
                "The edges of the screen go dark when one of them is close.",
                v -> SmileConfig.INSTANCE.hudEffects = v));
        addDrawableChild(toggle(left, top + ROW * 4, "Welcome sign", c.welcomeSign,
                "The sign you get when you join a world.",
                v -> SmileConfig.INSTANCE.welcomeSign = v));

        // ---- right: the look and the sound
        addDrawableChild(toggle(right, top, "Night filter", c.shader,
                "Colder nights, and the colour drains out when one of them is close. Turn it off if your game lags.",
                v -> SmileConfig.INSTANCE.shader = v));
        addDrawableChild(slider(right, top + ROW, c.shaderStrength,
                v -> Text.literal("Filter strength: " + Math.round(v * 100) + "%"),
                v -> SmileConfig.INSTANCE.shaderStrength = (float) v,
                "How strong the night filter is."));
        addDrawableChild(toggle(right, top + ROW * 2, "Filter on phones", c.shaderOnMobile,
                "Off by default because it crashes some phones. Red skies and dark edges still work without it.",
                v -> SmileConfig.INSTANCE.shaderOnMobile = v));
        addDrawableChild(slider(right, top + ROW * 3, c.volume / 2.0,
                v -> Text.literal("Sound volume: " + Math.round(v * 200) + "%"),
                v -> SmileConfig.INSTANCE.volume = (float) (v * 2.0),
                "Volume of the mod's own sounds."));
        addDrawableChild(ButtonWidget.builder(Text.literal("Reset to defaults"), button -> {
                    SmileConfig.resetToDefaults();
                    clearAndInit();
                })
                .dimensions(right, top + ROW * 4, COLUMN, 20)
                .tooltip(Tooltip.of(Text.literal("Puts every setting back to default.")))
                .build());

        addDrawableChild(ButtonWidget.builder(ScreenTexts.DONE, button -> close())
                .dimensions(this.width / 2 - 100, Math.min(this.height - 28, top + ROW * 5 + 16), 200, 20)
                .build());
    }

    private static CyclingButtonWidget<Boolean> toggle(int x, int y, String label, boolean value, String tip,
                                                       java.util.function.Consumer<Boolean> set) {
        return CyclingButtonWidget.onOffBuilder(value)
                .tooltip(v -> Tooltip.of(Text.literal(tip)))
                .build(x, y, COLUMN, 20, Text.literal(label), (button, v) -> set.accept(v));
    }

    private static SliderWidget slider(int x, int y, double value, DoubleFunction<Text> label, DoubleConsumer set,
                                       String tip) {
        SliderWidget slider = new SliderWidget(x, y, COLUMN, 20, label.apply(MathHelper.clamp(value, 0.0, 1.0)),
                MathHelper.clamp(value, 0.0, 1.0)) {
            @Override
            protected void updateMessage() {
                setMessage(label.apply(this.value));
            }

            @Override
            protected void applyValue() {
                set.accept(this.value);
            }
        };
        slider.setTooltip(Tooltip.of(Text.literal(tip)));
        return slider;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int top = Math.max(52, this.height / 2 - 78);
        int iconY = Math.max(4, top - 46);
        int titleWidth = this.textRenderer.getWidth(this.title);
        int x = this.width / 2 - (titleWidth + 26) / 2;
        context.drawTexture(ICON, x, iconY, 20, 20, 0.0f, 0.0f, 352, 352, 352, 352);
        context.drawTextWithShadow(this.textRenderer, this.title, x + 26, iconY + 6, 0xFFE8E8E8);
        Text line = Text.literal("they are already here").formatted(Formatting.DARK_GRAY, Formatting.ITALIC);
        context.drawCenteredTextWithShadow(this.textRenderer, line, this.width / 2, iconY + 24, 0xFF707070);
    }

    @Override
    public void close() {
        SmileConfig.INSTANCE.clamp();
        SmileConfig.INSTANCE.save();
        if (this.client != null) {
            this.client.setScreen(this.parent);
        }
    }
}
