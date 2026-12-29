package fr.zazac1.customdimensions.client;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Permanent partner entry: useful information even without a compatible partner installed. */
public final class PartnerInfoScreen extends Screen {
    private final Screen parent;
    private final boolean failed;

    PartnerInfoScreen(Screen parent, boolean failed) {
        super(Component.translatable("customdimensions.integration.presentation_title"));
        this.parent = parent;
        this.failed = failed;
    }

    @Override protected void init() {
        int contentWidth = Math.min(390, width - 32);
        boolean installed = FabricLoader.getInstance().isModLoaded("custombiomes");
        addRenderableOnly((graphics, mouseX, mouseY, delta) ->
                graphics.centeredText(font, title, width / 2, 16, ScreenStyle.TEXT));
        var explanation = Component.translatable("customdimensions.integration.presentation")
                .append("\n\n").append(Component.translatable(failed ? "customdimensions.integration.failed"
                        : installed ? "customdimensions.integration.unsupported" : "customdimensions.integration.missing"));
        addRenderableWidget(new MultiLineTextWidget((width - contentWidth) / 2, 42, explanation, font)
                .setMaxWidth(contentWidth).setCentered(true));
        Button modrinth = addRenderableWidget(Button.builder(
                        Component.translatable("customdimensions.integration.modrinth_unavailable"), button -> {})
                .tooltip(Tooltip.create(Component.translatable("customdimensions.integration.modrinth_hint")))
                .bounds(width / 2 - 120, height - 56, 240, 20).build());
        modrinth.active = false;
        addRenderableWidget(Button.builder(Component.translatable("customdimensions.button.back"), button -> onClose())
                .bounds(width / 2 - 55, height - 28, 110, 20).build());
    }

    @Override public void onClose() { minecraft.gui.setScreen(parent); }
}
