package fr.zazac1.customdimensions;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.fabricmc.loader.api.FabricLoader;

/** Optional Custom Biomes export V1. Only candidates, never a world registry or biome definitions. */
public final class BiomeExportIndex {
    public static final String REPORT = "custombiomes-export-report.json";
    public record Entry(String id, String name, boolean replacesExisting, boolean surfaceOmitted) {}
    private final Map<String,Entry> entries;

    private BiomeExportIndex(Map<String,Entry> entries) { this.entries = Map.copyOf(entries); }
    public Map<String,Entry> entries() { return entries; }
    public static boolean partnerInstalled() { return FabricLoader.getInstance().isModLoaded("custombiomes"); }

    /** Explicit file operation for the host, independent of mod presence. Never called by chunk generation. */
    public static Optional<BiomeExportIndex> read(Path pack) throws IOException {
        try (ZipFile zip = new ZipFile(pack.toFile())) {
            if (zip.getEntry(REPORT) == null) return Optional.empty();
            var names = new HashSet<String>();
            var files = zip.entries();
            while (files.hasMoreElements()) {
                String name = files.nextElement().getName();
                if (!names.add(name)) throw new IOException("Duplicate ZIP entry " + name);
            }
            var root = StrictJson.object(read(zip, REPORT, 1024 * 1024));
            if (!root.has("format_version")) return Optional.empty(); // pre-contract export
            if (!"1".equals(root.get("format_version").toString())
                    || !new JsonPrimitive("26.3").equals(root.get("minecraft_version"))
                    || !"121".equals(String.valueOf(root.get("data_format"))))
                throw new IOException("Unsupported Custom Biomes index version, Minecraft version or data format");
            var rows = root.getAsJsonArray("biomes");
            if (rows == null || rows.isEmpty() || rows.size() > 256)
                throw new IOException("Expected 1..256 indexed biomes");
            int remaining = 16 * 1024 * 1024;
            var index = new LinkedHashMap<String,Entry>();
            for (var element : rows) {
                var row = element.getAsJsonObject();
                String id = string(row, "id");
                if (id.length() > 200 || !DimensionProject.validId(id))
                    throw new IOException("Invalid indexed biome identifier: " + id);
                if (!bool(row, "placement_not_exported"))
                    throw new IOException("Unexpected placement in Biomes V1: " + id);
                var entry = new Entry(id, string(row, "name"), bool(row, "replaces_existing"),
                        bool(row, "custom_surface_not_exported"));
                if (index.putIfAbsent(id, entry) != null) throw new IOException("Duplicate biome " + id);
                String[] parts = id.split(":", 2);
                String path = "data/" + parts[0] + "/worldgen/biome/" + parts[1] + ".json";
                byte[] bytes = read(zip, path, remaining);
                remaining -= bytes.length;
                try { StrictJson.object(bytes); }
                catch (IOException e) { throw new IOException("Invalid biome definition " + id, e); }
            }
            return Optional.of(new BiomeExportIndex(index));
        } catch (RuntimeException e) {
            throw new IOException("Malformed " + REPORT, e);
        }
    }

    private static byte[] read(ZipFile zip, String path, int remaining) throws IOException {
        ZipEntry entry = zip.getEntry(path);
        if (entry == null || entry.isDirectory()) throw new IOException("Missing " + path);
        if (entry.getSize() > remaining) throw new IOException("Export exceeds size limit at " + path);
        try (var stream = zip.getInputStream(entry)) {
            byte[] data = stream.readNBytes(remaining + 1);
            if (data.length > remaining || data.length != entry.getSize())
                throw new IOException("Invalid size at " + path);
            return data;
        }
    }

    private static String string(JsonObject row, String key) throws IOException {
        var value = row.getAsJsonPrimitive(key);
        if (value == null || !value.isString() || value.getAsString().isBlank())
            throw new IOException("Expected non-empty string " + key);
        return value.getAsString();
    }

    private static boolean bool(JsonObject row, String key) throws IOException {
        var value = row.getAsJsonPrimitive(key);
        if (value == null || !value.isBoolean()) throw new IOException("Expected boolean " + key);
        return value.getAsBoolean();
    }
}
