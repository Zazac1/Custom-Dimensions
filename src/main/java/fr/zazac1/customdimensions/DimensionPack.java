package fr.zazac1.customdimensions;

import com.google.gson.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Standalone export. Never installs a datapack or writes into the selected save. */
public final class DimensionPack {
    public static final String REPORT = "customdimensions-export-report.json";
    private static final Gson GSON=new GsonBuilder().setPrettyPrinting().serializeNulls().create();

    /** Offline export remains possible for external providers. Unconfirmed dependencies travel in the report. */
    public static Path export(Path folder,List<DimensionProject> projects) throws IOException {
        return export(folder, projects, DimensionCatalog.forWorld(null), Optional.empty(), false);
    }

    public static Path exportOffline(Path folder, List<DimensionProject> projects, Optional<BiomeExportIndex> index)
            throws IOException {
        return export(folder, projects, DimensionCatalog.forWorld(null), index, false);
    }

    /** Strict reference validation for a supplied exact snapshot or offline catalogue with an optional index. */
    public static Path export(Path folder, List<DimensionProject> projects, DimensionCatalog.Snapshot catalog,
                              Optional<BiomeExportIndex> index) throws IOException {
        return export(folder, projects, catalog, index, true);
    }

    private static Path export(Path folder, List<DimensionProject> input, DimensionCatalog.Snapshot catalog,
                               Optional<BiomeExportIndex> index, boolean strict) throws IOException {
        if (input.isEmpty() || input.size() > 256) throw new IOException("Expected 1..256 dimensions");
        var projects = new ArrayList<DimensionProject>();
        for (var p : input) {
            if (p == null || p.problem() != null) throw new IOException("Invalid dimension project");
            projects.add(p.copy());
        }
        var validation = DimensionValidation.inspect(catalog, index, projects);
        validation.requireValid();
        if (strict) validation.requireKnown();
        else DimensionValidation.log(validation);
        var manifest = new JsonObject();
        manifest.addProperty("format_version", 1);
        manifest.addProperty("minecraft_version", "26.3");
        manifest.addProperty("data_format", 121);
        manifest.addProperty("live_registry", catalog.world() != null);
        manifest.add("references", GSON.toJsonTree(validation.references()));
        var dimensions = new JsonArray();
        var transitions = new JsonArray();
        var resources = new LinkedHashMap<String,String>();
        for (var p : projects) {
            if (!p.replaceExisting && catalog.dimensions().containsKey(p.id))
                throw new IOException("Explicit replacement required for " + p.id);
            if (strict && p.replaceExisting && !catalog.dimensions().containsKey(p.id))
                throw new IOException("Missing replacement target " + p.id);
            var item = new JsonObject();
            item.addProperty("id", p.id);
            item.addProperty("replaces_existing", p.replaceExisting);
            dimensions.add(item);
            p.transitions.forEach(link -> transitions.add(GSON.toJsonTree(link)));
            resources.put(path("dimension", p.id), GSON.toJson(p.dimensionJson()));
            if (p.customType != null) {
                if (catalog.types().contains(p.customType.id()))
                    throw new IOException("Dimension type already registered: " + p.customType.id());
                resources.put(path("dimension_type", p.customType.id()), GSON.toJson(p.customType.data()));
            }
            if (p.customNoise != null) {
                if (catalog.noise().containsKey(p.customNoise.id()))
                    throw new IOException("Noise settings already registered: " + p.customNoise.id());
                resources.put(path("worldgen/noise_settings", p.customNoise.id()), GSON.toJson(p.customNoise.data()));
            }
        }
        manifest.add("dimensions", dimensions);
        manifest.add("planned_transitions", transitions);
        resources.put(REPORT, GSON.toJson(manifest));
        long total = 0;
        for (var value : resources.values()) {
            total += value.getBytes(StandardCharsets.UTF_8).length + 1L;
            if (total > 16 * 1024 * 1024) throw new IOException("Export exceeds 16 MiB");
        }
        Files.createDirectories(folder);
        Path destination=folder.resolve("customdimensions-"+UUID.randomUUID()+".zip");
        Path temporary=Files.createTempFile(folder, ".customdimensions-", ".tmp");
        try {
            try(var zip=new ZipOutputStream(Files.newOutputStream(temporary),StandardCharsets.UTF_8)) {
                JsonObject pack=new JsonObject();pack.addProperty("description","Custom Dimensions — Minecraft 26.3");pack.addProperty("min_format",121);pack.addProperty("max_format",121);
                JsonObject meta=new JsonObject();meta.add("pack",pack);put(zip,"pack.mcmeta",GSON.toJson(meta));
                for (var entry : resources.entrySet()) put(zip, entry.getKey(), entry.getValue());
                put(zip,"README.txt","Custom Dimensions / Zazac1 — MIT\nMinecraft 26.3 / data format 121.\n"
                        +"Uses Minecraft native generation formats; no Custom Dimensions biome source is introduced.\n"
                        +"Referenced mods/datapacks providing biomes, types and noise settings are still required.\n"
                        +"Check "+REPORT+" for dependencies. CANDIDATE and INDEXED do not prove availability. MISSING requires resolution.\n"
                        +"Planned transitions are metadata only. No portal, function or teleportation is installed.\n"
                        +"The export is not installed automatically. Test in a copy of your world and restart the world/server after installation.\n"
                        +"Existing chunks are not regenerated. Replacement plans may depend on the generation settings already persisted in a save.\n"
                        +"Multi-noise parameters are climate intervals and a distance offset, not biome weights or guaranteed area percentages.\n");
                try(var license=DimensionPack.class.getResourceAsStream("/assets/customdimensions/LICENSE.txt")) {
                    if(license!=null)put(zip,"LICENSE.txt",new String(license.readAllBytes(),StandardCharsets.UTF_8));
                }
            }
            try { Files.move(temporary,destination,StandardCopyOption.ATOMIC_MOVE); }
            catch(AtomicMoveNotSupportedException ignored) { Files.move(temporary,destination); }
            return destination;
        } catch(IOException|RuntimeException error) { Files.deleteIfExists(temporary);throw error; }
    }
    private static String path(String kind, String id) {
        String[] parts = id.split(":", 2);
        return "data/" + parts[0] + "/" + kind + "/" + parts[1] + ".json";
    }
    private static void put(ZipOutputStream zip,String path,String text)throws IOException { zip.putNextEntry(new ZipEntry(path));zip.write((text+"\n").getBytes(StandardCharsets.UTF_8));zip.closeEntry(); }
    private DimensionPack() {}
}
