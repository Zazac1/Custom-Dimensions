package fr.zazac1.customdimensions;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.storage.LevelResource;

/** Read-only snapshots: resource candidates and the exact local world's effective registries. */
public final class DimensionCatalog {
    public record Template(String id, String json, String sourceDetails) {}
    public record Snapshot(Path world, Set<String> biomes, Set<String> types, Map<String,String> noise,
                           Map<String,Template> dimensions, int unreadable, Map<String,String> typeData,
                           Set<String> presets, Set<String> biomeTags) {
        public Snapshot {
            biomes=Set.copyOf(biomes); types=Set.copyOf(types); noise=Map.copyOf(noise);
            dimensions=Map.copyOf(dimensions); typeData=Map.copyOf(typeData);
            presets=Set.copyOf(presets); biomeTags=Set.copyOf(biomeTags);
        }
        public Snapshot(Path world, Set<String> biomes, Set<String> types, Map<String,String> noise,
                        Map<String,Template> dimensions, int unreadable) {
            this(world, biomes, types, noise, dimensions, unreadable, Map.of(), Set.of(), Set.of());
        }
    }
    private static volatile Snapshot installed;
    private static volatile Snapshot loaded;
    private static volatile MinecraftServer pendingCapture;
    public static void initialize() {
        installedSnapshot();
        ServerLifecycleEvents.SERVER_STARTED.register(server -> pendingCapture=server);
        ServerTickEvents.END_SERVER_TICK.register(server->{if(pendingCapture==server){pendingCapture=null;refresh(server);}});
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> { if (success) pendingCapture=server; });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {loaded=null;if(pendingCapture==server)pendingCapture=null;});
    }
    public static Snapshot forWorld(Path world) {
        var current = loaded;
        return world != null && current != null && current.world().equals(world.toAbsolutePath().normalize()) ? current : installedSnapshot();
    }

    // Fabric does not guarantee entrypoint order between independent consumers.
    private static Snapshot installedSnapshot() {
        var snapshot = installed;
        if (snapshot != null) return snapshot;
        synchronized (DimensionCatalog.class) {
            if (installed == null) installed = installedResources();
            return installed;
        }
    }
    public static JsonObject vanilla() {
        try (var stream = DimensionCatalog.class.getResourceAsStream("/assets/customdimensions/catalog/worldgen.json")) {
            if (stream == null) throw new IOException("Missing worldgen catalog");
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException error) { throw new IllegalStateException(error); }
    }
    private static Snapshot installedResources() {
        var vanilla=vanilla(); Set<String> biomes=new TreeSet<>(), types=new TreeSet<>();
        Map<String,String> noise=new TreeMap<>(); Map<String,Template> dimensions=new TreeMap<>(); int errors=0;
        vanilla.getAsJsonArray("biomes").forEach(e -> biomes.add(e.getAsString()));
        Map<String,String> typeData=new TreeMap<>();
        Set<String> presets=new TreeSet<>(List.of("minecraft:overworld","minecraft:nether"));
        Set<String> tags=new TreeSet<>();
        vanilla.getAsJsonObject("dimension_type").entrySet().forEach(e->typeData.put(e.getKey(),e.getValue().toString()));
        types.addAll(typeData.keySet());
        vanilla.getAsJsonObject("worldgen/noise_settings").entrySet().forEach(e -> noise.put(e.getKey(),e.getValue().toString()));
        vanilla.getAsJsonObject("dimensions").entrySet().forEach(e -> dimensions.put(e.getKey(),new Template(e.getKey(),e.getValue().toString(),"")));
        Set<String> ambiguous=new HashSet<>();
        for (var mod:FabricLoader.getInstance().getAllMods()) {
            if (mod.getMetadata().getId().equals("minecraft")) continue;
            for (Path root:mod.getRootPaths()) {
                Path data=root.resolve("data"); if (!Files.isDirectory(data)) continue;
                try(var namespaces=Files.list(data)) {
                    for(Path ns:namespaces.filter(Files::isDirectory).toList()) for(String kind:List.of("worldgen/biome","dimension_type","worldgen/noise_settings","dimension","worldgen/multi_noise_biome_source_parameter_list","tags/worldgen/biome")) {
                        Path folder=ns.resolve(kind); if(!Files.isDirectory(folder)) continue;
                        try(var files=Files.walk(folder)) {
                            for(Path file:files.filter(Files::isRegularFile).filter(p->p.toString().endsWith(".json")).toList()) {
                                String id=ns.getFileName()+":"+folder.relativize(file).toString().replace('\\','/').replaceFirst("\\.json$","");
                                if(!DimensionProject.validId(id)) continue;
                                if(kind.equals("worldgen/biome")) { biomes.add(id); continue; }
                                if(kind.equals("worldgen/multi_noise_biome_source_parameter_list")) { presets.add(id); continue; }
                                if(kind.equals("tags/worldgen/biome")) { tags.add(id); continue; }
                                if(kind.equals("dimension_type")) { if(!types.add(id)) ambiguous.add("type/"+id); }
                                if(Files.size(file)>4*1024*1024) { errors++;continue; }
                                try {
                                    String json=Files.readString(file); JsonParser.parseString(json).getAsJsonObject();
                                    if(kind.equals("dimension_type")) {
                                        typeData.putIfAbsent(id,json);
                                    } else if(kind.equals("dimension")) {
                                        if(dimensions.putIfAbsent(id,new Template(id,json,""))!=null) ambiguous.add(id);
                                    } else if(noise.putIfAbsent(id,json)!=null) ambiguous.add("noise/"+id);
                                } catch(RuntimeException error) { errors++; }
                            }
                        }
                    }
                } catch(IOException|RuntimeException error) { errors++; }
            }
        }
        for(String id:ambiguous) {
            if(id.startsWith("noise/")) noise.remove(id.substring(6));
            else if(id.startsWith("type/")) typeData.remove(id.substring(5));
            else dimensions.remove(id);
        }
        return new Snapshot(null,biomes,types,noise,dimensions,errors+ambiguous.size(),typeData,presets,tags);
    }
    private static void refresh(MinecraftServer server) {
        try { loaded=capture(server); }
        catch(RuntimeException error) { loaded=null; CustomDimensionsMod.LOGGER.warn("Cannot capture local dimension registries",error); }
    }
    public static Snapshot capture(MinecraftServer server) {
        if(!server.isSameThread()) throw new IllegalStateException("Server thread required");
        var registries=server.registryAccess(); var ops=RegistryOps.create(JsonOps.INSTANCE,registries);
        Set<String> biomes=new TreeSet<>(),types=new TreeSet<>();Map<String,String> noise=new TreeMap<>();Map<String,Template> dimensions=new TreeMap<>();int errors=0;
        var biomeRegistry=registries.lookupOrThrow(Registries.BIOME);
        biomeRegistry.listElements().forEach(h->biomes.add(h.key().identifier().toString()));
        Set<String> presets=new TreeSet<>(), tags=new TreeSet<>();
        biomeRegistry.listTags().filter(tag->tag.size()>0).forEach(tag->tags.add(tag.key().location().toString()));
        registries.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST).listElements()
                .forEach(h->presets.add(h.key().identifier().toString()));
        Map<String,String> typeData=new TreeMap<>();
        var typeRegistry=registries.lookupOrThrow(Registries.DIMENSION_TYPE);
        for (var h : typeRegistry.listElements().toList()) {
            String id=h.key().identifier().toString();
            types.add(id);
            var json=DimensionType.DIRECT_CODEC.encodeStart(ops,h.value()).result();
            if (json.isPresent()) typeData.put(id,json.get().toString()); else errors++;
        }
        for(var h:registries.lookupOrThrow(Registries.NOISE_SETTINGS).listElements().toList()) {
            var json=NoiseGeneratorSettings.DIRECT_CODEC.encodeStart(ops,h.value()).result();
            if(json.isPresent()) noise.put(h.key().identifier().toString(),json.get().toString()); else errors++;
        }
        for(var level:server.getAllLevels()) {
            String id=level.dimension().identifier().toString();
            try {
                var generator=level.getChunkSource().getGenerator();
                JsonObject definition=new JsonObject();
                var typeId=typeRegistry.getKey(level.dimensionType());
                if (typeId == null) definition.add("type", DimensionType.DIRECT_CODEC.encodeStart(ops,level.dimensionType()).getOrThrow());
                else definition.addProperty("type",typeId.toString());
                definition.add("generator",ChunkGenerator.CODEC.encodeStart(ops,generator).getOrThrow());
                JsonObject details=new JsonObject();
                details.add("source",BiomeSource.CODEC.encodeStart(ops,generator.getBiomeSource()).getOrThrow());
                JsonArray possible=new JsonArray();generator.getBiomeSource().possibleBiomes().forEach(b->b.unwrapKey().ifPresent(k->possible.add(k.identifier().toString())));
                details.add("possible_biomes",possible);
                var source=details.getAsJsonObject("source");
                if("minecraft:multi_noise".equals(source.get("type").getAsString()) && source.has("preset")) {
                    var preset=registries.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                            .get(net.minecraft.resources.Identifier.parse(source.get("preset").getAsString())).orElseThrow().value();
                    JsonArray parameters=new JsonArray();
                    for(var pair:preset.parameters().values()) {
                        JsonObject row=new JsonObject();row.add("parameters",Climate.ParameterPoint.CODEC.encodeStart(JsonOps.INSTANCE,pair.getFirst()).getOrThrow());
                        row.addProperty("biome",pair.getSecond().unwrapKey().orElseThrow().identifier().toString());parameters.add(row);
                    }
                    details.add("resolved_climate_parameters",parameters);
                }
                dimensions.put(id,new Template(id,definition.toString(),details.toString()));
            } catch(RuntimeException error) { errors++;CustomDimensionsMod.LOGGER.warn("Cannot encode dimension {}",id,error); }
        }
        return new Snapshot(server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize(),biomes,types,noise,dimensions,errors,typeData,presets,tags);
    }
}
