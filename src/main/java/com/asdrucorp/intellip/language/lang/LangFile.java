package com.asdrucorp.intellip.language.lang;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;

/**
 * A resource pack language file, {@code assets/<namespace>/lang/<language>.json}. Every JSON file of a {@code lang/}
 * folder is one language of the same translations.
 *
 * @param folder   the {@code lang/} folder
 * @param language the file name without {@code .json}, e.g. {@code en_us}
 */
public record LangFile(Path folder, String language) {

    /** The language every other one is translated from, like the game's own fallback. */
    public static final String DEFAULT_LANGUAGE = "en_us";

    private static final String EXTENSION = ".json";

    /** The language file {@code file} is, if it is {@code <...>/assets/<namespace>/lang/<language>.json}. */
    public static Optional<LangFile> of(Path file) {
        if (file == null || file.getNameCount() < 4) {
            return Optional.empty();
        }
        String name = file.getFileName().toString();
        Path folder = file.getParent();
        Path assets = folder.getParent().getParent();
        if (!name.toLowerCase(Locale.ROOT).endsWith(EXTENSION) || name.length() == EXTENSION.length()
                || !folder.getFileName().toString().equals("lang") || assets.getFileName() == null
                || !assets.getFileName().toString().equals("assets")) {
            return Optional.empty();
        }
        return Optional.of(new LangFile(folder, name.substring(0, name.length() - EXTENSION.length())));
    }

    /** The file of {@code language} in the same folder (it may not exist). */
    public Path fileOf(String other) {
        return folder.resolve(other + EXTENSION);
    }

    /** This language's file. */
    public Path file() {
        return fileOf(language);
    }

    /** The language a file of a {@code lang/} folder holds, or empty if it is not a JSON file. */
    public static Optional<String> languageOf(Path file) {
        String name = file.getFileName().toString();
        return name.toLowerCase(Locale.ROOT).endsWith(EXTENSION) && name.length() > EXTENSION.length()
                ? Optional.of(name.substring(0, name.length() - EXTENSION.length())) : Optional.empty();
    }
}
