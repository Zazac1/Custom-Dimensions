package fr.zazac1.customdimensions;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** One strict UTF-8 object. Callers must bound the bytes they read before parsing. */
public final class StrictJson {
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();

    public static JsonObject object(byte[] data) throws IOException {
        var text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data));
        try (var reader = JSON.newJsonReader(new StringReader(text.toString()))) {
            reader.setNestingLimit(256);
            JsonElement value = readValue(reader);
            if (value == null || !value.isJsonObject() || reader.peek() != JsonToken.END_DOCUMENT)
                throw new IOException("Expected exactly one JSON object");
            return value.getAsJsonObject();
        } catch (RuntimeException error) {
            throw new IOException("Invalid JSON object", error);
        }
    }

    /** Gson normally keeps the last value of duplicate JSON keys, which would lose data on save. */
    private static JsonElement readValue(JsonReader reader) throws IOException {
        return switch (reader.peek()) {
            case BEGIN_OBJECT -> {
                reader.beginObject();
                var object = new JsonObject();
                while (reader.hasNext()) {
                    String key = reader.nextName();
                    if (object.has(key)) throw new IOException("Duplicate JSON key at " + reader.getPath());
                    object.add(key, readValue(reader));
                }
                reader.endObject();
                yield object;
            }
            case BEGIN_ARRAY -> {
                reader.beginArray();
                var array = new JsonArray();
                while (reader.hasNext()) array.add(readValue(reader));
                reader.endArray();
                yield array;
            }
            default -> JSON.fromJson(reader, JsonElement.class);
        };
    }

    private StrictJson() {}
}
