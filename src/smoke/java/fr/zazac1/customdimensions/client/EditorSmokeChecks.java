package fr.zazac1.customdimensions.client;

import fr.zazac1.customdimensions.client.integration.PartnerLink;

import com.google.gson.*;
import fr.zazac1.customdimensions.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.components.events.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

/** Exercises actual native controls, isolated local persistence and the export UI. */
final class EditorSmokeChecks {
    private final Minecraft client=Minecraft.getInstance();
    private HomeScreen home;private DimensionEditorScreen editor;private Screen parent;private String id;
    private Path library;
    private void require(boolean value,String error){if(!value)throw new AssertionError(error);}
    private List<GuiEventListener> controls(GuiEventListener root){
        var result=new ArrayList<GuiEventListener>();result.add(root);
        if(root instanceof ContainerEventHandler container)for(var child:container.children())result.addAll(controls(child));return result;
    }
    private Button button(Screen screen,String key){String text=key.startsWith("customdimensions.")?Component.translatable(key).getString():key;return controls(screen).stream().filter(Button.class::isInstance).map(Button.class::cast).filter(b->b.getMessage().getString().equals(text)).findFirst().orElseThrow(()->new AssertionError("Missing button "+text));}
    private EditBox field(Screen screen,String key){String text=Component.translatable(key).getString();return controls(screen).stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).filter(b->b.getMessage().getString().equals(text)).findFirst().orElseThrow(()->new AssertionError("Missing field "+text));}
    private void press(Button b){require(b.active,"Disabled button: "+b.getMessage());b.onPress(new InputWithModifiers(){public int input(){return 0;}public int modifiers(){return 0;}});}
    private void press(Screen screen,String key){press(button(screen,key));}
    private Screen current(){return client.gui.screen();}
    Screen catalog(Screen title){
        home=new HomeScreen(title,EditorTarget.GLOBAL,false);
        client.gui.setScreen(home);
        press(home.children().stream().filter(Button.class::isInstance).map(Button.class::cast).toList().get(4));
        require(current() instanceof DimensionCatalogScreen,"Catalog missing");
        return current();
    }
    Screen smallCatalog(){
        client.getWindow().setWindowed(854,480);
        client.options.guiScale().set(1);
        client.resizeGui();
        return current();
    }
    void verifyCatalog(){
        // The released Biomes beta 1 owns scale 3, capped by Minecraft at 2 in this window.
        boolean managed=PartnerLink.available() && client.options.guiScale().get()==2;
        int scale=managed?2:1;
        require(client.getWindow().getWidth()==854 && client.getWindow().getHeight()==480
                && current().width==854/scale && current().height==480/scale,
                "Wrong catalog resolution "+current().width+"x"+current().height+", preference "+client.options.guiScale().get());
        var screen=current();
        var search=controls(screen).stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).findFirst().orElseThrow();
        search.setValue("unlisted");require(!button(screen,"customdimensions.preview.new").active,"Stale selection");
        search.setValue("nether");press(screen,"customdimensions.preview.replace");
        var p=((DimensionEditorScreen)current()).project();
        require(p.replaceExisting&&p.id.equals("minecraft:the_nether"),"Wrong replacement");
        current().onClose();require(current()==screen,"Lost catalog");
        press(screen,"customdimensions.preview.new");
        editor=(DimensionEditorScreen)current();
        require(!editor.project().replaceExisting&&!editor.project().id.startsWith("minecraft:"),"Unsafe creation");
        press(editor,"minecraft:noise");press(current(),"minecraft:flat");current().onClose();
        require(editor.project().canChangeSource(),"Cancel changed generator");
        press(editor,"minecraft:noise");press(current(),"minecraft:flat");press(current(),Component.translatable("gui.yes").getString());
        require(!editor.project().canChangeSource()&&editor.project().problem()==null,"Flat generator failed");
    }
    Screen flat(){client.getWindow().setWindowed(1920,1080);client.options.guiScale().set(3);client.resizeGui();press(editor,"customdimensions.editor.tab.biomes");return editor;}
    void verifyFlat(){
        press(editor,"minecraft:plains");press(current(),"minecraft:forest");
        require(editor.project().dimensionJson().getAsJsonObject("generator").getAsJsonObject("settings").get("biome").getAsString().equals("minecraft:forest"),"Flat biome not edited");
    }
    Screen create(Screen title){
        parent=title;home=new HomeScreen(title,EditorTarget.GLOBAL,false);client.gui.setScreen(home);
        try{
            var installed=DimensionCatalog.class.getDeclaredField("installed");installed.setAccessible(true);var original=(DimensionCatalog.Snapshot)installed.get(null);
            try{installed.set(null,new DimensionCatalog.Snapshot(null,original.biomes(),original.types(),original.noise(),Map.of(),1));require(new DimensionEditorScreen(home,home,null).project().problem()==null,"No safe starter when resource overrides are ambiguous");}
            finally{installed.set(null,original);}
        }catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
        // The home uses custom-drawn labels; its fourth native button is Create.
        var buttons=home.children().stream().filter(Button.class::isInstance).map(Button.class::cast).toList();press(buttons.get(3));editor=(DimensionEditorScreen)current();
        id="customdimensions_smoke:ui_"+UUID.randomUUID().toString().replace("-","");
        field(editor,"customdimensions.editor.id").setValue(id);field(editor,"customdimensions.editor.name").setValue("Validation native");
        library=client.gameDirectory.toPath().resolve("config/customdimensions-projects.json");return editor;
    }
    void verifyGeneral(){require(editor.project().problem()==null,"New draft invalid");require(editor.project().source().has("preset"),"Native preset changed just by opening editor");}
    Screen biomes(){press(editor,"customdimensions.editor.tab.biomes");return editor;}
    void selectClimate(){
        press(editor,"minecraft:multi_noise");press(current(),"minecraft:checkerboard");field(editor,"customdimensions.editor.scale").setValue("invalid");
        require(!button(editor,"customdimensions.editor.save").active,"Invalid checkerboard scale accepted");
        press(editor,"minecraft:checkerboard");press(current(),"minecraft:multi_noise");require(button(editor,"customdimensions.editor.save").active,"Source change retained an obsolete invalid field");
        press(editor,"minecraft:multi_noise");require(current() instanceof DimensionChoiceScreen,"Source selector absent");press(current(),"minecraft:multi_noise");
        require(current()==editor,"Source chooser lost draft");require(!editor.project().source().has("preset"),"Explicit native source change failed");
    }
    Screen climate(){press(editor,"1 · minecraft:plains");require(current() instanceof ClimateEntryScreen,"Climate entry editor absent");return current();}
    void editClimate(){
        Screen climate=current();field(climate,"customdimensions.climate.temperature").setValue("[1,-1]");require(!button(climate,"customdimensions.json.apply").active,"Reversed range accepted");
        field(climate,"customdimensions.climate.temperature").setValue("[-0.8,0.4]");field(climate,"customdimensions.climate.offset").setValue("1.1");require(!button(climate,"customdimensions.json.apply").active,"Invalid offset accepted");
        field(climate,"customdimensions.climate.offset").setValue("0.2");press(climate,"minecraft:plains");
        var search=current().children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).findFirst().orElseThrow();search.setValue("minecraft:forest");press(current(),"minecraft:forest");
        require(current()==climate&&field(climate,"customdimensions.climate.temperature").getValue().equals("[-0.8,0.4]"),"Biome picker lost climate draft");press(climate,"customdimensions.json.apply");
        require(editor.project().source().getAsJsonArray("biomes").get(0).getAsJsonObject().get("biome").getAsString().equals("minecraft:forest"),"Selected biome not saved to draft");
    }
    Screen json(){press(editor,"customdimensions.editor.source_json");return current();}
    void editJson(){
        var field=current().children().stream().filter(MultiLineEditBox.class::isInstance).map(MultiLineEditBox.class::cast).findFirst().orElseThrow();
        var before=editor.project().source();field.setValue("{ invalid");require(!button(current(),"customdimensions.json.apply").active&&editor.project().source().equals(before),"Invalid JSON changed draft");
        field.setValue("{\"type\":\"minecraft:fixed\",\"type\":\"minecraft:the_end\"}");
        require(!button(current(),"customdimensions.json.apply").active,"Duplicate accepted");
        field.setValue(before.toString());press(current(),"customdimensions.json.apply");require(current()==editor,"JSON editor lost parent");
        press(editor,"customdimensions.editor.save");
        try{require(!Files.exists(library) && home.workspace().list().stream().anyMatch(p->p.id.equals(id)),"Staging wrote a file or lost draft");
            var other=EditorTarget.world(client.getLevelSource().getBaseDir().resolve("cd-fixture-00"),"Same name");require(DimensionProjectStore.list(other).isEmpty(),"Project leaked to another target");
            var copy=home.workspace().list().stream().filter(p->p.id.equals(id)).findFirst().orElseThrow();copy.source().addProperty("test","unchanged original");require(!editor.project().source().has("test"),"Stored draft shares nested objects");
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    Screen nativeData(){press(editor,"customdimensions.editor.tab.source");return editor;}
    void editNoise(){
        press(editor,"customdimensions.editor.noise_json");var field=current().children().stream().filter(MultiLineEditBox.class::isInstance).map(MultiLineEditBox.class::cast).findFirst().orElseThrow();
        var noise=JsonParser.parseString(field.getValue()).getAsJsonObject();noise.addProperty("sea_level",68);field.setValue(noise.toString());press(current(),"customdimensions.json.apply");
        require(editor.project().dimensionJson().getAsJsonObject("generator").getAsJsonObject("settings").get("sea_level").getAsInt()==68,"Native terrain JSON not applied to draft");
    }
    Screen dimensionJson(){press(editor,"customdimensions.editor.dimension_json");return current();}
    void editDimensionJson(){
        var field=current().children().stream().filter(MultiLineEditBox.class::isInstance).map(MultiLineEditBox.class::cast).findFirst().orElseThrow();var expected=editor.project().dimensionJson();
        field.setValue("{}");require(!button(current(),"customdimensions.json.apply").active,"Invalid dimension accepted");field.setValue(expected.toString());press(current(),"customdimensions.json.apply");
        require(editor.project().dimensionJson().equals(expected),"Full dimension JSON round trip changed fields");press(editor,"customdimensions.editor.save");
    }
    Screen export(){press(editor,"customdimensions.editor.export");return current();}
    void verifyExport(){
        require(current() instanceof ProjectMessageScreen && button(current(),"customdimensions.preview.copy").active,"Missing export path action");
        try{
            Path folder=client.gameDirectory.toPath().resolve("exports/customdimensions");Path file;
            try(var files=Files.list(folder)){file=files.filter(p->p.toString().endsWith(".zip")).max(Comparator.comparingLong(p->p.toFile().lastModified())).orElseThrow();}
            try(var zip=new java.util.zip.ZipFile(file.toFile())){
                var entry=zip.getEntry("data/customdimensions_smoke/dimension/"+id.split(":")[1]+".json");require(entry!=null,"Datapack dimension missing");
                var json=JsonParser.parseString(new String(zip.getInputStream(entry).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));require(json.equals(editor.project().dimensionJson()),"Export differs from saved native draft");
                require(zip.getEntry("pack.mcmeta")!=null,"Missing native pack metadata");
                try(var stream=zip.getInputStream(zip.getEntry(DimensionPack.REPORT))){
                    var report=StrictJson.object(stream.readAllBytes());
                    require(!report.get("live_registry").getAsBoolean() && report.get("format_version").getAsInt()==1,
                            "Global exporter used a live registry");
                    require(report.getAsJsonArray("references").asList().stream().map(JsonElement::getAsJsonObject)
                            .anyMatch(r->r.get("id").getAsString().equals("minecraft:forest") &&
                                    r.get("status").getAsString().equals("CANDIDATE")), "Missing offline forest reference");
                }
            }
            require(!Files.exists(client.getLevelSource().getBaseDir().resolve("cd-fixture-00/datapacks")),"Export installed itself into selected world");
            current().onClose();require(current()==editor,"Export alert lost draft");
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    Screen reopen(){editor.onClose();require(current()==home,"Saved editor did not return home");client.gui.setScreen(new DimensionLibraryScreen(home));press(current(),"customdimensions.home.save");current().onClose();press(current(),"");press(current(),"customdimensions.work.edit");editor=(DimensionEditorScreen)current();return editor;}
    void verifyReopen(){require(editor.project().source().getAsJsonArray("biomes").get(0).getAsJsonObject().getAsJsonObject("parameters").get("temperature").getAsJsonArray().get(0).getAsDouble()==-0.8,"Reopened climate differs");}
    Screen discard(){field(editor,"customdimensions.editor.name").setValue("Unsaved name");editor.onClose();require(current() instanceof DraftDiscardScreen,"No dirty-draft confirmation");return current();}
    void verifyDiscard(){current().onClose();require(current()==editor&&editor.project().name.equals("Unsaved name"),"Cancel lost draft");editor.onClose();press(current(),"customdimensions.editor.discard.confirm");require(current() instanceof DimensionLibraryScreen,"Discard lost library parent");}
    Screen ioFailure(){client.gui.setScreen(new DimensionEditorScreen(home,home,null));editor=(DimensionEditorScreen)current();return editor;}
    void verifyIoFailure(){
        try{
            byte[] original=Files.readAllBytes(library);home.workspace().discard();
            try{
                Files.writeString(library,"not json");press(editor,"customdimensions.editor.save");require(Files.readString(library).equals("not json")&&current()==editor,"Corrupt library overwritten");
            }finally{Files.write(library,original);}
            Path temporary=library.resolveSibling(library.getFileName()+".tmp");require(!Files.exists(temporary),"Stale temporary project file");Files.createDirectory(temporary);
            try{press(editor,"customdimensions.editor.save");
            require(home.workspace().dirty(),"Staging failed");
            home.saveWork(editor,()->{throw new AssertionError("Unexpected write");});
            require(current() instanceof ProjectMessageScreen,"No save failure alert");
            current().onClose();
            require(Arrays.equals(original,Files.readAllBytes(library))&&current()==editor&&home.workspace().dirty(),"Failed write changed library or lost draft");}finally{Files.delete(temporary);}
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    Screen compact(){client.getWindow().setWindowed(960,720);client.options.guiScale().set(3);client.resizeGui();client.gui.setScreen(editor);if(button(editor,"customdimensions.editor.tab.biomes").active)press(editor,"customdimensions.editor.tab.biomes");return editor;}
    void verifyCompact(){require(editor.width>=320,"Unexpected minimum viewport");client.getWindow().setWindowed(1920,1080);client.resizeGui();}
    Screen compactJson(){compact();press(editor,"customdimensions.editor.source_json");return current();}
    void verifyCompactJson(){require(current() instanceof NativeJsonScreen,"Compact JSON editor absent");current().onClose();client.getWindow().setWindowed(1920,1080);client.resizeGui();}
    static void live(HomeScreen home){
        var self=new EditorSmokeChecks();var catalog=DimensionCatalog.forWorld(Path.of(home.target().savePath()));self.require(catalog.world()!=null&&catalog.dimensions().containsKey("minecraft:the_nether"),"Loaded world catalogue absent");
        var p=new DimensionProject();p.name="Live preset";var t=catalog.dimensions().get("minecraft:the_nether");p.useTemplate(t.id(),t.json(),catalog.noise());
        var e=new DimensionEditorScreen(home,home,p);self.client.gui.setScreen(e);self.press(e,"customdimensions.editor.tab.biomes");self.press(e,"customdimensions.editor.expand_preset");
        self.require(e.project().source().getAsJsonArray("biomes").size()>1&&!e.project().source().has("preset"),"Native climate preset expansion failed");
        e.draft.source(GenerationSettings.fixed("example:missing"));
        self.press(e,"customdimensions.editor.export");
        self.require(self.current()==e && e.project().source().get("biome").getAsString().equals("example:missing"),
                "Unresolved live reference exported or draft lost");
        e.draft.source(GenerationSettings.fixed("minecraft:forest"));
        self.press(e,"customdimensions.editor.export");
        self.require(self.current() instanceof ProjectMessageScreen,"Repaired live export failed");
        self.client.gui.setScreen(home);
    }
}
