package fr.zazac1.customdimensions.client;

import fr.zazac1.customdimensions.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Native focusable table. Selection is a project key, never a row index. */
final class DimensionLibraryScreen extends Screen {
    private final HomeScreen home;
    private final ProjectWorkspace work;
    private String query = "", selected = "";
    private int filter, first, top, bottom, rows;
    private List<DimensionProject> projects = List.of(), visible = List.of();
    private final java.util.Set<String> warnings = new java.util.HashSet<>(), changed = new java.util.HashSet<>();
    private boolean failed;
    private EditBox search;
    private final java.util.ArrayList<Button> slots = new java.util.ArrayList<>();
    private Button edit, remove, up, down;

    DimensionLibraryScreen(HomeScreen home) {
        super(tr("customdimensions.home.library"));
        this.home = home;
        this.work = home.workspace();
    }

    private static Component tr(String key) { return Component.translatable(key); }
    private static Component label(String key) { return tr("customdimensions.work." + key); }
    private String fit(String s, int room) {
        return font.width(s) <= room ? s : font.plainSubstrByWidth(s,Math.max(0,room-font.width("…"))) + "…";
    }
    private Button button(Component text,int x,int y,int w,int h,Runnable action) {
        return addRenderableWidget(Button.builder(text,b -> action.run()).bounds(x,y,w,h).build());
    }

    @Override protected void init() {
        failed = false;
        try {
            projects = work.list();
            var target = home.target();
            var catalog = DimensionCatalog.forWorld(target.isGlobal() ? null : Path.of(target.savePath()));
            var report = DimensionValidation.inspect(catalog,work.index(),projects);
            warnings.clear();
            changed.clear();
            for(var ref:report.missing()) warnings.add(ref.dimension());
            for(var project:projects) {
                if(work.changed(project)) changed.add(project.projectKey);
                if(!report.errors().isEmpty()) warnings.add(project.id);
            }
        } catch (IOException | RuntimeException error) {
            failed = true;
            projects = List.of();
            CustomDimensionsMod.LOGGER.warn("Cannot open local projects",error);
        }
        boolean split = width < 540;
        top = split ? 52 : 28;
        bottom = height - 108;
        rows = Math.max(1,(bottom-top-16)/22);
        int y = split ? 28 : 4;
        int fieldWidth = split ? Math.min(240,width-134) : 152;
        search = new EditBox(font,width-126-fieldWidth,y,fieldWidth,18,label("search"));
        search.setHint(label("search"));
        search.setMaxLength(128);
        search.setValue(query);
        search.setResponder(value -> { query=value; first=0; refresh(); });
        addRenderableWidget(search);
        button(label(switch (filter) { case 1 -> "new"; case 2 -> "replace"; default -> "all"; }),
                width-122,y,114,20,() -> { filter=(filter+1)%3; first=0; rebuildWidgets(); });
        slots.clear();
        for (int i=0;i<rows;i++) {
            int row=i;
            var slot=addRenderableWidget(Button.builder(Component.empty(),b -> select(row))
                    .createNarration(n -> projectText(row).copy()).bounds(9,top+16+i*22,width-46,22).build());
            slot.setAlpha(0f);
            slots.add(slot);
        }
        up=button(Component.literal("▲"),width-32,top+2,20,18,() -> scroll(-rows));
        down=button(Component.literal("▼"),width-32,bottom-20,20,18,() -> scroll(rows));
        up.setTooltip(Tooltip.create(tr("customdimensions.work.previous")));
        down.setTooltip(Tooltip.create(tr("customdimensions.work.next")));
        int actionW=Math.min(84,(width-32)/3);
        edit=button(label("edit"),10,bottom+24,actionW,18,() -> open(chosen()));
        remove=button(label("remove"),14+actionW,bottom+24,actionW,18,this::delete);
        button(label("undo"),18+actionW*2,bottom+24,actionW,18,() -> {
            work.undo(); rebuildWidgets();
        }).active=work.canUndo();
        button(label("add"),width/2-100,height-48,200,18,() -> open(null)).active=!failed;
        var save=button(tr("customdimensions.home.save"),width/2-100,height-26,200,22,
                () -> home.saveWork(this,() -> minecraft.gui.setScreen(this)));
        save.active=work.dirty() && !failed;
        if (!save.active) save.setTooltip(Tooltip.create(tr("customdimensions.home.save_hint")));
        button(tr("customdimensions.button.back"),8,height-26,Math.min(84,width/2-112),20,this::onClose);
        refresh();
    }

    private void refresh() {
        String q=query.strip().toLowerCase(Locale.ROOT);
        visible=projects.stream().filter(p -> (filter==0 || p.replaceExisting==(filter==2))
                && (p.name+" "+p.id).toLowerCase(Locale.ROOT).contains(q)).toList();
        scroll(0);
    }

    private void scroll(int by) {
        first=Math.clamp(first+by,0,Math.max(0,visible.size()-rows));
        for (int i=0;i<slots.size();i++) slots.get(i).visible=first+i<visible.size();
        up.active=first>0;
        down.active=first+rows<visible.size();
        edit.active=remove.active=chosen()!=null;
    }

    private DimensionProject chosen() {
        return visible.stream().skip(first).limit(rows).filter(p -> p.projectKey.equals(selected)).findFirst().orElse(null);
    }

    private void select(int row) {
        if (row+first>=visible.size()) return;
        var p=visible.get(row+first);
        if (selected.equals(p.projectKey)) open(p);
        else { selected=p.projectKey; scroll(0); }
    }

    private Component projectText(int row) {
        if (row+first>=visible.size()) return Component.empty();
        var p=visible.get(row+first);
        return Component.literal(p.name+" · "+p.id+" · ").append(label(changed.contains(p.projectKey)?"draft":"stored"));
    }

    private void open(DimensionProject p) {
        minecraft.gui.setScreen(new DimensionEditorScreen(home,this,p));
    }

    private void delete() {
        var p=chosen();
        if (p==null) return;
        String name=fit(p.name,Math.min(width-64,230));
        minecraft.gui.setScreen(new ProjectMessageScreen(tr("customdimensions.library.delete"),
                Component.translatable("customdimensions.library.delete_confirm",name),
                () -> minecraft.gui.setScreen(this), () -> {
            try { work.delete(p); }
            catch(IOException error) {
                CustomDimensionsMod.LOGGER.warn("Draft deletion failed",error);
                minecraft.gui.setScreen(new net.minecraft.client.gui.screens.AlertScreen(
                        () -> minecraft.gui.setScreen(this),title,tr("customdimensions.library.failed")));
                return;
            }
            minecraft.gui.setScreen(this);
        }));
    }

    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical) {
        if (y>=top && y<bottom && vertical!=0) { scroll(vertical>0?-1:1); return true; }
        return super.mouseScrolled(x,y,horizontal,vertical);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float dt) {
        g.fillGradient(0,0,width,height,0xC0101010,0xD0101010);
        super.extractRenderState(g,mx,my,dt);
        g.nextStratum();
        g.fill(8,2,34,28,0xFF505050);
        CustomDimensionsSprites.draw(g,CustomDimensionsSprites.GLOBE,13,7,16);
        String target=home.target().displayName().getString();
        if (!home.target().isGlobal()) target += " · " + home.target().folderName();
        g.text(font,fit(target,width-(width<540?48:330)),40,11,ScreenStyle.TEXT,true);
        int end=width-36, state=end-78, gen=width<420?state:state-130;
        g.fill(8,top,end,bottom,0x88101010);
        g.outline(8,top,end-8,bottom-top,0xFF505050);
        g.outline(end+4,top,24,bottom-top,0xFF505050);
        g.fill(9,top+1,end-1,top+15,0xDD252B2A);
        g.fill(9,top+15,end-1,top+16,0xFF596462);
        g.text(font,label("name"),12,top+4,0xFFB8C7C1,false);
        if(gen!=state) g.text(font,label("generator"),gen+4,top+4,0xFFB8C7C1,false);
        g.text(font,label("state"),state+4,top+4,0xFFB8C7C1,false);
        for(int x:new int[]{gen,state}) g.fill(x,top+1,x+1,bottom-1,0xFF39433F);
        if(visible.isEmpty()) {
            var empty=failed?tr("customdimensions.library.failed"):projects.isEmpty()
                    ?tr(home.target().isGlobal()?"customdimensions.library.empty_global":"customdimensions.library.empty_world")
                    :label("empty");
            int lineY=top+21;
            for(var line:font.split(empty,end-20)){
                if(lineY+9>=bottom)break;
                g.text(font,line,13,lineY,failed?0xFFFF7777:ScreenStyle.MUTED,false);
                lineY+=10;
            }
        }
        for(int i=0;i<rows && i+first<visible.size();i++) {
            var p=visible.get(first+i);
            int y=top+16+i*22;
            boolean current=p.projectKey.equals(selected);
            boolean warning=warnings.contains(p.id);
            g.fill(9,y,end-1,y+21,warning?0x44550000:current?0x44005533:0x22005500);
            if(slots.get(i).isHoveredOrFocused() || current)
                g.outline(9,y,end-10,22,slots.get(i).isHoveredOrFocused()?0xFFFFFFFF:0xFF78DDAA);
            String icon=switch(p.baseId){case "minecraft:the_nether" -> "netherrack";case "minecraft:the_end" -> "end_stone";default -> "grass_block";};
            CustomDimensionsSprites.draw(g,Identifier.withDefaultNamespace(icon),12,y+3,16);
            g.text(font,fit(p.name,gen-38),33,y+7,ScreenStyle.TEXT,true);
            if(gen!=state) g.text(font,fit(p.baseData.getAsJsonObject("generator").get("type").getAsString(),120),
                    gen+4,y+7,0xFF8FC7E8,false);
            g.text(font,label(warning?"unverified":changed.contains(p.projectKey)?"draft":"stored"),state+4,y+7,
                    warning?0xFFFF8877:changed.contains(p.projectKey)?0xFFEECC77:0xFF80E9A0,false);
        }
        var p=chosen();
        String detail=visible.isEmpty()?"":p==null?label("explain").getString():p.id+" · "+p.baseData.getAsJsonObject("generator").get("type").getAsString();
        g.text(font,fit(detail,width-22),11,bottom+7,0xFFB8C7C1,true);
        CustomDimensionsSprites.draw(g,CustomDimensionsSprites.SAVE,width/2-93,height-23,16);
    }

    @Override public void onClose() { minecraft.gui.setScreen(home); }
}
