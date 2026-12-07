package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.symbol.ProjectSymbols;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The Brigadier "source" type. The IDE only parses commands and never executes them, so the source carries no game
 * state; it only gives argument types the {@link DataResources} to suggest from. It also keeps a typed
 * {@code CommandDispatcher<ParseSource>} from being confused with a real game dispatcher.
 *
 * <p>Parsing never depends on the resources (an unknown function is not a syntax error), so highlighting and
 * diagnostics use {@link #INSTANCE}.
 */
public final class ParseSource {

    public static final ParseSource INSTANCE = new ParseSource(DataResources.EMPTY);

    /**
     * Completes a data pack file's value written inline ({@code item modify … {function:…}}) from the schema of its
     * kind: what the game's {@code ResourceOrIdArgument} parsers read.
     */
    public interface InlineValues {

        InlineValues NONE = (_, _, _, _) -> null;

        /**
         * Completion at {@code caret} in {@code snbt}, a value of {@code kind} read by {@code parser}; null when neither
         * has a schema.
         */
        CompletionResult complete(String kind, String parser, String snbt, int caret);
    }

    private final DataResources resources;
    private final ProjectSymbols symbols;
    private final InlineValues inline;
    private final List<String> translations;

    public ParseSource(DataResources resources) {
        this(resources, ProjectSymbols.EMPTY);
    }

    /** @param symbols the project's objectives, tags, storages and macro parameters, completed where they are read */
    public ParseSource(DataResources resources, ProjectSymbols symbols) {
        this(resources, symbols, InlineValues.NONE);
    }

    public ParseSource(DataResources resources, ProjectSymbols symbols, InlineValues inline) {
        this(resources, symbols, inline, List.of());
    }

    /** @param translations the vanilla translation keys, offered next to the project's where a text names one */
    public ParseSource(DataResources resources, ProjectSymbols symbols, InlineValues inline, List<String> translations) {
        this.translations = translations;
        this.resources = resources;
        this.symbols = symbols;
        this.inline = inline;
    }

    public InlineValues inline() {
        return inline;
    }

    public DataResources resources() {
        return resources;
    }

    public ProjectSymbols symbols() {
        return symbols;
    }

    /** Every translation key known: the project's lang files' first, then vanilla's. */
    public List<String> translations() {
        if (symbols.translations().isEmpty()) {
            return translations;
        }
        Set<String> all = new LinkedHashSet<>(symbols.translations());
        all.addAll(translations);
        return List.copyOf(all);
    }
}
