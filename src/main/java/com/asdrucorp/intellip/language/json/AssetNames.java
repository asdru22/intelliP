package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.DataPackContents;

import java.util.List;
import java.util.Optional;

/**
 * Which resource pack folder a value names by the key it is written under ({@code item_model -> items},
 * {@code font -> font}, {@code texture -> textures}): the key's name or its first word, plural like the game's folders,
 * if the project has files there. Nothing here lists folders; they come from the files.
 */
public final class AssetNames {

    private static final List<String> EXTENSIONS = List.of(".json", ".png", ".ogg");

    private AssetNames() {
    }

    /** A folder below {@code assets/<namespace>/} and the extension of the files a reference names there. */
    public record Folder(String name, String extension) {
    }

    public static Optional<Folder> folder(DataPackContents assets, String key) {
        if (key == null || assets.isEmpty()) {
            return Optional.empty();
        }
        String id = JsonLanguageSupport.componentKey(key);
        String name = id.substring(id.indexOf(':') + 1);
        int underscore = name.indexOf('_');
        List<String> words = underscore > 0 ? List.of(name, name.substring(0, underscore)) : List.of(name);
        for (String word : words) {
            for (String folder : List.of(word + "s", word)) {
                for (String extension : EXTENSIONS) {
                    if (!assets.ids(folder, extension).isEmpty()) {
                        return Optional.of(new Folder(folder, extension));
                    }
                }
            }
        }
        return Optional.empty();
    }

    /** The file {@code value} ({@code ns:id}) names in the folder {@code key} names, as a path below {@code assets/}. */
    public static Optional<String> file(DataPackContents assets, String key, String value) {
        int colon = value.indexOf(':');
        if (colon <= 0 || colon == value.length() - 1 || value.startsWith("#")) {
            return Optional.empty();
        }
        return folder(assets, key)
                .map(folder -> value.substring(0, colon) + "/" + folder.name() + "/" + value.substring(colon + 1)
                        + folder.extension())
                .filter(assets::contains);
    }
}
