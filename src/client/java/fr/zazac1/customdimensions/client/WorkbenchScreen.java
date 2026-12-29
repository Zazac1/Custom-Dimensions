package fr.zazac1.customdimensions.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Shared readability layer for workshop views over the panorama or paused game. */
abstract class WorkbenchScreen extends Screen {
    WorkbenchScreen(Component title) { super(title); }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float delta) {
        graphics.fillGradient(0,0,width,height,0xC0101010,0xD0101010);
        super.extractRenderState(graphics,x,y,delta);
    }
}
