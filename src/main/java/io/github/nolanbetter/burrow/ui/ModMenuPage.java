package io.github.nolanbetter.burrow.ui;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/** Lets Mod Menu open the settings, also from the title screen. Only loaded if Mod Menu is installed. */
public final class ModMenuPage implements ModMenuApi {
    @Override public ConfigScreenFactory<?> getModConfigScreenFactory() { return BurrowScreen::new; }
}
