package com.asdrucorp.intellip.misode;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The generators misode offers, read from its own {@code src/config.json}, and which one edits a given file. No table
 * of ours: a generator's folder is its {@code path}, or its {@code id} when it has none ({@code loot_table},
 * {@code worldgen/biome}, {@code tags/item}), below {@code data/<ns>/}, or below {@code assets/<ns>/} for generators
 * tagged {@code assets}. Generators without a folder ({@code noPath}) and those of partner mods ({@code dependency})
 * are left out.
 *
 * <p>Data pack folders depend on the Minecraft version (before 1.21, loot tables lived in {@code loot_tables/} and item
 * tags in {@code tags/items/}), so a data generator named after a registry takes its folder from the game's
 * {@link DataPackLayout}, like completion does. Two files have a fixed name instead of a folder, as misode itself
 * special-cases them: {@code pack.mcmeta} at a pack's root ({@code pack_mcmeta}), and a resource generator without a
 * {@code path}, whose file is named after it, directly in the namespace ({@code assets/<ns>/sounds.json}).
 */
public final class MisodeGenerators {

    public static final MisodeGenerators EMPTY = new MisodeGenerators(List.of(), List.of());

    /**
     * One misode generator.
     *
     * @param id         misode's id, e.g. {@code loot_table}, {@code tag/item}
     * @param url        page below misode's root, e.g. {@code loot-table}, {@code tags/item}
     * @param folder     folder below {@code data/<ns>/} or {@code assets/<ns>/}
     * @param ownPath    whether misode's config gives the folder ({@code path}) rather than it being the id
     * @param assets     whether the files live in a resource pack
     * @param extension  file extension with the dot, usually {@code .json}
     * @param minVersion first Minecraft version that has it, or null
     * @param maxVersion last Minecraft version that has it, or null
     */
    public record Generator(String id, String url, String folder, boolean ownPath, boolean assets, String extension,
                            String minVersion, String maxVersion) {
    }

    /** misode's id for the generator of {@code pack.mcmeta}. */
    static final String PACK_MCMETA = "pack_mcmeta";

    private final List<Generator> generators;
    /** misode's version ids, oldest first. */
    private final List<String> versions;

    private MisodeGenerators(List<Generator> generators, List<String> versions) {
        this.generators = List.copyOf(generators);
        this.versions = List.copyOf(versions);
    }

    /** Reads misode's {@code config.json}: {@code {"versions": [{"id": …}], "generators": [{"id", "url", …}]}}. */
    public static MisodeGenerators fromConfig(JsonObject config) {
        List<String> versions = new ArrayList<>();
        if (config.has("versions")) {
            for (JsonElement version : config.getAsJsonArray("versions")) {
                versions.add(version.getAsJsonObject().get("id").getAsString());
            }
        }
        List<Generator> generators = new ArrayList<>();
        if (config.has("generators")) {
            for (JsonElement element : config.getAsJsonArray("generators")) {
                JsonObject gen = element.getAsJsonObject();
                if (flag(gen, "noPath") || gen.has("dependency") || !gen.has("id") || !gen.has("url")) {
                    continue;
                }
                String id = gen.get("id").getAsString();
                boolean assets = gen.has("tags") && gen.getAsJsonArray("tags").asList().stream()
                        .anyMatch(tag -> tag.getAsString().equals("assets"));
                generators.add(new Generator(id, gen.get("url").getAsString(),
                        string(gen, "path", id), gen.has("path"), assets, string(gen, "ext", ".json"),
                        string(gen, "minVersion", null), string(gen, "maxVersion", null)));
            }
        }
        return new MisodeGenerators(generators, versions);
    }

    public boolean isEmpty() {
        return generators.isEmpty();
    }

    /** {@link #find(String, String, DataPackLayout)} with the layout of current versions. */
    public Optional<Generator> find(String path, String version) {
        return find(path, version, DataPackLayout.DEFAULT);
    }

    /**
     * The generator that edits the file at {@code path} (any path, any separators) in Minecraft {@code version}: the
     * innermost {@code data/} or {@code assets/} folder followed by {@code <ns>/<folder>/…<name><extension>}, the
     * longest folder winning ({@code worldgen/biome} over {@code worldgen}), or one of the fixed-name files (see the
     * class comment). {@code version} may be null or unknown to misode; then every generator counts. {@code layout}
     * places the data pack folders of that version.
     */
    public Optional<Generator> find(String path, String version, DataPackLayout layout) {
        if (path == null) {
            return Optional.empty();
        }
        String[] parts = path.replace('\\', '/').split("/");
        if (parts[parts.length - 1].equals("pack.mcmeta")) {
            return generators.stream()
                    .filter(gen -> gen.id().equals(PACK_MCMETA) && available(gen, version))
                    .findFirst();
        }
        for (int i = parts.length - 3; i >= 0; i--) {
            boolean assets = parts[i].equals("assets");
            if (!assets && !parts[i].equals("data")) {
                continue;
            }
            String rest = String.join("/", List.of(parts).subList(i + 2, parts.length));
            Generator best = null;
            String bestFolder = null;
            for (Generator gen : generators) {
                if (gen.assets() != assets || gen.id().equals(PACK_MCMETA) || !rest.endsWith(gen.extension())
                        || !available(gen, version)) {
                    continue;
                }
                String folder = assets ? gen.folder() : dataFolder(gen, layout);
                // A resource generator without a path of its own edits one file named after it (sounds.json).
                boolean named = assets && !gen.ownPath();
                boolean matches = named ? rest.equals(folder + gen.extension()) : rest.startsWith(folder + "/");
                if (matches && (best == null || folder.length() > bestFolder.length())) {
                    best = gen;
                    bestFolder = folder;
                }
            }
            if (best != null) {
                return Optional.of(best);
            }
        }
        return Optional.empty();
    }

    /**
     * The folder of a data generator in {@code layout}: for {@code tag/<kind>}, where that version keeps the kind's tags;
     * for a generator named after its folder (a registry), where that version keeps the registry's elements; otherwise
     * misode's {@code path}.
     */
    private static String dataFolder(Generator gen, DataPackLayout layout) {
        if (gen.id().startsWith("tag/")) {
            String tags = layout.kind(gen.id().substring("tag/".length())).tagFolder();
            return tags != null ? tags : gen.folder();
        }
        if (gen.folder().equals(gen.id())) {
            String folder = layout.kind(gen.id()).folder();
            return folder != null ? folder : gen.folder();
        }
        return gen.folder();
    }

    /** {@code version} if misode knows it, for its {@code ?version=} parameter. */
    public Optional<String> knownVersion(String version) {
        return version != null && versions.contains(version) ? Optional.of(version) : Optional.empty();
    }

    private boolean available(Generator gen, String version) {
        int current = version == null ? -1 : versions.indexOf(version);
        if (current < 0) {
            return true;
        }
        int min = gen.minVersion() == null ? -1 : versions.indexOf(gen.minVersion());
        int max = gen.maxVersion() == null ? -1 : versions.indexOf(gen.maxVersion());
        return (min < 0 || current >= min) && (max < 0 || current <= max);
    }

    private static boolean flag(JsonObject object, String key) {
        return object.has(key) && object.get(key).getAsBoolean();
    }

    private static String string(JsonObject object, String key, String fallback) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : fallback;
    }
}
