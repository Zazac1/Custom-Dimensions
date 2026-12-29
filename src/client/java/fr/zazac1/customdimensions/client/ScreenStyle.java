package fr.zazac1.customdimensions.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Panel colors shared with the Custom Loot Tables editor. */
final class ScreenStyle {
    static final int TEXT = 0xFFFFFFFF;
    static final int MUTED = 0xFFAAAAAA;

    static void panel(GuiGraphicsExtractor graphics, int left, int top, int width, int height) {
        graphics.fill(left, top, left + width, top + height, 0x99141A20);
        graphics.outline(left, top, width, height, 0xFF40506A);
    }

    static void status(GuiGraphicsExtractor graphics, net.minecraft.client.gui.Font font,
                       net.minecraft.network.chat.Component message, int width, int y, int lines, int color) {
        var wrapped=font.split(message,Math.max(40,width-24));
        for(int i=0;i<Math.min(lines,wrapped.size());i++) graphics.centeredText(font,wrapped.get(i),width/2,y+i*10,color);
    }

    private ScreenStyle() {}
}
