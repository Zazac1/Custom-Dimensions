package fr.zazac1.customdimensions.client;

import com.google.gson.*;
import fr.zazac1.customdimensions.DimensionProject;
import java.util.*;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** One native multi-noise entry, including repeated biomes at different climate locations. */
final class ClimateEntryScreen extends WorkbenchScreen {
    private final Screen parent;private final JsonObject destination,edited;private final Set<String> biomes;private final Runnable remove;
    private final Map<String,String> invalid=new HashMap<>();private Button apply;
    ClimateEntryScreen(Screen parent,JsonObject row,Set<String> biomes,Runnable remove){
        super(Component.translatable("customdimensions.climate.title"));this.parent=parent;destination=row;edited=row.deepCopy();this.biomes=biomes;this.remove=remove;
    }
    @Override protected void init(){
        addRenderableOnly((g,x,y,d)->g.centeredText(font,title,width/2,10,ScreenStyle.TEXT));
        var form=addRenderableWidget(new EditorFormList(minecraft,12,30,width-24,height-70));
        form.action(null,Component.literal(edited.get("biome").getAsString()),()->minecraft.gui.setScreen(new DimensionChoiceScreen(this,"customdimensions.editor.choose_biome",new ArrayList<>(biomes),id->edited.addProperty("biome",id))),null);
        form.note(Component.translatable("customdimensions.climate.hint"));
        var p=edited.getAsJsonObject("parameters");
        for(String axis:DimensionProject.AXES)form.text("customdimensions.climate."+axis,invalid.getOrDefault(axis,p.get(axis).toString()),v->{
            try{JsonElement parsed=JsonParser.parseString(v);if(!DimensionProject.climateValue(parsed))throw new IllegalArgumentException();p.add(axis,parsed);invalid.remove(axis);}
            catch(RuntimeException e){invalid.put(axis,v);}refresh();
        },null);
        form.text("customdimensions.climate.offset",invalid.getOrDefault("offset",p.get("offset").toString()),v->{
            try{double value=Double.parseDouble(v);if(!Double.isFinite(value)||value<0||value>1)throw new IllegalArgumentException();p.addProperty("offset",value);invalid.remove("offset");}
            catch(RuntimeException e){invalid.put("offset",v);}refresh();
        },"customdimensions.climate.offset_hint");
        int w=Math.min(105,(width-32)/3);
        apply=addRenderableWidget(Button.builder(Component.translatable("customdimensions.json.apply"),b->{destination.add("biome",edited.get("biome"));destination.add("parameters",edited.get("parameters").deepCopy());minecraft.gui.setScreen(parent);}).bounds(width/2+w/2+6,height-28,w,20).build());
        addRenderableWidget(Button.builder(Component.translatable("customdimensions.editor.remove"),b->{remove.run();minecraft.gui.setScreen(parent);}).bounds(width/2-w/2,height-28,w,20).build());
        addRenderableWidget(Button.builder(Component.translatable("customdimensions.button.back"),b->onClose()).bounds(width/2-w*3/2-6,height-28,w,20).build());refresh();
    }
    private void refresh(){if(apply!=null)apply.active=invalid.isEmpty();}
    @Override public void onClose(){minecraft.gui.setScreen(!invalid.isEmpty()||!edited.equals(destination)?new DraftDiscardScreen(this,parent):parent);}
}
