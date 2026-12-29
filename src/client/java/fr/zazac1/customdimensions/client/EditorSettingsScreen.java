package fr.zazac1.customdimensions.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import static fr.zazac1.customdimensions.client.DimensionHelpScreen.tr;

/** Just the layout and guide. GUI scale remains native or managed by Custom Biomes. */
final class EditorSettingsScreen extends WorkbenchScreen {
    private final Screen parent;
    private boolean failed;
    EditorSettingsScreen(Screen parent){
        super(Component.translatable("customdimensions.settings.title"));
        this.parent=parent;
        GuideSettings.load();
    }
    private void update(String next,boolean tabs){
        failed=!GuideSettings.save(next,tabs);
        rebuildWidgets();
    }
    @Override protected void init(){
        int w=Math.min(290,width-28),x=(width-w)/2,y=height/2-54;
        addRenderableOnly((g,mx,my,dt)->{
            g.centeredText(font,title,width/2,12,0xFFFFDD88);
            ScreenStyle.status(g,font,failed?tr("failed"):Component.translatable("customdimensions.settings.gui_scale_hint"),
                    width,y+85,4,failed?0xFFFF7777:ScreenStyle.MUTED);
        });
        addRenderableWidget(Button.builder(tr(GuideSettings.tabs?"tabs":"auto"),b->update(GuideSettings.next,!GuideSettings.tabs))
                .bounds(x,y,w,20).build());
        addRenderableWidget(Button.builder(tr(GuideSettings.next.isEmpty()?"prompt_off":"prompt_on"),
                b->update(GuideSettings.next.isEmpty()?"fresh":"",GuideSettings.tabs)).bounds(x,y+26,w,20).build());
        addRenderableWidget(Button.builder(tr("replay"),b->minecraft.gui.setScreen(new WorkshopGuide(this,false)))
                .bounds(x,y+52,w,20).build());
        addRenderableWidget(Button.builder(Component.translatable("customdimensions.button.back"),b->onClose())
                .bounds(width/2-55,height-28,110,20).build());
    }
    @Override public void onClose(){minecraft.gui.setScreen(parent);}
}
