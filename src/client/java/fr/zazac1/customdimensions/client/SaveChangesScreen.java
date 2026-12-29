package fr.zazac1.customdimensions.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Exit guard. Escape always resumes the parent. */
final class SaveChangesScreen extends Screen {
    private final Screen parent;
    private final Runnable save, discard;

    SaveChangesScreen(Screen parent, Runnable save, Runnable discard) {
        super(Component.translatable("customdimensions.work.question"));
        this.parent = parent;
        this.save = save;
        this.discard = discard;
    }

    @Override protected void init() {
        int x = width / 2 - 145, y = height / 2 - 46;
        if (parent.width!=width || parent.height!=height) parent.resize(width,height);
        addRenderableOnly((g, mx, my, dt) -> {
            parent.extractRenderState(g,-100,-100,dt);
            g.nextStratum();
            g.fill(0,0,width,height,0x99000000);
            g.fill(x,y,x+290,y+92,0xFF171B20);
            g.outline(x,y,290,92,0xFF7F8B92);
            g.fill(x+8,y+26,x+282,y+27,0xFF505A60);
            g.centeredText(font,title,width/2,y+12,0xFFFFDD88);
            ScreenStyle.status(g,font,Component.translatable("customdimensions.work.local"),width,y+32,2,ScreenStyle.TEXT);
        });
        action("customdimensions.home.save",x+13,y+60,save);
        action("customdimensions.work.discard",x+103,y+60,discard);
        action("gui.cancel",x+193,y+60,this::onClose);
    }

    private void action(String key,int x,int y,Runnable run) {
        addRenderableWidget(Button.builder(Component.translatable(key), b -> run.run()).bounds(x,y,84,20).build());
    }

    @Override public void onClose() { minecraft.gui.setScreen(parent); }
}
