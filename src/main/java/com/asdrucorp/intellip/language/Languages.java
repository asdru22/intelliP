package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.json.JsonLanguageSupport;
import com.asdrucorp.intellip.language.json.JsonResources;
import com.asdrucorp.intellip.language.json.JsonSchema;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;

import java.util.Collection;
import java.util.Locale;

/**
 * The languages of one Minecraft version for one open project: picks the {@link LanguageSupport} of each file
 * ({@link #forFile}) and keeps what they all share ({@link LanguageContext}). Immutable: {@code with*} gives a copy that
 * knows more of the project. Every copy shares one {@link CommandAnalyzer}, since line analysis depends on the version
 * alone.
 */
public final class Languages {

    private final LanguageContext context;
    private final CommandAnalyzer analyzer;
    /** The function support for documents without a file, also the one JSON files read click commands with. */
    private final McFunctionLanguageSupport functions;

    public Languages(CommandGrammar grammar) {
        this(grammar, DataResources.EMPTY);
    }

    public Languages(CommandGrammar grammar, DataResources builtIn) {
        this(grammar, builtIn, JsonResources.EMPTY);
    }

    /**
     * @param builtIn the version's own resources (its layout and vanilla data pack)
     * @param json    registries and learned schemas for the version's JSON files
     */
    public Languages(CommandGrammar grammar, DataResources builtIn, JsonResources json) {
        this(LanguageContext.of(grammar, builtIn, json), null);
    }

    /** @param analyzer the analyzer of the languages these are a copy of, or null for a new one */
    private Languages(LanguageContext context, CommandAnalyzer analyzer) {
        this.context = context;
        this.analyzer = analyzer != null ? analyzer : new CommandAnalyzer(context);
        this.functions = new McFunctionLanguageSupport(context, this.analyzer, null);
    }

    /** What these languages know: the version's data and the project's. */
    public LanguageContext context() {
        return context;
    }

    /** The version's name, registries, translation keys and data pack layout. */
    public GameData game() {
        return context;
    }

    /** The project's symbols these languages were given ({@link #withSymbols}); empty when none. */
    public ProjectSymbols projectSymbols() {
        return context.symbols();
    }

    /** These languages, also suggesting and linking the files of the project's data packs. */
    public Languages withDataPackFiles(Collection<String> dataPackFiles) {
        return with(context.withDataPackFiles(dataPackFiles));
    }

    /** These languages, also knowing the files of the project's resource packs. */
    public Languages withResourcePackFiles(Collection<String> assetFiles) {
        return with(context.withResourcePackFiles(assetFiles));
    }

    /**
     * These languages, also knowing the objectives, tags, storages and macro parameters the project's files name: they
     * are completed, and an objective nobody creates is worth a weak warning.
     */
    public Languages withSymbols(ProjectSymbols symbols) {
        return with(context.withSymbols(symbols));
    }

    private Languages with(LanguageContext changed) {
        return changed == context ? this : new Languages(changed, analyzer);
    }

    /** The function support for a document without a file: its {@code $(name)}s belong to no function. */
    public LanguageSupport functions() {
        return functions;
    }

    /**
     * The language support for the file at {@code path}: functions for {@code .mcfunction} (knowing the function's id,
     * the scope of its {@code $(name)}s), JSON for {@code .json} and {@code .mcmeta} (knowing, from the path, whether the
     * file is an advancement, a loot table, a block tag …, with the version's registries and learned {@link JsonSchema}),
     * plain text for anything else.
     *
     * @param path the file's path, absolute or relative, either separator; null for a document without a file (functions)
     */
    public LanguageSupport forFile(String path) {
        if (path == null) {
            return functions;
        }
        String normalized = path.replace('\\', '/');
        String name = normalized.substring(normalized.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        DataPackLayout layout = context.dataPackLayout();
        if (name.endsWith(".mcfunction")) {
            String id = layout.dataPath(normalized).flatMap(layout::locate)
                    .filter(file -> !file.tag() && DataPackLayout.FUNCTION.equals(file.kind().id()))
                    .map(DataPackLayout.ResourceFile::id).orElse(null);
            return id == null ? functions : new McFunctionLanguageSupport(context, analyzer, id);
        }
        if (name.endsWith(".json") || name.endsWith(".mcmeta")) {
            DataPackLayout.ResourceFile file = name.endsWith(".json")
                    ? layout.dataPath(normalized).flatMap(layout::locate).orElse(null) : null;
            return new JsonLanguageSupport(context, functions, path, file);
        }
        return PlainTextLanguageSupport.INSTANCE;
    }
}
