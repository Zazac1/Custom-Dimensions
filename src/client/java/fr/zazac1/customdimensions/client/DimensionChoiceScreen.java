package fr.zazac1.customdimensions.client;

import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Searchable native list, also usable at the minimum GUI size. */
final class DimensionChoiceScreen extends WorkbenchScreen {
    private final Screen parent; private final List<String> options; private final Consumer<String> choose;
    private EditorFormList list; private String query="";
    DimensionChoiceScreen(Screen parent,String title,List<String> options,Consumer<String> choose) {
        super(Component.translatable(title));this.parent=parent;this.options=options.stream().sorted().toList();this.choose=choose;
    }
    @Override protected void init() {
        addRenderableOnly((g,x,y,d)->g.centeredText(font,title,width/2,10,ScreenStyle.TEXT));
        var search=new EditBox(font,16,30,width-32,20,DimensionPreview.tr("search"));
        search.setHint(DimensionPreview.tr("search"));search.setValue(query);search.setMaxLength(128);search.setResponder(value->{query=value;fill();});addRenderableWidget(search);
        list=addRenderableWidget(new EditorFormList(minecraft,12,56,width-24,height-94));fill();
        addRenderableWidget(Button.builder(Component.translatable("customdimensions.button.back"),b->onClose()).bounds(width/2-55,height-28,110,20).build());
    }
    private void fill() {
        if(list==null)return; list.clearRows();list.setScrollAmount(0);
        var filtered=options.stream().filter(s->s.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))).toList();
        if(filtered.isEmpty())list.note(DimensionPreview.tr("empty"));
        for(String id:filtered)list.action(null,Component.literal(id),()->{choose.accept(id);if(minecraft.gui.screen()==this)minecraft.gui.setScreen(parent);},null);
    }
    @Override public void onClose(){minecraft.gui.setScreen(parent);}
}
