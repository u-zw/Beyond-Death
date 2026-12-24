package dev.deathcam;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/** Mod Menu entry: the "Configure" button opens the same settings screen as F10. Only loaded when Mod Menu is installed. */
public class DeathCamModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> new DeathCamSettingsScreen(parent);
    }
}
