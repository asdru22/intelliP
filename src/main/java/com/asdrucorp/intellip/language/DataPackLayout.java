package com.asdrucorp.intellip.language;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Where a data pack keeps each kind of resource for one Minecraft version: {@code function} files live in
 * {@code data/<ns>/function/**.mcfunction}, advancements in {@code data/<ns>/advancement/**.json}, block tags in
 * {@code data/<ns>/tags/block/**.json} and so on.
 *
 * <p>The layout comes from the game. Since the data generator writes {@code reports/datapack.json}, that report lists
 * every registry a data pack can add elements or tags to, plus the non-registry resources ({@code function},
 * {@code structure}) with their file format; {@link #fromReport} reads it, so new registries in new versions and
 * snapshots need no code change. Older versions have no such report; {@link #legacy} describes them from the one
 * layout change data packs ever had: format 45 (1.21) renamed seven plural folders to singular.
 *
 * <p>A kind id is a registry id ({@code minecraft:advancement}, {@code minecraft:worldgen/biome}) or the name of a
 * non-registry resource ({@code function}, {@code structure}). Ids the layout does not know resolve to the registry
 * convention: elements in {@code <path>/*.json}, tags in {@code tags/<path>/}.
 */
public final class DataPackLayout {

    public static final String FUNCTION = "function";
    public static final String STRUCTURE = "structure";

    /** The folders renamed from plural to singular in data pack format 45 (24w21a, 1.21). */
    private static final Set<String> RENAMED_FOLDERS = Set.of(
            "function", "structure", "advancement", "recipe", "loot_table", "predicate", "item_modifier");
    /** The tag folders renamed from plural to singular in data pack format 45. */
    private static final Set<String> RENAMED_TAG_FOLDERS = Set.of(
            "function", "block", "item", "entity_type", "fluid", "game_event");

    /** The layout of current versions when no report is available, for example with the bundled grammar. */
    public static final DataPackLayout DEFAULT = legacy(true);

    /**
     * One kind of resource.
     *
     * @param id        the kind id, see the class comment
     * @param folder    folder below {@code data/<ns>/} that holds the elements, or null if packs cannot add any
     * @param extension file extension of an element, with the dot
     * @param tagFolder folder below {@code data/<ns>/} that holds the tags, or null if the kind has no tags
     */
    public record Kind(String id, String folder, String extension, String tagFolder) {
    }

    private final Map<String, Kind> kinds;
    private final boolean singularTagFallback;

    private DataPackLayout(Map<String, Kind> kinds, boolean singularTagFallback) {
        this.kinds = Map.copyOf(kinds);
        this.singularTagFallback = singularTagFallback;
    }

    /**
     * Reads the data generator's {@code reports/datapack.json}:
     * {@code {"registries": {"minecraft:advancement": {"elements": true, "tags": true, ...}, ...},
     * "others": {"function": {"elements": true, "tags": true, "format": "mcfunction"}, ...}}}.
     */
    public static DataPackLayout fromReport(JsonObject report) {
        Map<String, Kind> kinds = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : section(report, "registries").entrySet()) {
            String id = RegistryData.normalize(entry.getKey());
            JsonObject body = entry.getValue().getAsJsonObject();
            String folder = registryFolder(id);
            kinds.put(id, new Kind(id, flag(body, "elements") ? folder : null, ".json",
                    flag(body, "tags") ? "tags/" + folder : null));
        }
        for (Map.Entry<String, JsonElement> entry : section(report, "others").entrySet()) {
            String id = entry.getKey();
            JsonObject body = entry.getValue().getAsJsonObject();
            String format = body.has("format") ? body.get("format").getAsString() : "json";
            kinds.put(id, new Kind(id, flag(body, "elements") ? id : null, extensionOf(format),
                    flag(body, "tags") ? "tags/" + id : null));
        }
        return new DataPackLayout(kinds, true);
    }

    /**
     * The layout of a version without {@code datapack.json}.
     *
     * @param singularFolders whether its data pack format is at least 45 ({@code PackFormats.singularDataFolders()})
     */
    public static DataPackLayout legacy(boolean singularFolders) {
        Map<String, Kind> kinds = new HashMap<>();
        String suffix = singularFolders ? "" : "s";
        for (String renamed : RENAMED_FOLDERS) {
            boolean registry = !renamed.equals(FUNCTION) && !renamed.equals(STRUCTURE);
            String id = registry ? RegistryData.normalize(renamed) : renamed;
            String extension = renamed.equals(FUNCTION) ? ".mcfunction" : renamed.equals(STRUCTURE) ? ".nbt" : ".json";
            String tagFolder = renamed.equals(STRUCTURE) ? null : tagFolder(renamed, singularFolders);
            kinds.put(id, new Kind(id, renamed + suffix, extension, tagFolder));
        }
        return new DataPackLayout(kinds, singularFolders);
    }

    /** The kind with this id; unknown ids follow the registry convention. Never null. */
    public Kind kind(String id) {
        Kind known = kinds.get(id);
        if (known != null) {
            return known;
        }
        String registry = RegistryData.normalize(id);
        known = kinds.get(registry);
        if (known != null) {
            return known;
        }
        String folder = registryFolder(registry);
        String tags = singularTagFallback || !RENAMED_TAG_FOLDERS.contains(folder) ? folder : folder + "s";
        return new Kind(registry, folder, ".json", "tags/" + tags);
    }

    /**
     * The folder names the game reads right below {@code data/<ns>/} for this layout: the first part of every kind's
     * folder and tag folder ({@code loot_table}, {@code worldgen}, {@code tags} …). Anything else there is ignored by
     * the game.
     */
    public Set<String> topFolders() {
        Set<String> folders = new TreeSet<>();
        for (Kind kind : kinds()) {
            if (kind.folder() != null) {
                folders.add(firstSegment(kind.folder()));
            }
            if (kind.tagFolder() != null) {
                folders.add(firstSegment(kind.tagFolder()));
            }
        }
        return Collections.unmodifiableSet(folders);
    }

    private static String firstSegment(String folder) {
        int slash = folder.indexOf('/');
        return slash < 0 ? folder : folder.substring(0, slash);
    }

    public Collection<Kind> kinds() {
        return kinds.values();
    }

    /**
     * A file of a data pack: which kind of resource it is, whether it is a tag, and its id.
     *
     * @param kind the kind of resource; for a tag, the kind the tag groups (a block tag has kind {@code minecraft:block})
     * @param tag  whether the file is a tag ({@code data/<ns>/tags/<kind folder>/…json})
     * @param id   the resource id, {@code <ns>:<path>} without extension and without {@code #}
     */
    public record ResourceFile(Kind kind, boolean tag, String id) {
    }

    /**
     * What the file at {@code dataPath} (relative to {@code data/}, {@code /} separators) is: an advancement, a block
     * tag, a biome … The longest known folder wins ({@code worldgen/biome} over a hypothetical {@code worldgen}); folders
     * this layout does not know follow the registry convention ({@code worldgen/<name>/} or {@code <name>/}). Empty when
     * the path has no namespace and kind folder.
     */
    public Optional<ResourceFile> locate(String dataPath) {
        String path = dataPath.replace('\\', '/');
        int slash = path.indexOf('/');
        if (slash <= 0) {
            return Optional.empty();
        }
        String namespace = path.substring(0, slash);
        String rest = path.substring(slash + 1);
        boolean tag = rest.startsWith("tags/");
        Kind best = null;
        String bestFolder = null;
        for (Kind kind : kinds.values()) {
            String folder = tag ? kind.tagFolder() : kind.folder();
            String extension = tag ? ".json" : kind.extension();
            if (folder != null && rest.startsWith(folder + "/") && rest.endsWith(extension)
                    && (bestFolder == null || folder.length() > bestFolder.length())) {
                best = kind;
                bestFolder = folder;
            }
        }
        if (best == null) {
            String below = tag ? rest.substring("tags/".length()) : rest;
            String[] parts = below.split("/");
            if (parts.length < 2) {
                return Optional.empty();
            }
            String folder = parts[0].equals("worldgen") && parts.length > 2 ? parts[0] + "/" + parts[1] : parts[0];
            best = kind(RegistryData.normalize(folder));
            bestFolder = tag ? "tags/" + folder : folder;
        }
        String name = rest.substring(bestFolder.length() + 1);
        int dot = name.lastIndexOf('.');
        if (dot > name.lastIndexOf('/')) {
            name = name.substring(0, dot);
        }
        return name.isEmpty() ? Optional.empty() : Optional.of(new ResourceFile(best, tag, namespace + ":" + name));
    }

    /**
     * The part of a file path below a data pack's {@code data/} folder ({@code my_pack/advancement/root.json}), for
     * any path ({@code C:\packs\datapack\data\my_pack\advancement\root.json}). With several {@code data} folders in the
     * path, the innermost one followed by a folder this layout knows wins. Empty when the path is not in a {@code data/}
     * folder.
     */
    public Optional<String> dataPath(String path) {
        String[] parts = path.replace('\\', '/').split("/");
        String fallback = null;
        for (int i = parts.length - 1; i >= 0; i--) {
            if (!parts[i].equals("data") || parts.length - i < 4) {
                continue;
            }
            String candidate = String.join("/", Arrays.asList(parts).subList(i + 1, parts.length));
            String rest = candidate.substring(candidate.indexOf('/') + 1);
            boolean tag = rest.startsWith("tags/");
            for (Kind kind : kinds.values()) {
                String folder = tag ? kind.tagFolder() : kind.folder();
                if (folder != null && rest.startsWith(folder + "/")) {
                    return Optional.of(candidate);
                }
            }
            if (fallback == null) {
                fallback = candidate;
            }
        }
        return Optional.ofNullable(fallback);
    }

    /**
     * The file a resource reference points at, relative to {@code data/}: {@code my_pack:tick} of kind
     * {@code function} is {@code my_pack/function/tick.mcfunction}, {@code #minecraft:logs} of kind
     * {@code minecraft:block} is {@code minecraft/tags/block/logs.json}. Empty when the kind has no such folder.
     */
    public Optional<String> path(String written, String kindId) {
        boolean tag = written.startsWith("#");
        String id = RegistryData.normalize(tag ? written.substring(1) : written);
        int colon = id.indexOf(':');
        Kind kind = kind(kindId);
        String folder = tag ? kind.tagFolder() : kind.folder();
        if (folder == null || colon == id.length() - 1) {
            return Optional.empty();
        }
        return Optional.of(id.substring(0, colon) + "/" + folder + "/" + id.substring(colon + 1)
                + (tag ? ".json" : kind.extension()));
    }

    /**
     * The file a reference to a missing resource would be created as, relative to {@code data/}: a data pack's own
     * function or JSON file of a kind this layout knows ({@code my_pack:nope} of kind {@code minecraft:loot_table} is
     * {@code my_pack/loot_table/nope.json}). Empty for tags (other packs may add to them), {@code minecraft:} ids (the
     * game's own), ids without a namespace, kinds the version has no folder for and structures (binary files).
     */
    public Optional<String> creatablePath(String written, String kindId) {
        if (written.startsWith("#") || written.indexOf(':') <= 0 || written.startsWith("minecraft:")) {
            return Optional.empty();
        }
        Kind kind = kinds.containsKey(kindId) ? kinds.get(kindId) : kinds.get(RegistryData.normalize(kindId));
        if (kind == null || kind.folder() == null
                || !(kind.extension().equals(".mcfunction") || kind.extension().equals(".json"))) {
            return Optional.empty();
        }
        return path(written, kindId);
    }

    /** {@code minecraft:worldgen/biome -> worldgen/biome}, {@code foo:bar -> foo/bar}. */
    private static String registryFolder(String registryId) {
        int colon = registryId.indexOf(':');
        String namespace = registryId.substring(0, colon);
        String path = registryId.substring(colon + 1);
        return namespace.equals("minecraft") ? path : namespace + "/" + path;
    }

    private static String tagFolder(String folder, boolean singularFolders) {
        return "tags/" + (singularFolders || !RENAMED_TAG_FOLDERS.contains(folder) ? folder : folder + "s");
    }

    /** The file extension of a {@code datapack.json} format: {@code mcfunction}, {@code structure} (NBT) or JSON. */
    private static String extensionOf(String format) {
        return switch (format) {
            case "structure", "nbt" -> ".nbt";
            case "json" -> ".json";
            default -> "." + format;
        };
    }

    private static JsonObject section(JsonObject report, String name) {
        JsonElement section = report.get(name);
        return section != null && section.isJsonObject() ? section.getAsJsonObject() : new JsonObject();
    }

    private static boolean flag(JsonObject body, String name) {
        return body.has(name) && body.get(name).getAsBoolean();
    }
}
