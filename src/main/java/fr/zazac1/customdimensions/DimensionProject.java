package fr.zazac1.customdimensions;

import com.google.gson.*;
import java.util.*;

/** A blueprint, independent of world activation. Native fields not edited are preserved. */
public final class DimensionProject {
    public String projectKey = UUID.randomUUID().toString();
    public String name = "";
    public String id = "customdimensions:my_dimension";
    public String baseId = "minecraft:overworld";
    public boolean replaceExisting;
    public JsonObject baseData = new JsonObject();
    public String dimensionType = "minecraft:overworld";
    public String seaLevel = "";
    public JsonObject noiseData;
    public NamedResource customType;
    public NamedResource customNoise;
    public List<DimensionTransition> transitions = new ArrayList<>();

    /** A local resource definition. Never overwrite built-in registries implicitly. */
    public record NamedResource(String id, JsonObject data) {
        public NamedResource {
            if (!validId(id) || id.startsWith("minecraft:") || data == null)
                throw new IllegalArgumentException("Invalid local resource " + id);
            data = data.deepCopy();
        }
        @Override public JsonObject data() { return data.deepCopy(); }
    }

    public static DimensionProject create(DimensionCatalog.Snapshot catalog, String template, String id,
                                          String name, boolean replace) {
        var base = catalog.dimensions().get(template);
        if (base == null) throw new IllegalArgumentException("Unknown dimension template " + template);
        if (!replace && catalog.dimensions().containsKey(id))
            throw new IllegalArgumentException("Dimension already exists: " + id);
        var draft = new DimensionProject();
        draft.name = name;
        draft.id = id;
        draft.replaceExisting = replace;
        draft.useTemplate(template, base.json(), catalog.noise());
        String error = draft.problem();
        if (error != null) throw new IllegalArgumentException(id + ": " + error);
        return draft;
    }

    public void defineType(String id, JsonObject type) {
        GenerationSettings.validateType(type);
        customType = new NamedResource(id, type);
        dimensionType = id;
    }

    public void defineNoise(String id, JsonObject noise) {
        if (!canChangeSource()) throw new IllegalStateException("Noise generator required");
        GenerationSettings.validateNoise(noise);
        customNoise = new NamedResource(id, noise);
        baseData.getAsJsonObject("generator").addProperty("settings", id);
        // A named resource is edited via defineNoise. A sea level override would silently inline it.
        noiseData = null;
        seaLevel = "";
    }

    /** Explicit generator change, keeping the type, native dimension fields and transitions. */
    public void generator(JsonObject generator, Map<String, String> noiseTemplates) {
        JsonObject next = baseData.deepCopy();
        next.add("generator", generator.deepCopy());
        if (!dimensionType.isEmpty()) next.addProperty("type", dimensionType);
        useTemplate(baseId, next.toString(), noiseTemplates);
    }

    private static final Gson GSON = new GsonBuilder().serializeNulls().create();
    public DimensionProject copy() {
        var json = GSON.toJsonTree(this).getAsJsonObject();
        if (noiseData == null) json.remove("noiseData");
        return GSON.fromJson(json, DimensionProject.class);
    }
    public static boolean validId(String value) {
        if (value == null || !value.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) return false;
        String namespace=value.substring(0,value.indexOf(':'));
        if(namespace.equals(".")||namespace.equals(".."))return false;
        String path = value.substring(value.indexOf(':') + 1);
        return !path.startsWith("/") && !path.endsWith("/") && Arrays.stream(path.split("/", -1)).noneMatch(s -> s.isEmpty() || s.equals(".") || s.equals(".."));
    }
    public boolean canChangeSource() { var generator=baseData.getAsJsonObject("generator"); return generator!=null && generator.has("type") && generator.get("type").isJsonPrimitive() && "minecraft:noise".equals(generator.get("type").getAsString()); }
    public void useTemplate(String templateId, String json, Map<String, String> noiseTemplates) {
        var next = JsonParser.parseString(json).getAsJsonObject();
        var type = next.get("type");
        if (type == null || !(type.isJsonObject() || type.isJsonPrimitive() && validId(type.getAsString())))
            throw new IllegalArgumentException("Invalid dimension type");
        String nextType = type.isJsonPrimitive() ? type.getAsString() : "";
        var generator = next.getAsJsonObject("generator");
        if (generator == null || !generator.has("type") || !generator.get("type").isJsonPrimitive()
                || !validId(generator.get("type").getAsString())) throw new IllegalArgumentException("Invalid generator");
        boolean noise = "minecraft:noise".equals(generator.get("type").getAsString());
        JsonElement settings = noise ? generator.get("settings") : null;
        JsonObject nextNoise = settings != null && settings.isJsonObject() ? settings.getAsJsonObject().deepCopy()
                : settings != null && settings.isJsonPrimitive() && noiseTemplates.containsKey(settings.getAsString())
                ? JsonParser.parseString(noiseTemplates.get(settings.getAsString())).getAsJsonObject() : null;
        baseId = templateId;
        baseData = next;
        dimensionType = nextType;
        if (customType != null && !customType.id().equals(nextType)) customType = null;
        if (customNoise != null && !new JsonPrimitive(customNoise.id()).equals(settings)) customNoise = null;
        noiseData = customNoise == null ? nextNoise : null;
        seaLevel = "";
    }
    public JsonObject source() { var g=baseData.getAsJsonObject("generator");return g==null || !g.has("biome_source") || !g.get("biome_source").isJsonObject()?null:g.getAsJsonObject("biome_source"); }
    public void source(JsonObject source){baseData.getAsJsonObject("generator").add("biome_source",source.deepCopy());}
    public static final List<String> AXES=List.of("temperature","humidity","continentalness","erosion","depth","weirdness");
    public static boolean climateValue(JsonElement value){
        if(value==null)return false;
        if(value.isJsonArray())return value.getAsJsonArray().size()==2 && number(value.getAsJsonArray().get(0),-2,2) && number(value.getAsJsonArray().get(1),-2,2) && value.getAsJsonArray().get(0).getAsDouble()<=value.getAsJsonArray().get(1).getAsDouble();
        return number(value,-2,2);
    }
    private static boolean number(JsonElement e,double min,double max){try{return e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() && Double.isFinite(e.getAsDouble()) && e.getAsDouble()>=min && e.getAsDouble()<=max;}catch(RuntimeException error){return false;}}
    private static boolean biomeReference(JsonElement value){return value!=null&&(value.isJsonObject()||value.isJsonPrimitive()&&validId(value.getAsString()));}
    public static boolean validSource(JsonObject s){
        try{
            if (s == null || !s.has("type") || !s.get("type").isJsonPrimitive()) return false;
            String type=s.get("type").getAsString();if(!validId(type))return false;
            if(type.equals("minecraft:fixed"))return biomeReference(s.get("biome"));
            if(type.equals("minecraft:checkerboard"))return ((s.get("biomes").isJsonPrimitive()&&s.get("biomes").getAsString().startsWith("#")&&validId(s.get("biomes").getAsString().substring(1)))||s.get("biomes").isJsonArray()&&!s.getAsJsonArray("biomes").isEmpty() && s.getAsJsonArray("biomes").asList().stream().allMatch(DimensionProject::biomeReference)) && (!s.has("scale")||number(s.get("scale"),0,62)&&s.get("scale").getAsDouble()==s.get("scale").getAsInt());
            if(type.equals("minecraft:multi_noise")){
                if(s.has("preset"))return !s.has("biomes")&&(s.get("preset").isJsonObject()||s.get("preset").isJsonPrimitive()&&validId(s.get("preset").getAsString()));
                var entries=s.getAsJsonArray("biomes");if(entries.isEmpty())return false;
                for(var entry:entries){var row=entry.getAsJsonObject();if(!biomeReference(row.get("biome")))return false;var p=row.getAsJsonObject("parameters");for(String axis:AXES)if(!climateValue(p.get(axis)))return false;if(!number(p.get("offset"),0,1))return false;}
            }
            return true; // Preserve a mod's schema; only its own codec can validate it.
        }catch(RuntimeException error){return false;}
    }
    public String problem() {
        try {
            UUID.fromString(projectKey);
            if (name == null || name.isBlank() || name.length() > 120 || !validId(id) || !validId(baseId) || !(validId(dimensionType) || (dimensionType!=null && dimensionType.isEmpty() && baseData.has("type") && baseData.get("type").isJsonObject()))) return "identity";
            if (!replaceExisting && id.startsWith("minecraft:")) return "identity";
            if (replaceExisting && !id.equals(baseId)) return "replacement";
            if (!baseData.has("generator") || !baseData.has("type")) return "template";
            var generatorId = baseData.getAsJsonObject("generator").get("type");
            if(!generatorId.isJsonPrimitive() || !validId(generatorId.getAsString()))return "template";
            if (canChangeSource() && source()!=null && !validSource(source())) return "source";
            if (customType != null && !customType.id().equals(dimensionType)) return "template";
            if (customNoise != null && (!canChangeSource() || !seaLevel.isEmpty() ||
                    !new JsonPrimitive(customNoise.id()).equals(baseData.getAsJsonObject("generator").get("settings")))) return "template";
            if (customType != null) GenerationSettings.validateType(customType.data);
            if (customNoise != null) GenerationSettings.validateNoise(customNoise.data);
            var links = new HashSet<String>();
            for (var link : transitions) if (!id.equals(link.source()) || !links.add(link.id())) return "identity";
            if (!seaLevel.isEmpty() && (noiseData == null || !canChangeSource() || Integer.parseInt(seaLevel) < -2032 || Integer.parseInt(seaLevel) > 2031)) return "sea_level";
            return null;
        } catch (RuntimeException error) { return "template"; }
    }
    public JsonObject dimensionJson() {
        String error = problem(); if (error != null) throw new IllegalArgumentException(error);
        JsonObject result = baseData.deepCopy(); if(!dimensionType.isEmpty())result.addProperty("type", dimensionType);
        var generator = result.getAsJsonObject("generator");
        if (!seaLevel.isEmpty()) { var settings = noiseData.deepCopy(); settings.addProperty("sea_level", Integer.parseInt(seaLevel)); generator.add("settings", settings); }
        return result;
    }
}
