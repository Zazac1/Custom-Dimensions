package fr.zazac1.customdimensions.smoke;

import com.google.gson.*;
import fr.zazac1.customdimensions.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Blocks;

final class CoreChecks {
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String FLAT = "customdimensions_smoke:flat";
    private static final String ISLES = "customdimensions_smoke:isles/main";
    private static final String TYPE = "customdimensions_smoke:types/isles";
    private static final String NOISE = "customdimensions_smoke:terrain/isles";
    private static final String FIXTURE = "customdimensions_smoke:fixture";
    private static final String REPORT = """
            {"format_version":1,"data_format":121,"minecraft_version":"26.3","biomes":[
            {"id":"customdimensions_smoke:fixture","name":"Fixture","replaces_existing":false,
            "custom_surface_not_exported":true,"placement_not_exported":true,"unknown":"ignored"}]}
            """;
    private static final boolean INTEROP = Boolean.getBoolean("customdimensions.interopValidation");
    private static final Map<String,String> artifacts = new TreeMap<>();
    private static BiomeExportIndex index;

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }

    private static void digest(Path file) throws Exception {
        artifacts.put(file.getFileName().toString(), HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file))));
    }

    static Map<String,String> artifacts() { return Map.copyOf(artifacts); }

    static String prepareProvider(Path profile, List<String> checks) throws Exception {
        require(BiomeExportIndex.partnerInstalled() == INTEROP, "Unexpected partner installation");
        if (INTEROP) {
            for (String id : List.of("customdimensions", "custombiomes")) {
                var origin = FabricLoader.getInstance().getModContainer(id).orElseThrow().getOrigin().getPaths();
                require(origin.size() == 1, "Expected single artifact for " + id + ": " + origin);
                var jar = origin.getFirst().toRealPath();
                require(jar.getParent().equals(profile.resolve("mods").toRealPath()) && jar.toString().endsWith(".jar"),
                        "Mod not loaded from test JAR: " + jar);
                if (id.equals("customdimensions")) {
                    var location = CustomDimensionsMod.class.getProtectionDomain().getCodeSource().getLocation();
                    require(Files.isSameFile(jar, Path.of(location.toURI())), "Development classes shadow the JAR");
                }
                digest(jar);
            }
            checks.add("both-jar-origins-verified-in-profile-mods");
        } else checks.add("custom-biomes-absent");

        var test = profile.resolve("contract-tests");
        Files.createDirectory(test);
        Path zip = fixture(test, REPORT, true);
        var entry = BiomeExportIndex.read(zip).orElseThrow().entries().get(FIXTURE);
        require(entry.surfaceOmitted() && !entry.replacesExisting(), "Index metadata lost");
        require(BiomeExportIndex.read(fixture(test, null, false)).isEmpty(), "Ordinary pack treated as index");
        require(BiomeExportIndex.read(fixture(test, "{}", true)).isEmpty(), "Legacy report treated as index");
        var duplicate = JsonParser.parseString(REPORT).getAsJsonObject();
        var rows = duplicate.getAsJsonArray("biomes");
        rows.add(rows.get(0).deepCopy());
        for (String bad : List.of(duplicate.toString(), REPORT.replace(":1,", ":2,"),
                REPORT.replace(":121", ":\"121\""), REPORT.replace("26.3", "26.4"),
                REPORT.replace(FIXTURE, "a:../escape"), REPORT.replace(":false", ":\"false\""),
                REPORT.replace("exported\":true,\"unknown", "exported\":false,\"unknown"),
                REPORT.replace("\"id\":", "\"id\":\"a:b\",\"id\":"), REPORT + " ".repeat(1024 * 1024))) {
            require(!bad.equals(REPORT), "Broken negative fixture");
            Path invalid = fixture(test, bad, true);
            rejected(() -> BiomeExportIndex.read(invalid), "");
        }
        Path missing = fixture(test, REPORT, false);
        rejected(() -> BiomeExportIndex.read(missing), "fixture.json");
        checks.add("biomes-v1-strict-zip-legacy-missing-duplicates-types-and-limits");
        Path provider = INTEROP ? profile.resolve("biomes-v1.zip") : zip;
        index = BiomeExportIndex.read(provider).orElseThrow();
        digest(provider);
        String id = index.entries().values().stream().filter(e -> !e.replacesExisting() && !e.id().startsWith("minecraft:"))
                .map(BiomeExportIndex.Entry::id).sorted().findFirst().orElseThrow();
        Files.copy(provider, profile.resolve("smoke-world/datapacks/provider.zip"));
        checks.add("provider-copied-in-isolation-" + id);
        return id;
    }

    private static Path fixture(Path directory, String report, boolean biome) throws Exception {
        Path file = Files.createTempFile(directory, "fixture-", ".zip");
        try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
            zip.putNextEntry(new ZipEntry("pack.mcmeta"));
            zip.write("""
                    {"pack":{"description":"Isolated fixture","min_format":121,"max_format":121}}
                    """.getBytes(StandardCharsets.UTF_8));
            if (report != null) {
                zip.putNextEntry(new ZipEntry(BiomeExportIndex.REPORT));
                zip.write(report.getBytes(StandardCharsets.UTF_8));
            }
            if (biome) {
                zip.putNextEntry(new ZipEntry("data/customdimensions_smoke/worldgen/biome/fixture.json"));
                try (var input = CoreChecks.class.getResourceAsStream("/data/minecraft/worldgen/biome/plains.json")) {
                    Objects.requireNonNull(input).transferTo(zip);
                }
            }
        }
        return file;
    }

    static void export(Path profile, String biome, List<DimensionProject> projects, List<String> checks) throws Exception {
        var catalog = DimensionCatalog.forWorld(null);
        var isles = DimensionProject.create(catalog, OVERWORLD, ISLES, "Isles", false);
        var type = JsonParser.parseString(catalog.typeData().get(OVERWORLD)).getAsJsonObject();
        type.addProperty("coordinate_scale", 4);
        isles.defineType(TYPE, type);
        type.addProperty("height", 383);
        rejected(() -> isles.defineType(TYPE, type), "vertical");
        type.addProperty("height", 384);
        type.addProperty("logical_height", 385);
        rejected(() -> isles.defineType(TYPE, type), "logical_height");
        var noise = isles.noiseData.deepCopy();
        noise.addProperty("sea_level", 70);
        isles.defineNoise(NOISE, noise);
        noise.getAsJsonObject("noise").addProperty("min_y", -63);
        rejected(() -> isles.defineNoise(NOISE, noise), "vertical");
        isles.source(GenerationSettings.fixed(biome));
        isles.transitions.add(new DimensionTransition("customdimensions_smoke:exit", ISLES, FLAT));
        var flat = DimensionProject.create(catalog, OVERWORLD, FLAT, "Flat", false);
        flat.generator(GenerationSettings.flat("minecraft:desert", List.of(
                new GenerationSettings.Layer("minecraft:bedrock", 1),
                new GenerationSettings.Layer("minecraft:sandstone", 5)), false, false), catalog.noise());
        flat.dimensionType = TYPE;
        require(flat.noiseData == null && !flat.canChangeSource(), "Stale noise data");
        rejected(() -> DimensionProject.create(catalog, OVERWORLD, OVERWORLD, "Collision", false), "already exists");
        rejected(() -> DimensionProject.create(catalog, OVERWORLD, ISLES, "Mismatch", true), "replacement");
        rejected(() -> GenerationSettings.flat("minecraft:desert", List.of(
                new GenerationSettings.Layer("minecraft:stone", 4064),
                new GenerationSettings.Layer("minecraft:dirt", 1)), false, false), "height");
        checks.add("validated-type-noise-flat-and-explicit-replacement");
        TransitionChecks.run();
        checks.add("directional-links-permissions-bounds-and-safe-target");
        LibraryChecks.run(profile.resolve("core"), isles);
        checks.add("v1-staging-conflict-rollback-target-isolation-and-preservation");

        var batch = List.of(flat, isles);
        var report = DimensionValidation.inspect(catalog, Optional.of(index), batch);
        report.requireKnown();
        require(report.references().stream().anyMatch(r -> r.id().equals(biome) &&
                r.status() == DimensionValidation.Status.INDEXED), "Offline index not recognized");
        var unknown = flat.copy();
        unknown.baseData.getAsJsonObject("generator").getAsJsonObject("settings").addProperty("biome", "absent:biome");
        var folder = profile.resolve("exports/customdimensions");
        rejected(() -> DimensionPack.export(folder, List.of(unknown, isles), catalog, Optional.of(index)), "absent:biome");
        rejected(() -> DimensionPack.export(folder, List.of(isles), catalog, Optional.of(index)), FLAT);
        var collision = flat.copy();
        collision.defineType(TYPE, isles.customType.data());
        rejected(() -> DimensionPack.export(folder, List.of(isles, collision), catalog, Optional.of(index)), "Duplicate dimension type");
        require(!Files.exists(folder), "Invalid plan touched output");
        checks.add("offline-index-cross-references-and-failed-export-no-residue");

        projects.addAll(batch);
        var library = new DimensionLibrary(profile.resolve("config/core-projects.json"),
                (key, values) -> DimensionValidation.inspect(catalog, Optional.of(index), values).requireKnown());
        var staged = library.stage("global");
        for (var p : projects) staged.save(p);
        staged.commit();
        var restored = library.list("global");
        for (int i = 0; i < restored.size(); i++)
            require(restored.get(i).dimensionJson().equals(projects.get(i).dimensionJson()), "Restored draft differs");
        Path pack = DimensionPack.export(folder, restored, catalog, Optional.of(index));
        try (var zip = new ZipFile(pack.toFile())) {
            require(zip.getEntry("data/customdimensions_smoke/dimension_type/types/isles.json") != null &&
                    zip.getEntry("data/customdimensions_smoke/worldgen/noise_settings/terrain/isles.json") != null,
                    "Local resources absent");
            require(zip.stream().noneMatch(e -> e.getName().contains("/worldgen/biome/")), "Copied biome definition");
            try (var stream = zip.getInputStream(zip.getEntry(DimensionPack.REPORT))) {
                var manifest = StrictJson.object(stream.readAllBytes());
                require(manifest.get("format_version").getAsInt() == 1 &&
                        manifest.getAsJsonArray("planned_transitions").size() == 1 &&
                        !manifest.toString().contains("projectKey"), "Invalid export report");
            }
        }
        Files.copy(pack, profile.resolve("smoke-world/datapacks/dimensions.zip"));
        checks.add("six-exported-dimensions-after-save-and-reload-no-biomes-embedded");
    }

    static void live(MinecraftServer server, DimensionCatalog.Snapshot snapshot, String biome,
                     List<DimensionProject> projects, List<String> checks) throws Exception {
        var result = DimensionValidation.verifyNative(server, projects);
        require(result.references().stream().anyMatch(r -> r.id().equals(biome) &&
                r.status() == DimensionValidation.Status.LOADED), "Biome not resolved in live registry");
        var repeat = projects.get(1).copy();
        var rows = repeat.source().getAsJsonArray("biomes");
        rows.get(1).getAsJsonObject().addProperty("biome", biome);
        var repeated = DimensionValidation.verifyNative(server, List.of(repeat));
        require(repeated.references().stream().filter(r -> r.id().equals(biome)).count() == 2,
                "Repeated climate entries lost");
        checks.add("multi-noise-same-biome-two-climate-ranges-retained");
        var synthetic = new DimensionCatalog.Snapshot(snapshot.world(), Set.of(), snapshot.types(), snapshot.noise(),
                snapshot.dimensions(), 0, snapshot.typeData(), snapshot.presets(), snapshot.biomeTags());
        var unresolved = DimensionValidation.inspect(synthetic, Optional.of(index), projects);
        rejected(unresolved::requireKnown, biome);
        var missing = projects.getFirst().copy();
        missing.source(GenerationSettings.fixed("example:missing"));
        rejected(() -> DimensionValidation.verifyNative(server, List.of(missing)), "generator.biome_source.biome: missing BIOME example:missing");
        missing.source(JsonParser.parseString("""
                {"type":"minecraft:checkerboard","biomes":"#example:absent"}
                """).getAsJsonObject());
        rejected(() -> DimensionValidation.verifyNative(server, List.of(missing)), "BIOME_TAG example:absent");
        missing.source(JsonParser.parseString("""
                {"type":"minecraft:multi_noise","preset":"example:unregistered"}
                """).getAsJsonObject());
        rejected(() -> DimensionValidation.verifyNative(server, List.of(missing)), "PRESET example:unregistered");
        missing.source(GenerationSettings.fixed(biome));
        missing.dimensionType = "example:type";
        rejected(() -> DimensionValidation.verifyNative(server, List.of(missing)), "TYPE example:type");
        missing.dimensionType = OVERWORLD;
        missing.generator(GenerationSettings.noise("example:noise", GenerationSettings.fixed(biome)), Map.of());
        rejected(() -> DimensionValidation.verifyNative(server, List.of(missing)), "NOISE example:noise");
        missing.generator(GenerationSettings.noise(OVERWORLD, GenerationSettings.fixed(biome)), Map.of());
        missing.source().add("biome", new JsonObject());
        rejected(() -> DimensionValidation.verifyNative(server, List.of(missing)), "native dimension codec");
        checks.add("live-registry-over-index-missing-type-noise-biome-tag-preset-and-codec-rejected");
        var isles = server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(ISLES)));
        var flat = server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(FLAT)));
        require(isles != null && flat != null, "Custom dimensions not loaded");
        isles.getChunk(2, 2);
        flat.getChunk(2, 2);
        require(isles.dimensionType().coordinateScale() == 4 && isles.getSeaLevel() == 70,
                "Custom type or noise settings inactive");
        require(isles.getBiome(new BlockPos(32, 64, 32)).unwrapKey().orElseThrow().identifier().toString().equals(biome),
                "Wrong biome in generated isles");
        require(flat.dimensionType().coordinateScale() == 4 && flat.getBlockState(new BlockPos(32, -59, 32)).is(Blocks.SANDSTONE)
                && flat.getBlockState(new BlockPos(32, -58, 32)).isAir(), "Wrong flat layers or shared dimension type");
        checks.add("generated-isles-sea-70-scale-four-and-flat-sandstone-shared-type");
    }

    @FunctionalInterface private interface Action { void run() throws Exception; }
    private static void rejected(Action action, String message) throws Exception {
        try { action.run(); }
        catch (IOException | IllegalArgumentException expected) {
            if (expected.getMessage() != null && expected.getMessage().contains(message)) return;
            throw new AssertionError("Expected failure mentioning " + message, expected);
        }
        throw new AssertionError("Accepted invalid input: " + message);
    }
    private CoreChecks() {}
}
