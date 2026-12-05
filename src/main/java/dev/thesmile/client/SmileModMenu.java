package dev.thesmile.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Mod Menu's "Configure" button for THE SMILE. Only loaded when Mod Menu is
 * installed; without it this class is never touched.
 */
public final class SmileModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return SmileConfigScreen::new;
    }
}
