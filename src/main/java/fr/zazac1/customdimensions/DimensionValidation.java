package fr.zazac1.customdimensions;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelResource;

/** Validate a batch as a unit. Never read project files, generate chunks or mutate registries here. */
public final class DimensionValidation {
    public enum Status { INCLUDED, LOADED, CANDIDATE, INDEXED, MISSING }
    public enum Kind { DIMENSION, TYPE, GENERATOR, NOISE, SOURCE, BIOME, BIOME_TAG, PRESET, BLOCK }
    public record Reference(String dimension, String field, Kind kind, String id, Status status) {}
    public record Report(List<Reference> references, List<String> errors) {
        public Report {
            references = List.copyOf(references);
            errors = List.copyOf(errors);
        }
        public List<Reference> missing() {
            return references.stream().filter(r -> r.status == Status.MISSING).toList();
        }
        public void requireValid() throws IOException {
            if (!errors.isEmpty()) throw new IOException(String.join(" / ", errors));
        }
        public void requireKnown() throws IOException {
            requireValid();
            for (var r : missing()) throw new IOException(describe(r));
        }
        private static String describe(Reference r) {
            return r.dimension + " at " + r.field + ": missing " + r.kind + " " + r.id;
        }
    }

    private final DimensionCatalog.Snapshot catalog;
    private final Set<String> indexed;
    private final Map<String,JsonObject> types = new LinkedHashMap<>();
    private final Map<String,JsonObject> noise = new LinkedHashMap<>();
    private final Set<String> dimensions = new HashSet<>();
    private final Set<String> links = new HashSet<>();
    private final List<Reference> references = new ArrayList<>();
    private final List<String> errors = new ArrayList<>();

    private DimensionValidation(DimensionCatalog.Snapshot catalog, Optional<BiomeExportIndex> index) {
        this.catalog = Objects.requireNonNull(catalog);
        this.indexed = index.map(i -> i.entries().keySet()).orElse(Set.of());
    }

    /** The optional index only provides names to offline drafts. The actual world always wins. */
    public static Report inspect(DimensionCatalog.Snapshot catalog, Optional<BiomeExportIndex> index,
                                 List<DimensionProject> projects) {
        return new DimensionValidation(catalog, index).check(projects);
    }

    /** Keep incomplete drafts editable even when a provider disappears. */
    public static void audit(DimensionCatalog.Snapshot catalog, List<DimensionProject> projects) {
        log(inspect(catalog, Optional.empty(), projects));
    }

    static void log(Report report) {
        for (String error : report.errors()) CustomDimensionsMod.LOGGER.warn("Dimension draft: {}", error);
        report.missing().stream().map(Report::describe).distinct().limit(20)
                .forEach(message -> CustomDimensionsMod.LOGGER.warn("Dimension draft: {}", message));
    }

    private Report check(List<DimensionProject> projects) {
        for (var p : projects) {
            if (p == null || p.problem() != null) {
                errors.add(p == null ? "Null project" : p.id + ": " + p.problem());
                continue;
            }
            if (!dimensions.add(p.id)) errors.add("Duplicate dimension " + p.id);
            if (p.customType != null && types.putIfAbsent(p.customType.id(), p.customType.data()) != null)
                errors.add("Duplicate dimension type " + p.customType.id());
            if (p.customNoise != null && noise.putIfAbsent(p.customNoise.id(), p.customNoise.data()) != null)
                errors.add("Duplicate noise settings " + p.customNoise.id());
            for (var link : p.transitions) if (!links.add(link.id())) errors.add("Duplicate transition " + link.id());
        }
        for (var p : projects) {
            if (p == null || p.problem() != null) continue;
            try {
                inspectProject(p);
            } catch (RuntimeException error) {
                errors.add(p.id + ": " + error.getMessage());
            }
        }
        return new Report(references, errors);
    }

    private void inspectProject(DimensionProject p) {
        var json = p.dimensionJson();
        if (json.get("type").isJsonObject()) GenerationSettings.validateType(json.getAsJsonObject("type"));
        else ref(p.id, "type", Kind.TYPE, json.get("type"));
        for (var link : p.transitions)
            ref(p.id, "transitions[" + link.id() + "].destination", Kind.DIMENSION, new JsonPrimitive(link.destination()));
        var g = json.getAsJsonObject("generator");
        ref(p.id, "generator.type", Kind.GENERATOR, g.get("type"));
        switch (g.get("type").getAsString()) {
            case "minecraft:noise" -> {
                if (g.has("settings") && g.get("settings").isJsonObject())
                    GenerationSettings.validateNoise(g.getAsJsonObject("settings"));
                else ref(p.id, "generator.settings", Kind.NOISE, g.get("settings"));
                if (!g.has("biome_source") || !g.get("biome_source").isJsonObject())
                    throw new IllegalArgumentException("Invalid generator.biome_source");
                source(p.id, g.getAsJsonObject("biome_source"));
            }
            case "minecraft:flat" -> {
                if (!g.has("settings") || !g.get("settings").isJsonObject())
                    throw new IllegalArgumentException("Invalid flat settings");
                var settings = g.getAsJsonObject("settings");
                GenerationSettings.validateFlat(settings);
                if (settings.has("biome")) biome(p.id, "generator.settings.biome", settings.get("biome"));
                int i = 0;
                for (var layer : settings.getAsJsonArray("layers")) {
                    var block = layer.getAsJsonObject().get("block");
                    if (block != null) ref(p.id, "generator.settings.layers[" + i + "].block", Kind.BLOCK, block);
                    i++;
                }
            }
            default -> { /* Other generator schemas belong to their codecs. */ }
        }
    }

    private void source(String dimension, JsonObject source) {
        String path = "generator.biome_source.";
        ref(dimension, path + "type", Kind.SOURCE, source.get("type"));
        switch (source.get("type").getAsString()) {
            case "minecraft:fixed" -> biome(dimension, path + "biome", source.get("biome"));
            case "minecraft:multi_noise" -> {
                if (!source.has("preset")) {
                    int i = 0;
                    for (var row : source.getAsJsonArray("biomes"))
                        biome(dimension, path + "biomes[" + i++ + "].biome", row.getAsJsonObject().get("biome"));
                } else if (source.get("preset").isJsonPrimitive())
                    ref(dimension, path + "preset", Kind.PRESET, source.get("preset"));
            }
            case "minecraft:checkerboard" -> {
                if (source.get("biomes").isJsonArray()) {
                    int i = 0;
                    for (var b : source.getAsJsonArray("biomes")) biome(dimension, path + "biomes[" + i++ + "]", b);
                } else ref(dimension, path + "biomes", Kind.BIOME_TAG,
                        new JsonPrimitive(source.get("biomes").getAsString().substring(1)));
            }
            default -> { /* End and modded sources are validated by the native codec. */ }
        }
    }

    private void biome(String dimension, String path, JsonElement value) {
        if (!value.isJsonObject()) ref(dimension, path, Kind.BIOME, value);
    }

    private void ref(String dimension, String field, Kind kind, JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !DimensionProject.validId(value.getAsString()))
            throw new IllegalArgumentException("Invalid " + kind + " at " + field);
        String id = value.getAsString();
        boolean included = switch (kind) {
            case DIMENSION -> dimensions.contains(id);
            case TYPE -> types.containsKey(id);
            case NOISE -> noise.containsKey(id);
            default -> false;
        };
        boolean known = switch (kind) {
            case DIMENSION -> catalog.dimensions().containsKey(id);
            case TYPE -> catalog.types().contains(id);
            case NOISE -> catalog.noise().containsKey(id);
            case BIOME -> catalog.biomes().contains(id);
            case BIOME_TAG -> catalog.biomeTags().contains(id);
            case PRESET -> catalog.presets().contains(id);
            case GENERATOR -> BuiltInRegistries.CHUNK_GENERATOR.containsKey(Identifier.parse(id));
            case SOURCE -> BuiltInRegistries.BIOME_SOURCE.containsKey(Identifier.parse(id));
            case BLOCK -> BuiltInRegistries.BLOCK.containsKey(Identifier.parse(id));
        };
        Status status = included ? Status.INCLUDED
                : catalog.world() != null ? (known ? Status.LOADED : Status.MISSING)
                : kind == Kind.BIOME && indexed.contains(id) ? Status.INDEXED
                : known ? Status.CANDIDATE : Status.MISSING;
        references.add(new Reference(dimension, field, kind, id, status));
    }

    /** Server-thread preflight. Decode local definitions inline in scratch JSON, never rewrite the export. */
    public static Report verifyNative(MinecraftServer server, List<DimensionProject> projects) throws IOException {
        if (!server.isSameThread()) throw new IllegalStateException("Server thread required");
        var snapshot = DimensionCatalog.forWorld(server.getWorldPath(LevelResource.ROOT));
        if (snapshot.world() == null) throw new IOException("No registry snapshot for the current world");
        var validation = new DimensionValidation(snapshot, Optional.empty());
        var report = validation.check(projects);
        report.requireKnown();
        var registries = server.registryAccess();
        var biomes = registries.lookupOrThrow(Registries.BIOME);
        for (var r : report.references()) {
            if (r.kind == Kind.BIOME && biomes.get(Identifier.parse(r.id)).isEmpty())
                throw new IOException(Report.describe(r));
        }
        var ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        for (var p : projects) {
            var json = p.dimensionJson();
            inline(json, "type", validation.types);
            var generator = json.getAsJsonObject("generator");
            if (p.canChangeSource()) inline(generator, "settings", validation.noise);
            try {
                LevelStem.CODEC.parse(ops, json).getOrThrow();
            } catch (RuntimeException error) {
                throw new IOException(p.id + ": native dimension codec: " + error.getMessage(), error);
            }
        }
        return report;
    }

    private static void inline(JsonObject json, String key, Map<String,JsonObject> data) {
        var value = json.get(key);
        if (value != null && value.isJsonPrimitive() && data.containsKey(value.getAsString()))
            json.add(key, data.get(value.getAsString()).deepCopy());
    }
}
