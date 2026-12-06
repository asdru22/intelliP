package com.asdrucorp.intellip.project;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Map;
import java.util.Optional;

/**
 * Writes {@code pack.mcmeta}, reads its format and moves it to another format. Formats that support it get {@code min_format}/{@code max_format}
 * ({@code [major, minor]}); older formats get the classic {@code pack_format} integer.
 */
public final class PackMcmeta {

    private static final Gson GSON = new Gson();
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** {@code %1$d} major, {@code %2$d} minor, {@code %3$s} description as a JSON string. */
    private static final String MIN_MAX_FORMAT = """
            {
              "pack": {
                "min_format": [%1$d, %2$d],
                "max_format": [%1$d, %2$d],
                "description": [%3$s]
              }
            }
            """;

    /** {@code %1$d} pack format, {@code %2$s} description as a JSON string. */
    private static final String PACK_FORMAT = """
            {
              "pack": {
                "pack_format": %1$d,
                "description": [%2$s]
              }
            }
            """;

    private PackMcmeta() {
    }

    public static String dataPack(PackFormats formats, String description) {
        return render(formats.data(), PackFormats.DATA_MIN_MAX_FORMAT_SINCE, description);
    }

    public static String resourcePack(PackFormats formats, String description) {
        return render(formats.resource(), PackFormats.RESOURCE_MIN_MAX_FORMAT_SINCE, description);
    }

    static String render(PackVersion format, int minMaxSince, String description) {
        String jsonDescription = GSON.toJson(description);
        return format.major() >= minMaxSince
                ? MIN_MAX_FORMAT.formatted(format.major(), format.minor(), jsonDescription)
                : PACK_FORMAT.formatted(format.major(), jsonDescription);
    }

    /**
     * The format a {@code pack.mcmeta} declares: {@code min_format} ({@code 88} or {@code [88, 0]}), else
     * {@code pack_format}. Empty when the text is not such a file.
     */
    public static Optional<PackVersion> formatOf(String json) {
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject() || !(root.getAsJsonObject().get("pack") instanceof JsonObject pack)) {
                return Optional.empty();
            }
            Optional<PackVersion> min = version(pack.get("min_format"));
            return min.isPresent() ? min : version(pack.get("pack_format"));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /**
     * {@code json} declaring {@code format} the way that format reads it: {@code min_format}/{@code max_format} from
     * {@code minMaxSince} on, else {@code pack_format}. Other format keys ({@code supported_formats} too) are replaced;
     * every other key is kept, after the format. Throws if the text is not a {@code pack.mcmeta}.
     */
    public static String withFormat(String json, PackVersion format, int minMaxSince) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject() || !(root.getAsJsonObject().get("pack") instanceof JsonObject pack)) {
            throw new IllegalArgumentException("Not a pack.mcmeta: it has no \"pack\" object");
        }
        JsonObject changed = new JsonObject();
        if (format.major() >= minMaxSince) {
            changed.add("min_format", pair(format));
            changed.add("max_format", pair(format));
        } else {
            changed.addProperty("pack_format", format.major());
        }
        for (Map.Entry<String, JsonElement> entry : pack.entrySet()) {
            switch (entry.getKey()) {
                case "min_format", "max_format", "pack_format", "supported_formats" -> {
                }
                default -> changed.add(entry.getKey(), entry.getValue());
            }
        }
        root.getAsJsonObject().add("pack", changed);
        return PRETTY.toJson(root) + '\n';
    }

    private static JsonArray pair(PackVersion format) {
        JsonArray array = new JsonArray();
        array.add(format.major());
        array.add(format.minor());
        return array;
    }

    private static Optional<PackVersion> version(JsonElement element) {
        if (element == null) {
            return Optional.empty();
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
            return Optional.of(PackVersion.of(element.getAsInt()));
        }
        if (element.isJsonArray() && !element.getAsJsonArray().isEmpty()) {
            JsonArray array = element.getAsJsonArray();
            return Optional.of(new PackVersion(array.get(0).getAsInt(), array.size() > 1 ? array.get(1).getAsInt() : 0));
        }
        return Optional.empty();
    }
}
