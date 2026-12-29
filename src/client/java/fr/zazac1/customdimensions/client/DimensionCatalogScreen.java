package fr.zazac1.customdimensions.client;

import fr.zazac1.customdimensions.*;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import static fr.zazac1.customdimensions.client.DimensionPreview.tr;

/** A template is copied only after the user selects a creation mode. */
final class DimensionCatalogScreen extends WorkbenchScreen {
    private final HomeScreen home;
    private final DimensionCatalog.Snapshot catalog;
    private String selected="minecraft:overworld", query="";
    private EditorFormList list, preview;
    private Button create, replace;
    private int count;
    private final Map<String,Button> choices=new HashMap<>();

    DimensionCatalogScreen(HomeScreen home) {
        super(Component.translatable("customdimensions.home.dimensions"));
        this.home=home;
        catalog=DimensionCatalog.forWorld(home.target().isGlobal()?null:Path.of(home.target().savePath()));
    }

    @Override protected void init() {
        int left=(width-28)*49/100, right=left+20;
        addRenderableOnly((g,x,y,d)->{
            CustomDimensionsSprites.draw(g,CustomDimensionsSprites.GLOBE,8,5,16);
            g.text(font,font.plainSubstrByWidth(title.getString(),width/2-32),30,9,ScreenStyle.TEXT);
            String name=font.plainSubstrByWidth(home.target().displayName().getString(),width/2-12);
            g.text(font,name,width-8-font.width(name),9,ScreenStyle.MUTED);
            g.text(font,tr("count",count),8,32,0xFFFFDD88);
            var state=catalog.unreadable()>0?Component.translatable("customdimensions.catalog.unreadable",catalog.unreadable()):
                    tr(catalog.world()==null?"offline":"online");
            g.text(font,font.plainSubstrByWidth(state.getString(),width-right-8),right,32,0xFFFFDD88);
        });
        var field=addRenderableWidget(new EditBox(font,8,52,left,18,tr("search")));
        field.setMaxLength(200);
        field.setHint(tr("search"));
        field.setValue(query);
        list=addRenderableWidget(new EditorFormList(minecraft,6,74,left+4,height-114));
        preview=addRenderableWidget(new EditorFormList(minecraft,right,52,width-right-8,height-92));
        int w=Math.min(145,(width-24)/3);
        addRenderableWidget(Button.builder(Component.translatable("customdimensions.button.back"),b->onClose())
                .bounds(width/2-w*3/2-4,height-30,w,20).build());
        create=addRenderableWidget(Button.builder(tr("new"),b->open(false))
                .bounds(width/2-w/2,height-30,w,20).build());
        replace=addRenderableWidget(Button.builder(tr("replace"),b->open(true))
                .bounds(width/2+(w+1)/2+4,height-30,w,20).build());
        replace.setTooltip(Tooltip.create(Component.translatable("customdimensions.editor.replace_warning")));
        field.setResponder(v->{query=v;fill();});
        fill();
    }

    private void fill() {
        list.clearRows();
        list.setScrollAmount(0);
        var ids=catalog.dimensions().keySet().stream().sorted()
                .filter(id->id.contains(query.strip().toLowerCase(Locale.ROOT))).toList();
        count=ids.size();
        if(count==0)list.note(tr("empty"));
        choices.clear();
        for(String id:ids) {
            var choice=list.action(null,Component.literal(id),()->select(id),null);
            choice.setTooltip(Tooltip.create(Component.literal(id)));
            choices.put(id,choice);
        }
        select(ids.contains(selected)?selected:ids.isEmpty()?"":ids.getFirst());
    }

    private DimensionProject template() {
        var p=new DimensionProject();
        p.name=selected;
        p.id=selected;
        p.replaceExisting=true;
        p.useTemplate(selected,catalog.dimensions().get(selected).json(),catalog.noise());
        return p;
    }

    private void select(String id) {
        selected=id;
        choices.forEach((value,row)->row.setMessage(value.equals(id)
                ?Component.literal("▶ "+value).withColor(0xFFDD88):Component.literal(value)));
        preview.clearRows();
        preview.setScrollAmount(0);
        create.active=replace.active=false;
        if(id.isEmpty())return;
        try {
            var p=template();
            DimensionPreview.show(preview,catalog,p,home.workspace().index());
            create.active=replace.active=p.problem()==null;
        } catch(RuntimeException badTemplate) {
            preview.note(Component.translatable("customdimensions.editor.error.template"));
        }
    }

    private void open(boolean existing) {
        var p=template();
        if(!existing){p.replaceExisting=false;p.id=home.workspace().newId(catalog);}
        minecraft.gui.setScreen(new DimensionEditorScreen(home,this,p));
    }

    @Override public void onClose(){minecraft.gui.setScreen(home);}
}
