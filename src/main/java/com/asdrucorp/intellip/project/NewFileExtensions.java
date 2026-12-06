package com.asdrucorp.intellip.project;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The extension a new file gets when its name has none, from the pack folder it is created in: functions are
 * {@code .mcfunction}, structures {@code .nbt}, every other data pack file JSON; textures are {@code .png}, sounds
 * {@code .ogg}, most other resource pack files JSON. A name with a {@code .} keeps exactly what was typed, so
 * {@code pack.mcmeta} or {@code notes.txt} can still be created anywhere.
 */
public final class NewFileExtensions {

    private NewFileExtensions() {
    }

    /**
     * The extension (with its dot) to append to the new file {@code input} typed in {@code parent}, or {@code ""}.
     * The input may contain {@code /} or {@code \} like in {@link ProjectFiles#create}: the folder the file ends up in
     * decides. A trailing separator (a folder) or a dot in the file name means no extension is added.
     */
    public static String forNewFile(Path parent, String input) {
        String stripped = input.strip();
        if (stripped.isEmpty() || stripped.endsWith("/") || stripped.endsWith("\\")) {
            return "";
        }
        String[] segments = stripped.split("[/\\\\]");
        String name = segments[segments.length - 1];
        if (name.isEmpty() || name.contains(".")) {
            return "";
        }
        List<String> folders = new ArrayList<>();
        for (Path part : parent) {
            folders.add(part.toString());
        }
        for (int i = 0; i < segments.length - 1; i++) {
            if (!segments[i].isEmpty()) {
                folders.add(segments[i]);
            }
        }
        int top = packRoot(parent, folders);
        if (top < 0) {
            return "";
        }
        String category = folders.get(top + 2);
        if (folders.get(top).equals("data")) {
            return switch (category) {
                case "function", "functions" -> ".mcfunction";
                case "structure", "structures" -> ".nbt";
                default -> ".json";
            };
        }
        return switch (category) {
            case "textures" -> ".png";
            case "sounds" -> ".ogg";
            case "shaders", "texts" -> "";
            default -> ".json";
        };
    }

    /**
     * The index in {@code folders} of the {@code data} or {@code assets} folder that has a namespace and a category
     * below it: the innermost one next to a {@code pack.mcmeta}, else the innermost one. {@code -1} if there is none.
     */
    private static int packRoot(Path parent, List<String> folders) {
        Path base = parent.getRoot() == null ? Path.of("") : parent.getRoot();
        int fallback = -1;
        for (int i = folders.size() - 3; i >= 0; i--) {
            String name = folders.get(i);
            if (!name.equals("data") && !name.equals("assets")) {
                continue;
            }
            if (fallback < 0) {
                fallback = i;
            }
            Path pack = base;
            for (int j = 0; j < i; j++) {
                pack = pack.resolve(folders.get(j));
            }
            if (Files.isRegularFile(pack.resolve("pack.mcmeta"))) {
                return i;
            }
        }
        return fallback;
    }
}
