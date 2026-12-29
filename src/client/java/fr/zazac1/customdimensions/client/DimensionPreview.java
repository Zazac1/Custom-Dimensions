package fr.zazac1.customdimensions.client;

import fr.zazac1.customdimensions.*;
import java.util.*;
import net.minecraft.network.chat.Component;

/** Display actual native values and the same dependency report as the generated data pack. */
final class DimensionPreview {
    static net.minecraft.network.chat.MutableComponent tr(String key, Object... args) {
        return Component.translatable("customdimensions.preview."+key,args);
    }

    static void show(EditorFormList pane, DimensionCatalog.Snapshot registry,
                     DimensionProject draft, Optional<BiomeExportIndex> index) {
        pane.clearRows();
        pane.note(tr("title").withColor(0xFFDD88).append("  ").append(Component.literal(draft.id).withColor(0xFFFFFF)));
        if (draft.problem()!=null) {
            pane.note(Component.translatable("customdimensions.editor.error."+draft.problem()).withColor(0xFF7777));
            return;
        }
        var report=DimensionValidation.inspect(registry,index,List.of(draft));
        var json=draft.dimensionJson();
        var gen=json.getAsJsonObject("generator");
        var settings=gen.get("settings");
        var sea=settings!=null && settings.isJsonObject()?settings.getAsJsonObject():draft.noiseData;
        if(draft.customNoise!=null) sea=draft.customNoise.data();
        if(sea!=null && sea.has("sea_level") && sea.get("sea_level").isJsonPrimitive())
            pane.note(tr("sea").append("  "+sea.get("sea_level").getAsString()));
        if(json.get("type").isJsonObject())pane.note(tr("inline"));
        for(String error:report.errors())pane.note(Component.literal(error).withColor(0xFF7777));
        if(!report.missing().isEmpty())pane.note(tr("missing").withColor(0xFF8888));
        // Repeated native climate rows must remain distinct in the project.
        var groups=new LinkedHashMap<String,Integer>();
        for(var ref:report.references()){
            String key=ref.status().name()+" "+ref.kind().name()+" "+ref.id();
            groups.merge(key,1,Integer::sum);
        }
        for(var group:groups.entrySet()){
            var key=group.getKey().split(" ",3);
            int color=switch(key[0]){
                case "MISSING" -> 0xFF7777;
                case "LOADED","INCLUDED" -> 0x88FF88;
                default -> 0xFFDD88;
            };
            pane.note(tr(key[1]).withColor(0xFFFFFF).append(" · ").append(tr(key[0]).withColor(color))
                    .append(Component.literal("\n"+key[2]+(group.getValue()>1?" × "+group.getValue():"")).withColor(0xCCCCCC)));
        }
        pane.note(Component.translatable(registry.world()==null?"customdimensions.editor.candidates":"customdimensions.editor.loaded"));
    }

    private DimensionPreview() {}
}
