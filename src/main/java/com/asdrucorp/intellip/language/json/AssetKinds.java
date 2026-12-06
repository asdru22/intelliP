package com.asdrucorp.intellip.language.json;

import java.util.Optional;

/**
 * The kind of a resource pack JSON file, by the folder it is in below its namespace: {@code assets/demo/models/item/a.json}
 * is a {@code assets/models} file, {@code assets/demo/items/a.json} an {@code assets/items} file. The folders are the
 * ones the game's client jar has ({@code models}, {@code items}, {@code blockstates}, {@code atlases}, {@code equipment} …);
 * nothing here lists them. Kinds are prefixed so they never meet a data pack kind ({@code minecraft:…}, {@code function}).
 */
public final class AssetKinds {

    public static final String PREFIX = "assets/";

    private AssetKinds() {
    }

    /**
     * The kind of a file given relative to {@code assets/} ({@code minecraft/models/block/stone.json}). A file right in
     * the namespace folder is a kind of its own by its name ({@code minecraft/gpu_warnlist.json} is
     * {@code assets/gpu_warnlist.json}); a {@code .mcmeta} file is its folder's metadata ({@code
     * minecraft/textures/block/fire_0.png.mcmeta} is {@code assets/textures.mcmeta}).
     */
    public static Optional<String> ofAssetPath(String assetPath) {
        String path = assetPath.replace('\\', '/');
        int namespaceEnd = path.indexOf('/');
        if (namespaceEnd <= 0 || namespaceEnd == path.length() - 1) {
            return Optional.empty();
        }
        int folderEnd = path.indexOf('/', namespaceEnd + 1);
        if (folderEnd < 0) {
            return Optional.of(PREFIX + path.substring(namespaceEnd + 1));
        }
        String kind = PREFIX + path.substring(namespaceEnd + 1, folderEnd);
        return Optional.of(path.endsWith(".mcmeta") ? kind + ".mcmeta" : kind);
    }

    /** The kind of a file given by its full path, if it is inside an {@code assets/} folder. */
    public static Optional<String> ofFile(String path) {
        if (path == null) {
            return Optional.empty();
        }
        String normalized = path.replace('\\', '/');
        int assets = normalized.lastIndexOf("/assets/");
        int start = assets >= 0 ? assets + "/assets/".length() : normalized.startsWith("assets/") ? "assets/".length() : -1;
        return start < 0 ? Optional.empty() : ofAssetPath(normalized.substring(start));
    }

    /**
     * {@code assets/models -> models}; null for a kind that is not an asset kind, or names no folder of files a value can
     * name (a namespace's root file, a folder's {@code .mcmeta}).
     */
    public static String folder(String kind) {
        return kind != null && kind.startsWith(PREFIX) && kind.indexOf('.', PREFIX.length()) < 0
                ? kind.substring(PREFIX.length()) : null;
    }

    /**
     * Marks a folder whose ids keep it: a value written as the file's whole path below its namespace, extension included
     * ({@code "minecraft:textures/entity/copper_golem/copper_golem.png"} of a copper golem statue's special model) names
     * {@code assets/=textures/entity/copper_golem}.
     */
    static final String QUALIFIED = "=";

    /** Whether a folder from {@link #folder} keeps its path in the ids ({@link #QUALIFIED}). */
    public static boolean qualified(String folder) {
        return folder != null && folder.startsWith(QUALIFIED);
    }

    /** The folder itself, without {@link #QUALIFIED}. */
    public static String bare(String folder) {
        return qualified(folder) ? folder.substring(QUALIFIED.length()) : folder;
    }
}
