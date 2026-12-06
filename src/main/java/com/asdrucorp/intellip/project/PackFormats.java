package com.asdrucorp.intellip.project;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * The data pack and resource pack formats of one Minecraft version, as the game itself reports them in
 * the {@code version.json} at the root of its jar.
 */
public record PackFormats(PackVersion data, PackVersion resource) {

    /** First data pack format that understands {@code min_format}/{@code max_format} (25w31a, 1.21.9). */
    public static final int DATA_MIN_MAX_FORMAT_SINCE = 82;
    /** First resource pack format that understands {@code min_format}/{@code max_format} (25w31a, 1.21.9). */
    public static final int RESOURCE_MIN_MAX_FORMAT_SINCE = 65;
    /** First data pack format with singular folder names such as {@code function/} (24w21a, 1.21). */
    public static final int DATA_SINGULAR_FOLDERS_SINCE = 45;

    /** Whether the data pack's registry folders are singular ({@code function/}) or plural ({@code functions/}). */
    public boolean singularDataFolders() {
        return data.major() >= DATA_SINGULAR_FOLDERS_SINCE;
    }

    /**
     * Reads {@code pack_version} from a game {@code version.json}. Three shapes exist:
     * {@code {"resource_major": 97, "resource_minor": 1, "data_major": 121, "data_minor": 0}} (1.21.9+),
     * {@code {"resource": 34, "data": 48}} (1.18 to 1.21.8) and a bare integer (older).
     */
    public static PackFormats fromVersionJson(JsonObject versionJson) {
        JsonElement packVersion = versionJson.get("pack_version");
        if (packVersion == null || packVersion.isJsonNull()) {
            throw new IllegalArgumentException("version.json has no pack_version");
        }
        if (packVersion.isJsonPrimitive()) {
            PackVersion both = PackVersion.of(packVersion.getAsInt());
            return new PackFormats(both, both);
        }
        JsonObject object = packVersion.getAsJsonObject();
        if (object.has("data_major")) {
            return new PackFormats(
                    new PackVersion(object.get("data_major").getAsInt(), intOrZero(object, "data_minor")),
                    new PackVersion(object.get("resource_major").getAsInt(), intOrZero(object, "resource_minor")));
        }
        return new PackFormats(PackVersion.of(object.get("data").getAsInt()),
                PackVersion.of(object.get("resource").getAsInt()));
    }

    private static int intOrZero(JsonObject object, String key) {
        return object.has(key) ? object.get(key).getAsInt() : 0;
    }
}
