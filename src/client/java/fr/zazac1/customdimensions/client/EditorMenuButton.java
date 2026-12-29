package fr.zazac1.customdimensions.client;

import fr.zazac1.customdimensions.CustomDimensionsMod;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.resources.Identifier;

/** Use the approved logo above the installed Recipe, Loot Tables and Biomes slots. */
public final class EditorMenuButton {
    public static final Identifier ICON = CustomDimensionsMod.id("textures/gui/pause_button.png");

    public static int y(int screenHeight, boolean titleScreen) {
        int occupiedSlots = 0;
        if (FabricLoader.getInstance().isModLoaded("customrecipe")) occupiedSlots++;
        if (FabricLoader.getInstance().isModLoaded("customloottables")) occupiedSlots++;
        if (FabricLoader.getInstance().isModLoaded("custombiomes")) occupiedSlots++;
        return screenHeight - (titleScreen ? 40 : 28) - 24 * occupiedSlots;
    }

    public static Button create(int x, int y, Runnable open) {
        // Give the icon-only action a translated name for keyboard narration.
        return Button.builder(net.minecraft.network.chat.Component.empty(), button -> open.run())
                .createNarration(defaultNarration -> net.minecraft.network.chat.Component.translatable("customdimensions.tooltip.open"))
                .tooltip(Tooltip.create(net.minecraft.network.chat.Component.translatable("customdimensions.tooltip.open")))
                .bounds(x, y, 20, 20).build();
    }

    private EditorMenuButton() {}
}
