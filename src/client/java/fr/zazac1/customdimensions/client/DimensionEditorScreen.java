package fr.zazac1.customdimensions.client;
import fr.zazac1.customdimensions.*;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
/** Local draft. Opening a loaded template never mutates its generator or biome source. */
public final class DimensionEditorScreen extends WorkbenchScreen {
    private final HomeScreen home; private final Screen parent;
    private final DimensionCatalog.Snapshot catalog;
    final DimensionProject draft;
    private String saved; private String tab="general"; private String notice="";
    private String newId;
    private EditorFormList form,preview; private Button save,export;
    private final Map<String,String> invalidInputs=new HashMap<>();
    DimensionEditorScreen(HomeScreen home,Screen parent,DimensionProject existing) {
        super(Component.translatable("customdimensions.editor.title")); this.home=home;this.parent=parent;
        catalog=DimensionCatalog.forWorld(home.target().isGlobal()?null:Path.of(home.target().savePath()));
        if(existing==null) {
            draft=new DimensionProject();draft.id=home.workspace().newId(catalog);draft.name=Component.translatable("customdimensions.editor.default_name").getString();
            var base=catalog.dimensions().get("minecraft:overworld");
            if(base==null)draft.useTemplate("minecraft:overworld",DimensionCatalog.vanilla().getAsJsonObject("dimensions").get("minecraft:overworld").toString(),catalog.noise());
            else draft.useTemplate(base.id(),base.json(),catalog.noise());
        } else draft=existing.copy();
        newId=draft.replaceExisting?home.workspace().newId(catalog):draft.id;
        saved=snapshot();
    }
    void demoTab(String value){tab=value;}
    private String snapshot(){return new com.google.gson.Gson().toJson(draft);}
    public DimensionProject project(){return draft.copy();}
    @Override protected void init() {
        addRenderableOnly((g,x,y,d)->{
            CustomDimensionsSprites.draw(g,CustomDimensionsSprites.GLOBE,14,6,16);
            String header=title.getString()+"  ·  "+home.target().displayName().getString();
            if(font.width(header)<=width-76)g.centeredText(font,header,width/2,10,0xFFFFDD88);
            else {
                g.centeredText(font,title,width/2,5,0xFFFFDD88);
                g.centeredText(font,font.plainSubstrByWidth(home.target().displayName().getString(),width-76),width/2,17,ScreenStyle.MUTED);
            }
            String error=invalidInputs.isEmpty()?draft.problem():"source";
            Component status=Component.translatable(error!=null?"customdimensions.editor.error."+error:!notice.isEmpty()?notice:"customdimensions.editor.local_only");
            ScreenStyle.status(g,font,status,width,height-51,2,error==null?ScreenStyle.MUTED:0xFFFF7777);
        });
        var help=Component.translatable("customdimensions.home.help");
        addRenderableWidget(Button.builder(Component.literal("?"),b->minecraft.gui.setScreen(
                new DimensionHelpScreen(this,false)))
                .tooltip(Tooltip.create(help)).createNarration(n->help.copy()).bounds(width-32,4,20,20).build());
        GuideSettings.load();
        boolean split=width>=540 && !GuideSettings.tabs;
        int left=split?(width-36)*55/100:width-24;
        if(split && tab.equals("preview"))tab="source";
        String[] tabs=split?new String[]{"general","biomes","source"}:new String[]{"general","biomes","source","preview"};
        int tabWidth=(left-4*(tabs.length-1))/tabs.length;
        for(int i=0;i<tabs.length;i++) {String value=tabs[i];Button b=addRenderableWidget(Button.builder(Component.translatable("customdimensions.editor.tab."+value),button->{tab=value;rebuildWidgets();}).bounds(12+i*(tabWidth+4),34,tabWidth,20).build());b.active=!value.equals(tab);}
        form=addRenderableWidget(new EditorFormList(minecraft,12,60,left,Math.max(40,height-118)));
        preview=split?addRenderableWidget(new EditorFormList(minecraft,left+24,34,width-36-left,height-92)):tab.equals("preview")?form:null;
        switch(tab){
            case "general" -> general();
            case "biomes" -> biomes();
            case "source" -> source();
        }
        int w=Math.min(134,(width-24)/3);
        addRenderableWidget(Button.builder(Component.translatable("customdimensions.button.back"),b->onClose()).bounds(width/2-w*3/2-6,height-28,w,20).build());
        save=addRenderableWidget(Button.builder(Component.translatable("customdimensions.editor.save"),b->save()).bounds(width/2-w/2,height-28,w,20).build());
        export=addRenderableWidget(Button.builder(Component.translatable("customdimensions.editor.export"),b->export()).bounds(width/2+w/2+6,height-28,w,20).build());
        refresh();
    }
    private void general() {
        form.text("customdimensions.editor.name",draft.name,v->{draft.name=v;refresh();},null);
        form.action("customdimensions.editor.mode",Component.translatable(draft.replaceExisting?"customdimensions.editor.replace":"customdimensions.editor.new"),()->{
            if(!draft.replaceExisting)newId=draft.id;draft.replaceExisting=!draft.replaceExisting;draft.id=draft.replaceExisting?draft.baseId:newId;rebuildWidgets();
        },null);
        form.action("customdimensions.editor.template",Component.literal(draft.baseId),()->minecraft.gui.setScreen(new DimensionChoiceScreen(this,"customdimensions.editor.template",new ArrayList<>(catalog.dimensions().keySet()),id->{
            confirmReset(()->{draft.useTemplate(id,catalog.dimensions().get(id).json(),catalog.noise());if(draft.replaceExisting)draft.id=id;});
        })),null);
        var id=form.text("customdimensions.editor.id",draft.id,v->{draft.id=v;refresh();},"customdimensions.editor.id_hint");id.setEditable(!draft.replaceExisting);
        form.action("customdimensions.editor.type",draft.dimensionType.isEmpty()?DimensionPreview.tr("inline"):Component.literal(draft.dimensionType),()->minecraft.gui.setScreen(new DimensionChoiceScreen(this,"customdimensions.editor.type",new ArrayList<>(catalog.types()),idValue->{if(!idValue.equals(draft.dimensionType)){draft.customType=null;draft.dimensionType=idValue;}})),null);
        String generator=draft.baseData.getAsJsonObject("generator").get("type").getAsString();
        form.action("customdimensions.work.generator",Component.literal(generator),()->minecraft.gui.setScreen(
                new DimensionChoiceScreen(this,"customdimensions.work.generator",List.of("minecraft:noise","minecraft:flat"),kind->
                    confirmReset(()->draft.generator(kind.equals("minecraft:flat")
                            ?GenerationSettings.flat("minecraft:plains",List.of(new GenerationSettings.Layer("minecraft:bedrock",1),
                                    new GenerationSettings.Layer("minecraft:dirt",2),new GenerationSettings.Layer("minecraft:grass_block",1)),true,false)
                            :GenerationSettings.noise("minecraft:overworld",GenerationSettings.fixed("minecraft:plains")),catalog.noise())))),
                "customdimensions.preview.reset");
        if(draft.noiseData!=null)form.text("customdimensions.editor.sea_level",draft.seaLevel,v->{draft.seaLevel=v;refresh();},"customdimensions.editor.sea_level_hint");
        if(draft.replaceExisting)form.note(Component.translatable("customdimensions.editor.replace_warning"));
    }
    private void confirmReset(Runnable apply) {
        Runnable back=()->minecraft.gui.setScreen(this);
        minecraft.gui.setScreen(new ProjectMessageScreen(DimensionPreview.tr("confirm"),DimensionPreview.tr("reset"),back,()->{
            try{apply.run();invalidInputs.clear();notice="";}
            catch(RuntimeException invalid){notice="customdimensions.editor.error.template";}
            back.run();
        }));
    }
    private void biomes() {
        form.note(Component.translatable(catalog.world()==null?"customdimensions.editor.candidates":"customdimensions.editor.loaded"));

        var generator=draft.baseData.getAsJsonObject("generator");
        if("minecraft:flat".equals(generator.get("type").getAsString()) && generator.has("settings") && generator.get("settings").isJsonObject()){
            var settings=generator.getAsJsonObject("settings");
            if(settings.has("biome") && settings.get("biome").isJsonPrimitive())biomeChoice(settings,"biome");
            else form.note(Component.translatable("customdimensions.editor.inline_source"));
            return;
        }
        var source=draft.source();
        if(source==null||!draft.canChangeSource()){form.note(Component.translatable("customdimensions.editor.unsupported_generator"));return;}
        String type=source.has("type")?source.get("type").getAsString():"";
        form.action("customdimensions.editor.distribution",Component.literal(type),()->minecraft.gui.setScreen(new DimensionChoiceScreen(this,"customdimensions.editor.distribution",List.of("minecraft:fixed","minecraft:multi_noise","minecraft:checkerboard","minecraft:the_end"),value->{
            var s=new com.google.gson.JsonObject();s.addProperty("type",value);
            if(value.equals("minecraft:fixed"))s.addProperty("biome","minecraft:plains");
            if(value.equals("minecraft:multi_noise")) {var rows=new com.google.gson.JsonArray();rows.add(climateRow("minecraft:plains"));s.add("biomes",rows);}
            if(value.equals("minecraft:checkerboard")){var rows=new com.google.gson.JsonArray();rows.add("minecraft:plains");s.add("biomes",rows);s.addProperty("scale",2);}
            draft.source(s);invalidInputs.clear();
        })),"customdimensions.editor.change_source_hint");
        form.action(null,Component.translatable("customdimensions.editor.source_json"),()->jsonSource(),null);
        form.note(Component.translatable("customdimensions.editor.native_hint"));
        boolean named=true;
        if(type.equals("minecraft:fixed"))named=source.get("biome").isJsonPrimitive();
        if(type.equals("minecraft:checkerboard"))named=source.get("biomes").isJsonArray()&&source.getAsJsonArray("biomes").asList().stream().allMatch(com.google.gson.JsonElement::isJsonPrimitive);
        if(type.equals("minecraft:multi_noise"))named=source.has("preset")?source.get("preset").isJsonPrimitive():source.getAsJsonArray("biomes").asList().stream().allMatch(row->row.getAsJsonObject().get("biome").isJsonPrimitive());
        if(!named){form.note(Component.translatable("customdimensions.editor.inline_source"));return;}
        if(type.equals("minecraft:fixed"))biomeChoice(source,"biome");
        else if(type.equals("minecraft:multi_noise")){
            if(source.has("preset")){
                form.note(Component.translatable("customdimensions.editor.preset_hint",source.get("preset").getAsString()));
                var template=catalog.dimensions().get(draft.baseId);
                com.google.gson.JsonArray resolved=null;
                if(template!=null&&!template.sourceDetails().isBlank()){var details=com.google.gson.JsonParser.parseString(template.sourceDetails()).getAsJsonObject();if(details.has("source")&&details.getAsJsonObject("source").has("preset")&&source.get("preset").equals(details.getAsJsonObject("source").get("preset")))resolved=details.getAsJsonArray("resolved_climate_parameters");}
                if(resolved!=null){var entries=resolved.deepCopy();form.action(null,Component.translatable("customdimensions.editor.expand_preset"),()->{source.remove("preset");source.add("biomes",entries);rebuildWidgets();},null);}
                else form.note(Component.translatable("customdimensions.editor.preset_unavailable"));
            }else{
                var rows=source.getAsJsonArray("biomes");
                for(int n=0;n<rows.size();n++){int index=n;var row=rows.get(n).getAsJsonObject();
                    form.action(null,Component.literal((n+1)+" · "+row.get("biome").getAsString()),()->minecraft.gui.setScreen(new ClimateEntryScreen(this,row,biomesForChoice(),()->{rows.remove(index);rebuildWidgets();})),null);
                }
                form.action(null,Component.translatable("customdimensions.editor.add_biome"),()->{rows.add(climateRow("minecraft:plains"));rebuildWidgets();},null);
            }
        }else if(type.equals("minecraft:checkerboard")){
            form.text("customdimensions.editor.scale",invalidInputs.getOrDefault("scale",source.has("scale")?source.get("scale").getAsString():"2"),v->{try{source.addProperty("scale",Integer.parseInt(v));invalidInputs.remove("scale");}catch(NumberFormatException e){invalidInputs.put("scale",v);}refresh();},"customdimensions.editor.scale_hint");
            var rows=source.getAsJsonArray("biomes");
            for(int n=0;n<rows.size();n++){int index=n;form.action(null,Component.literal(rows.get(n).getAsString()),()->minecraft.gui.setScreen(new DimensionChoiceScreen(this,"customdimensions.editor.choose_biome",new ArrayList<>(biomesForChoice()),id->rows.set(index,new com.google.gson.JsonPrimitive(id)))),null);
                form.action(null,Component.translatable("customdimensions.editor.remove"),()->{rows.remove(index);rebuildWidgets();},null);}
            form.action(null,Component.translatable("customdimensions.editor.add_biome"),()->minecraft.gui.setScreen(new DimensionChoiceScreen(this,"customdimensions.editor.choose_biome",new ArrayList<>(biomesForChoice()),id->rows.add(id))),null);
        }else if(!type.equals("minecraft:the_end"))form.note(Component.translatable("customdimensions.editor.modded_source"));
    }
    private Set<String> biomesForChoice(){
        if(catalog.world()!=null || home.workspace().index().isEmpty())return catalog.biomes();
        var names=new TreeSet<>(catalog.biomes());
        names.addAll(home.workspace().index().orElseThrow().entries().keySet());
        return names;
    }
    private void biomeChoice(com.google.gson.JsonObject row,String key){form.action(null,Component.literal(row.get(key).getAsString()),()->minecraft.gui.setScreen(new DimensionChoiceScreen(this,"customdimensions.editor.choose_biome",new ArrayList<>(biomesForChoice()),id->row.addProperty(key,id))),null);}
    static com.google.gson.JsonObject climateRow(String biome){
        var row=new com.google.gson.JsonObject();row.addProperty("biome",biome);var p=new com.google.gson.JsonObject();for(String axis:DimensionProject.AXES)p.addProperty(axis,0);p.addProperty("offset",0);row.add("parameters",p);return row;
    }
    private void jsonSource(){minecraft.gui.setScreen(new NativeJsonScreen(this,"customdimensions.editor.source_json",draft.source(),DimensionProject::validSource,value->{draft.source(value);invalidInputs.clear();}));}
    private void source() {
        form.note(Component.translatable(catalog.world()==null?"customdimensions.editor.candidates":"customdimensions.editor.loaded"));
        form.note(Component.translatable("customdimensions.editor.source_hint"));
        form.action(null,Component.translatable("customdimensions.editor.generator_json"),()->minecraft.gui.setScreen(new NativeJsonScreen(this,"customdimensions.editor.generator_json",nativeData().getAsJsonObject("generator"),value->value.has("type")&&value.get("type").isJsonPrimitive()&&DimensionProject.validId(value.get("type").getAsString())&&(!value.has("biome_source")||DimensionProject.validSource(value.getAsJsonObject("biome_source"))),value->{draft.generator(value,catalog.noise());invalidInputs.clear();})),null);
        form.action(null,Component.translatable("customdimensions.editor.dimension_json"),()->minecraft.gui.setScreen(new NativeJsonScreen(this,"customdimensions.editor.dimension_json",draft.dimensionJson(),value->{var test=draft.copy();test.useTemplate(draft.baseId,value.toString(),catalog.noise());return test.problem()==null;},value->{draft.useTemplate(draft.baseId,value.toString(),catalog.noise());invalidInputs.clear();})),null).active=draft.problem()==null;
        if(draft.noiseData!=null)form.action(null,Component.translatable("customdimensions.editor.noise_json"),()->minecraft.gui.setScreen(new NativeJsonScreen(this,"customdimensions.editor.noise_json",noise(),value->value.has("noise")&&value.has("noise_router")&&value.has("material_rule")&&value.has("sea_level"),value->{draft.noiseData=value.deepCopy();draft.baseData.getAsJsonObject("generator").add("settings",value.deepCopy());draft.seaLevel="";})),null);
        String pretty=new com.google.gson.GsonBuilder().setPrettyPrinting().serializeNulls().create().toJson(nativeData());
        if(pretty.length()>24000) { pretty=pretty.substring(0,24000);form.note(Component.translatable("customdimensions.editor.source_truncated")); }
        form.note(Component.literal(pretty));
    }
    private com.google.gson.JsonObject nativeData(){
        return draft.problem()==null?draft.dimensionJson():draft.baseData.deepCopy();
    }
    private com.google.gson.JsonObject noise(){
        var settings=nativeData().getAsJsonObject("generator").get("settings");
        return settings!=null && settings.isJsonObject()?settings.getAsJsonObject():draft.noiseData;
    }
    private void refresh(){
        if(notice.equals("customdimensions.editor.saved")&&!saved.equals(snapshot()))notice="";
        if(preview!=null)DimensionPreview.show(preview,catalog,draft,home.workspace().index());
        if(save!=null)save.active=export.active=invalidInputs.isEmpty()&&draft.problem()==null
                && DimensionValidation.inspect(catalog,home.workspace().index(),List.of(draft)).errors().isEmpty();
    }
    private void save() {
        try{home.workspace().put(draft);saved=snapshot();notice="customdimensions.editor.saved";}
        catch(java.io.IOException|RuntimeException error){notice=error.getMessage()!=null&&error.getMessage().contains("Duplicate project or dimension identifier")?"customdimensions.editor.duplicate_id":"customdimensions.editor.save_failed";CustomDimensionsMod.LOGGER.warn("Cannot save dimension draft",error);}
    }
    private void export() {
        try {
            Path file=DimensionProjectStore.export(home.target(),minecraft.gameDirectory.toPath().resolve("exports/customdimensions"),List.of(draft),home.workspace().index());
            minecraft.gui.setScreen(ProjectMessageScreen.exported(this,file,Component.translatable("customdimensions.editor.exported"),
                    Component.translatable("customdimensions.files.dependencies").append("\n").append(Component.translatable("customdimensions.work.install"))));
        }catch(java.io.IOException|RuntimeException error){notice="customdimensions.editor.export_failed";CustomDimensionsMod.LOGGER.warn("Cannot export dimension draft",error);}
    }
    @Override public void onClose(){minecraft.gui.setScreen(!invalidInputs.isEmpty()||!saved.equals(snapshot())?new DraftDiscardScreen(this,parent):parent);}
}
