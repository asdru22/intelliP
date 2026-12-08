package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.DataPackContents;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.json.JsonShapeResolver.Step;

import java.util.ArrayList;
import java.util.List;

/**
 * Which resource pack folders a JSON value names where the schema does not say: by its key or the keys around it
 * ({@link AssetNames}), and learned folder templates with the enclosing keys filled in. Shared by completion and links.
 */
final class JsonAssetFolders {

    private final String path;
    private final DataPackLayout.ResourceFile file;
    private final DataPackContents assets;

    /**
     * @param path   the open file's path
     * @param file   what the file is in its data pack, or null
     * @param assets the project's resource pack files, relative to {@code assets/}
     */
    JsonAssetFolders(String path, DataPackLayout.ResourceFile file, DataPackContents assets) {
        this.path = path;
        this.file = file;
        this.assets = assets;
    }

    /**
     * Whether a value may name a resource pack asset by its key: not where it must be a registry entry, and in a data
     * pack file only at positions vanilla uses (a guess from the key alone is too weak there).
     */
    boolean namedAt(List<Shape> shapes) {
        boolean strict = shapes.stream().anyMatch(shape -> shape.reference != null && shape.reference.strict());
        // what goes here is named otherwise: enum names (a select's "when" of charge_type) or a data pack kind's ids
        // (trim_material), never a file the enclosing key's name suggests. Registry ids may be learned by chance
        // ("item_model": "minecraft:stone" is an item too), so they do not count.
        boolean named = shapes.stream().anyMatch(shape -> shape.allowed != null
                || shape.reference != null && !shape.reference.registry() && !shape.reference.id().startsWith("mapper:")
                && AssetKinds.folder(shape.reference.id()) == null);
        return !strict && !named && (file == null || !shapes.isEmpty());
    }

    /**
     * Every resource pack folder the value at the end of {@code path} may name, without repeats: by its key, then by
     * the keys around it, innermost first ({@code "textures": {"layer0": "demo:item/wand"}} names a texture). A model's
     * {@code parent} names a file of the folder the open file is in.
     */
    List<AssetNames.Folder> around(List<Step> path) {
        List<AssetNames.Folder> found = new ArrayList<>();
        for (int i = path.size() - 1; i >= 0; i--) {
            String key = path.get(i).key();
            if (key == null) {
                continue;
            }
            AssetNames.Folder folder = key.equals("parent") && i == path.size() - 1 ? own()
                    : AssetNames.folder(assets, key).orElse(null);
            if (folder != null && !found.contains(folder)) {
                found.add(folder);
            }
        }
        return found;
    }

    /** The folder the open file is in, below {@code assets/<namespace>/}, if the project has files of its kind there. */
    private AssetNames.Folder own() {
        if (path == null) {
            return null;
        }
        String normalized = path.replace('\\', '/');
        int assetsAt = normalized.lastIndexOf("/assets/");
        if (assetsAt < 0) {
            return null;
        }
        String[] parts = normalized.substring(assetsAt + "/assets/".length()).split("/");
        if (parts.length < 3) {
            return null;
        }
        String name = parts[parts.length - 1];
        String extension = name.lastIndexOf('.') < 0 ? "" : name.substring(name.lastIndexOf('.'));
        return assets.ids(parts[1], extension).isEmpty() ? null : new AssetNames.Folder(parts[1], extension);
    }

    /**
     * A learned folder template with its enclosing keys filled in: {@code textures/entity/equipment/{1}} at
     * {@code layers.humanoid[].texture} is {@code textures/entity/equipment/humanoid}; {@code {0}} is the value's own key.
     * Null when a key is missing or is no plain folder name.
     */
    static String filledIn(String template, List<Step> path) {
        List<String> keys = new ArrayList<>();
        for (int i = path.size() - 1; i >= 0; i--) {
            if (path.get(i).key() != null) {
                keys.add(path.get(i).key());
            }
        }
        StringBuilder folder = new StringBuilder();
        for (String part : template.split("/")) {
            if (part.startsWith("{") && part.endsWith("}")) {
                int index = Integer.parseInt(part.substring(1, part.length() - 1));
                if (index >= keys.size() || !keys.get(index).matches("[a-z0-9_.-]+")) {
                    return null;
                }
                part = keys.get(index);
            }
            folder.append(folder.isEmpty() ? "" : "/").append(part);
        }
        return folder.toString();
    }
}
