package com.asdrucorp.intellip.project;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.PatternSyntaxException;

/**
 * The {@code filter} section of {@code pack.mcmeta}: patterns of files that packs applied below this one (vanilla
 * included) lose, as if they were not there. Each pattern has an optional {@code namespace} and {@code path} regular
 * expression; the game tests them with {@link java.util.regex.Matcher#find()}, so patterns written here are anchored.
 * The path is the file's path below its namespace folder, extension included ({@code recipe/stick.json}).
 */
public final class PackFilter {

    /** One {@code block} entry; {@code null} applies to every namespace or path. */
    public record Pattern(String namespace, String path) {

        /** True when the game would filter out file {@code path} of {@code namespace}. Bad regexes match nothing. */
        public boolean matches(String namespace, String path) {
            return finds(this.namespace, namespace) && finds(this.path, path);
        }

        private static boolean finds(String regex, String text) {
            if (regex == null) {
                return true;
            }
            try {
                return java.util.regex.Pattern.compile(regex).matcher(text).find();
            } catch (PatternSyntaxException e) {
                return false;
            }
        }
    }

    /** A pack-relative file or folder ({@code data/minecraft/recipe/stick.json}) split into what a filter tests. */
    public record Target(String root, String namespace, String path, boolean folder) {

        /** True for {@code data/}, false for {@code assets/}. */
        public boolean data() {
            return root.equals("data");
        }

        /**
         * The pattern that removes exactly this file, or everything below this folder (a namespace folder: the whole
         * namespace).
         */
        public Pattern pattern() {
            String ns = "^" + quote(namespace) + "$";
            if (path.isEmpty()) {
                return new Pattern(ns, null);
            }
            return new Pattern(ns, "^" + quote(path) + (folder ? "/" : "$"));
        }

        /**
         * True when {@code patterns} already remove this file, or this whole folder: a pattern for every path of the
         * namespace, or the pattern of this folder or one above it.
         */
        public boolean removedBy(List<Pattern> patterns) {
            if (!folder) {
                return patterns.stream().anyMatch(p -> p.matches(namespace, path));
            }
            List<String> covering = new ArrayList<>();
            String[] parts = path.isEmpty() ? new String[0] : path.split("/");
            for (int i = 1; i <= parts.length; i++) {
                covering.add("^" + quote(String.join("/", Arrays.asList(parts).subList(0, i))) + "/");
            }
            return patterns.stream().anyMatch(p -> p.matches(namespace, path.isEmpty() ? "" : path + "/")
                    && (p.path() == null || covering.contains(p.path())));
        }

        /** {@code minecraft:recipe/stick.json}, {@code minecraft:recipe/}, {@code minecraft}. */
        public String display() {
            return path.isEmpty() ? namespace : namespace + ":" + path + (folder ? "/" : "");
        }
    }

    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private PackFilter() {
    }

    /**
     * What {@code vanillaPath} ({@code data/minecraft/recipe/stick.json}) names for a filter: empty for the pack roots
     * themselves ({@code data}, {@code assets}) and paths outside them.
     */
    public static Optional<Target> target(String vanillaPath, boolean folder) {
        String[] parts = vanillaPath.split("/", 3);
        if (parts.length < 2 || !(parts[0].equals("data") || parts[0].equals("assets")) || parts[1].isEmpty()) {
            return Optional.empty();
        }
        String path = parts.length == 3 ? parts[2] : "";
        return Optional.of(new Target(parts[0], parts[1], path, folder || path.isEmpty()));
    }

    /** The {@code filter.block} patterns of {@code json}; empty when it has none or is no valid JSON. */
    public static List<Pattern> patterns(String json) {
        List<Pattern> patterns = new ArrayList<>();
        try {
            JsonElement root = JsonParser.parseString(json);
            if (root.isJsonObject() && root.getAsJsonObject().get("filter") instanceof JsonObject filter
                    && filter.get("block") instanceof JsonArray block) {
                for (JsonElement element : block) {
                    if (element instanceof JsonObject entry) {
                        patterns.add(new Pattern(string(entry.get("namespace")), string(entry.get("path"))));
                    }
                }
            }
        } catch (RuntimeException e) {
            return List.of();
        }
        return patterns;
    }

    /**
     * {@code json} with {@code pattern} appended to {@code filter.block} (section created when missing; every other key
     * kept). Throws if the text is not a {@code pack.mcmeta}.
     */
    public static String withPattern(String json, Pattern pattern) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject() || !(root.getAsJsonObject().get("pack") instanceof JsonObject)) {
            throw new IllegalArgumentException("Not a pack.mcmeta: it has no \"pack\" object");
        }
        JsonObject object = root.getAsJsonObject();
        JsonObject filter;
        if (object.get("filter") instanceof JsonObject existing) {
            filter = existing;
        } else {
            filter = new JsonObject();
            object.add("filter", filter);
        }
        JsonArray block;
        if (filter.get("block") instanceof JsonArray existing) {
            block = existing;
        } else {
            block = new JsonArray();
            filter.add("block", block);
        }
        JsonObject entry = new JsonObject();
        if (pattern.namespace() != null) {
            entry.addProperty("namespace", pattern.namespace());
        }
        if (pattern.path() != null) {
            entry.addProperty("path", pattern.path());
        }
        block.add(entry);
        return PRETTY.toJson(root) + '\n';
    }

    /** {@code text} with every regex metacharacter escaped by a backslash (ids only hold {@code .} of those). */
    static String quote(String text) {
        StringBuilder quoted = new StringBuilder(text.length() + 4);
        for (char c : text.toCharArray()) {
            if ("\\.[]{}()*+?^$|".indexOf(c) >= 0) {
                quoted.append('\\');
            }
            quoted.append(c);
        }
        return quoted.toString();
    }

    private static String string(JsonElement element) {
        return element != null && element.isJsonPrimitive() ? element.getAsString() : null;
    }
}
