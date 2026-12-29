package fr.zazac1.customdimensions;

import com.google.gson.*;
import java.util.List;

/** Native 26.3 authoring helpers. Unedited fields belong to the supplying codec. */
public final class GenerationSettings {
    private GenerationSettings() {}

    public record Layer(String block, int height) {
        public Layer {
            if (!DimensionProject.validId(block) || height < 0 || height > 4064)
                throw new IllegalArgumentException("Invalid layer " + block + " x " + height);
        }
    }

    /** Bottom to top. Empty layers are valid for a void world. */
    public static JsonObject flat(String biome, List<Layer> layers, boolean features, boolean lakes) {
        if (!DimensionProject.validId(biome)) throw new IllegalArgumentException("Invalid biome " + biome);
        var settings = new JsonObject();
        settings.addProperty("biome", biome);
        settings.addProperty("features", features);
        settings.addProperty("lakes", lakes);
        var rows = new JsonArray();
        for (Layer layer : layers) {
            var row = new JsonObject();
            row.addProperty("block", layer.block());
            row.addProperty("height", layer.height());
            rows.add(row);
        }
        settings.add("layers", rows);
        validateFlat(settings);
        var result = new JsonObject();
        result.addProperty("type", "minecraft:flat");
        result.add("settings", settings);
        return result;
    }

    public static JsonObject noise(String settings, JsonObject source) {
        if (!DimensionProject.validId(settings) || !DimensionProject.validSource(source))
            throw new IllegalArgumentException("Invalid noise settings or biome source");
        var result = new JsonObject();
        result.addProperty("type", "minecraft:noise");
        result.addProperty("settings", settings);
        result.add("biome_source", source.deepCopy());
        return result;
    }

    public static JsonObject fixed(String biome) {
        if (!DimensionProject.validId(biome)) throw new IllegalArgumentException("Invalid biome " + biome);
        var source = new JsonObject();
        source.addProperty("type", "minecraft:fixed");
        source.addProperty("biome", biome);
        return source;
    }

    static void validateFlat(JsonObject settings) {
        if (!settings.has("layers") || !settings.get("layers").isJsonArray())
            throw new IllegalArgumentException("Missing flat layers");
        int total = 0;
        for (var entry : settings.getAsJsonArray("layers")) {
            if (!entry.isJsonObject()) throw new IllegalArgumentException("Invalid flat layer");
            var row = entry.getAsJsonObject();
            total += integer(row, "height", 0, 4064);
            if (total > 4064) throw new IllegalArgumentException("Flat layers exceed build height");
            if (row.has("block") && !(row.get("block").isJsonPrimitive() &&
                    DimensionProject.validId(row.get("block").getAsString())))
                throw new IllegalArgumentException("Invalid flat block reference");
        }
    }

    static void validateType(JsonObject type) {
        int height = verticalRange(type, 16);
        integer(type, "logical_height", 0, height);
        number(type, "coordinate_scale", 1.0E-5F, 30_000_000);
        number(type, "ambient_light", -Float.MAX_VALUE, Float.MAX_VALUE);
        for (String field : List.of("has_skylight", "has_ceiling"))
            if (!type.has(field) || !type.get(field).isJsonPrimitive() || !type.getAsJsonPrimitive(field).isBoolean())
                throw new IllegalArgumentException("Invalid " + field);
    }

    static void validateNoise(JsonObject settings) {
        if (!settings.has("noise") || !settings.get("noise").isJsonObject())
            throw new IllegalArgumentException("Missing noise range");
        verticalRange(settings.getAsJsonObject("noise"), 0);
        integer(settings, "sea_level", Integer.MIN_VALUE, Integer.MAX_VALUE);
        for (String field : List.of("noise_router", "material_rule", "default_block", "default_fluid"))
            if (!settings.has(field) || settings.get(field).isJsonNull())
                throw new IllegalArgumentException("Missing " + field);
    }

    private static int verticalRange(JsonObject data, int minimumHeight) {
        int y = integer(data, "min_y", -2032, 2031);
        int height = integer(data, "height", minimumHeight, 4064);
        if (y % 16 != 0 || height % 16 != 0 || y + height > 2032)
            throw new IllegalArgumentException("Invalid vertical range: min_y=" + y + ", height=" + height);
        return height;
    }

    private static int integer(JsonObject data, String field, int min, int max) {
        number(data, field, min, max);
        try { return data.get(field).getAsBigDecimal().intValueExact(); }
        catch (ArithmeticException e) { throw new IllegalArgumentException("Invalid integer " + field, e); }
    }

    private static void number(JsonObject data, String field, double min, double max) {
        JsonElement n = data.get(field);
        if (n == null || !n.isJsonPrimitive() || !n.getAsJsonPrimitive().isNumber()
                || !(n.getAsDouble() >= min && n.getAsDouble() <= max))
            throw new IllegalArgumentException("Invalid " + field);
    }
}
