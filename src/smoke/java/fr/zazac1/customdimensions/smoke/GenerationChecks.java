package fr.zazac1.customdimensions.smoke;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import fr.zazac1.customdimensions.*;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelResource;

/** Real codec, registry and chunk generation evidence; never part of a production JAR. */
public final class GenerationChecks {
    private static final List<DimensionProject> projects=new ArrayList<>();
    private static final List<String> checks=new ArrayList<>();
    private static String provider;
    private static DimensionCatalog.Snapshot beforeReload;
    private static boolean replacementLoaded;
    private static final boolean uiPack=Boolean.getBoolean("customdimensions.uiDimensionValidation");
    private static String uiId;
    private static void verifyEditorPack(MinecraftServer server, DimensionCatalog.Snapshot snapshot, String phase) {
        var ids = snapshot.dimensions().keySet().stream().filter(k -> k.matches("customdimensions_smoke:ui_[a-f0-9]{32}")).toList();
        require(ids.size()==1 && (uiId==null || ids.getFirst().equals(uiId)), "Expected a unique stable editor export: "+ids);
        uiId=ids.getFirst();
        var level=server.getLevel(ResourceKey.create(Registries.DIMENSION,Identifier.parse(uiId)));
        require(level!=null, "Editor level missing");
        level.getChunk(4,4);
        var biomeSource=level.getChunkSource().getGenerator().getBiomeSource();
        require(biomeSource.possibleBiomes().stream().anyMatch(b->b.is(net.minecraft.world.level.biome.Biomes.FOREST)), "Editor forest missing");
        var rows=JsonParser.parseString(snapshot.dimensions().get(uiId).json()).getAsJsonObject()
                .getAsJsonObject("generator").getAsJsonObject("biome_source").getAsJsonArray("biomes");
        var first=rows.get(0).getAsJsonObject();
        var parameters=first.getAsJsonObject("parameters");
        var range=parameters.getAsJsonArray("temperature");
        require(first.get("biome").getAsString().equals("minecraft:forest")
                && Math.abs(range.get(0).getAsDouble()+0.8)<0.0002
                && Math.abs(range.get(1).getAsDouble()-0.4)<0.0002
                && Math.abs(parameters.get("offset").getAsDouble()-0.2)<0.0002,
                "Editor climate differs in registry: "+first);
        checks.add("editor-zip-live-"+phase+"-"+uiId);
    }
    private static void require(boolean value,String error){if(!value)throw new AssertionError(error);}
    public static void prepare(){
        try{
            Path profile=FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize();
            require(profile.getFileName().toString().startsWith("run-smoke-generation-"),"Isolated generation profile required");
            require(Files.isRegularFile(profile.resolve("customdimensions-test-profile.txt")),"Test profile marker required");
            Files.createDirectories(profile.resolve("smoke-world/datapacks"));
            provider=CoreChecks.prepareProvider(profile,checks);
            var vanilla=DimensionCatalog.vanilla();
            Map<String,String> noiseTemplates=new HashMap<>();vanilla.getAsJsonObject("worldgen/noise_settings").entrySet().forEach(e->noiseTemplates.put(e.getKey(),e.getValue().toString()));
            String base=vanilla.getAsJsonObject("dimensions").get("minecraft:overworld").toString();
            for(String kind:List.of("fixed","multi_noise","checkerboard")){
                var p=new DimensionProject();p.name="Native "+kind;p.id="customdimensions_smoke:"+kind;p.useTemplate("minecraft:overworld",base,noiseTemplates);if(kind.equals("fixed"))p.seaLevel="68";
                var source=new JsonObject();source.addProperty("type","minecraft:"+kind);
                if(kind.equals("fixed"))source.addProperty("biome",provider);
                if(kind.equals("checkerboard")){var b=new JsonArray();b.add(provider);b.add("minecraft:plains");source.add("biomes",b);source.addProperty("scale",2);}
                if(kind.equals("multi_noise")){
                    var entries=new JsonArray();
                    for(int n=0;n<2;n++){var row=new JsonObject();row.addProperty("biome",n==0?provider:"minecraft:plains");var climate=new JsonObject();
                        for(String axis:DimensionProject.AXES){var interval=new JsonArray();interval.add(n==0?-2:0);interval.add(n==0?0:2);climate.add(axis,interval);}
                        climate.addProperty("offset",0.1);row.add("parameters",climate);entries.add(row);}
                    source.add("biomes",entries);
                }
                p.source(source);require(p.problem()==null,"Project rejected "+kind);projects.add(p);
            }
            var replacement=projects.getFirst().copy();replacement.projectKey=UUID.randomUUID().toString();replacement.id=replacement.baseId="minecraft:overworld";replacement.replaceExisting=true;replacement.source().addProperty("biome","minecraft:desert");projects.add(replacement);
            CoreChecks.export(profile,provider,projects,checks);
            net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(server->{require(DimensionCatalog.forWorld(server.getWorldPath(LevelResource.ROOT)).world()==null,"Catalogue captured before all start callbacks");checks.add("capture-deferred-until-first-server-tick");});
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    public static void check(MinecraftServer server)throws Exception{
        require(!DimensionProject.validId("..:escape")&&!DimensionProject.validId("safe:../escape")&&!DimensionProject.validId("safe:/absolute"),"Unsafe resource path accepted");
        var ops=RegistryOps.create(JsonOps.INSTANCE,server.registryAccess());
        for(var p:projects){var stem=LevelStem.CODEC.parse(ops,p.dimensionJson()).getOrThrow();require(stem.generator()!=null,"Native generator missing");}
        checks.add("all-six-exports-accepted-by-native-LevelStem-codec");
        var inline=projects.getFirst().copy();
        try(var stream=GenerationChecks.class.getResourceAsStream("/data/minecraft/worldgen/biome/plains.json")){inline.source().add("biome",JsonParser.parseString(new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)));}
        require(inline.problem()==null,"Inline native biome was rejected by the editor model");LevelStem.CODEC.parse(ops,inline.dimensionJson()).getOrThrow();
        var tagged=projects.get(2).copy();tagged.source().addProperty("biomes","#minecraft:is_overworld");require(tagged.problem()==null,"Native biome tag was rejected");LevelStem.CODEC.parse(ops,tagged.dimensionJson()).getOrThrow();
        checks.add("native-inline-biome-and-biome-tag-codecs-accepted");
        var snapshot=DimensionCatalog.capture(server);
        require(snapshot.world().equals(server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize()),"Snapshot target mismatch");
        require(snapshot.biomes().contains(provider),"Non-vanilla biome absent");
        require(snapshot.dimensions().size()==(uiPack?9:8)&&snapshot.unreadable()==0,"Incomplete live dimension snapshot: "+snapshot.dimensions().size()+" / errors "+snapshot.unreadable());
        require(DimensionCatalog.forWorld(snapshot.world()).world()!=null,"Live snapshot not exposed");
        require(DimensionCatalog.forWorld(snapshot.world().resolveSibling("different-save")).world()==null,"Live snapshot leaked across saves");
        checks.add((uiPack?"nine":"eight")+"-dimensions-exact-save-isolation");
        if(uiPack)verifyEditorPack(server,snapshot,"startup");
        CoreChecks.live(server,snapshot,provider,projects,checks);
        var fixed=server.getLevel(ResourceKey.create(Registries.DIMENSION,Identifier.parse("customdimensions_smoke:fixed")));
        require(fixed!=null,"Exported dimension not accessible");fixed.getChunk(12,-7);
        require(fixed.getBiome(new BlockPos(192,64,-112)).unwrapKey().orElseThrow().identifier().toString().equals(provider),"Generated biome is not the selected non-vanilla biome");
        checks.add("native-noise-chunk-generated-with-non-vanilla-fixed-biome");
        for(String kind:List.of("multi_noise","checkerboard")){
            var level=server.getLevel(ResourceKey.create(Registries.DIMENSION,Identifier.parse("customdimensions_smoke:"+kind)));require(level!=null,"Missing native "+kind);level.getChunk(4,4);
            require(level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes().size()==2,"Native source entries lost: "+kind);
        }
        checks.add("native-climate-and-checkerboard-chunks-generated");
        JsonObject netherDetails=JsonParser.parseString(snapshot.dimensions().get("minecraft:the_nether").sourceDetails()).getAsJsonObject();
        require(netherDetails.getAsJsonArray("resolved_climate_parameters").size()>0,"Native climate preset not expanded");
        checks.add("native-nether-preset-resolved-with-climate-offsets");
        String actual=JsonParser.parseString(snapshot.dimensions().get("minecraft:overworld").json()).getAsJsonObject().getAsJsonObject("generator").getAsJsonObject("biome_source").get("type").getAsString();
        replacementLoaded=actual.equals("minecraft:fixed");
        require(replacementLoaded,"Overworld replacement was not loaded");
        checks.add("existing-save-overworld-source-observed-"+actual);
        // These are syntax/model checks, separate from the generation evidence above.
        var copy=projects.getFirst().copy();copy.source().addProperty("biome","minecraft:forest");require(!copy.source().equals(projects.getFirst().source()),"Draft deep copy failed");
        var invalid=projects.get(1).copy();invalid.source().getAsJsonArray("biomes").get(0).getAsJsonObject().getAsJsonObject("parameters").addProperty("offset",1.1);require("source".equals(invalid.problem()),"Invalid offset accepted");
        var unknown=projects.getFirst().copy();var modSource=JsonParser.parseString("{\"type\":\"fixture:modded_source\",\"weight\":17,\"custom_options\":{\"keep\":[1,2,3]}}").getAsJsonObject();unknown.source(modSource);require(unknown.problem()==null&&unknown.dimensionJson().getAsJsonObject("generator").getAsJsonObject("biome_source").equals(modSource),"Mod source was reinterpreted");
        require(net.minecraft.core.registries.BuiltInRegistries.BIOME_SOURCE.keySet().stream().noneMatch(key->key.getNamespace().equals("customdimensions")),"Unexpected custom generation algorithm registered");
        checks.add("deep-copy-climate-validation-and-unknown-mod-source-preserved");
        checks.add("native-inline-noise-sea-level-and-no-custom-biome-source-registration");
        beforeReload=DimensionCatalog.forWorld(snapshot.world());
    }

    public static boolean afterReload(MinecraftServer server) throws Exception {
        var snapshot=DimensionCatalog.forWorld(beforeReload.world());
        if(snapshot==beforeReload)return false;
        require(snapshot.world()!=null&&snapshot.biomes().contains(provider),"Lost registry after reload");
        DimensionValidation.verifyNative(server,projects);
        if(uiPack)verifyEditorPack(server,snapshot,"reload");
        checks.add("resource-reload-refreshes-snapshot-and-revalidates");
        Files.writeString(FabricLoader.getInstance().getGameDir().resolve("smoke-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status","PASS","checks",checks,"replacement_loaded_in_existing_save",replacementLoaded,"biomes",snapshot.biomes().size(),"dimensions",snapshot.dimensions().size(),"sha256",CoreChecks.artifacts())));
        return true;
    }
}
