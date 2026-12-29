package fr.zazac1.customdimensions.client;

import fr.zazac1.customdimensions.CustomDimensionsMod;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

public final class ClientInit implements ClientModInitializer {
    @Override public void onInitializeClient() {
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(GuideSettings::tick);
        CustomDimensionsMod.LOGGER.info("Custom Dimensions client initialized; native GUI scale retained.");
    }

    public static void openHome(Screen parent) {
        Minecraft.getInstance().gui.setScreen(new HomeScreen(parent));
    }
}
