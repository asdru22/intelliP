package com.asdrucorp.intellip.language;

import static java.util.Objects.requireNonNull;
import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Loads the bundled fallback grammar for tests (no network, ever). */
public final class FallbackGrammar {

    private FallbackGrammar() {
    }

    public static CommandGrammar grammar() {
        RegistryData registries = RegistryData.fromReport(read("/minecraft/fallback/registries.json"));
        return new CommandTreeLoader(new ArgumentTypeFactory(GameKnowledge.EMPTY.withRegistries(registries)))
                .load(read("/minecraft/fallback/commands.json"), "fallback");
    }

    /** The languages of the fallback grammar with the fallback data pack layout and no vanilla data. */
    public static Languages languages() {
        return new Languages(grammar(), GameKnowledge.EMPTY
                .withResources(new DataResources(layout(), DataPackContents.EMPTY)));
    }

    /** The function support of {@link #languages()}, for a document without a file. */
    public static LanguageSupport languageSupport() {
        return languages().functions();
    }

    public static DataPackLayout layout() {
        return DataPackLayout.fromReport(read("/minecraft/fallback/datapack.json"));
    }

    static JsonObject read(String path) {
        try (InputStream in = FallbackGrammar.class.getResourceAsStream(path)) {
            return JsonParser.parseReader(new InputStreamReader(requireNonNull(in, path), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
