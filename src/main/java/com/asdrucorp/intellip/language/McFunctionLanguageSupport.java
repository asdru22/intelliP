package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.LineAnalysis.Problem;
import com.asdrucorp.intellip.language.json.JsonLanguageSupport;
import com.asdrucorp.intellip.language.json.JsonResources;
import com.asdrucorp.intellip.language.json.JsonSchema;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolKey;
import com.asdrucorp.intellip.language.symbol.SymbolKind;
import com.asdrucorp.intellip.language.symbol.SymbolUse;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * {@link LanguageSupport} for {@code .mcfunction} files, backed by a Brigadier tree loaded from the game's
 * {@code commands.json}. A facade over one part per job:
 *
 * <ul>
 *   <li>{@link CommandAnalyzer}: parses each line (cached, shared by every copy) into tokens, the first problem,
 *       warnings, references, symbols and inline values ({@link LineAnalysis}).</li>
 *   <li>{@link CommandCompletion}: Brigadier's suggestions at the caret, plus the project's names.</li>
 *   <li>{@link CommandLinks}: what the word under the mouse links to.</li>
 * </ul>
 *
 * <p>It is also the root of its Minecraft version's languages: {@link #forFile} hands out the JSON support (with the
 * version's registries and learned {@link JsonSchema}) and plain text support for the other files of a project.
 */
public final class McFunctionLanguageSupport implements LanguageSupport {

    private final CommandGrammar grammar;
    /** The version's own resources (its layout and vanilla data pack). */
    private final DataResources builtIn;
    /** The project's data packs alone: links point at their files first, then at vanilla ones ({@link #builtIn}). */
    private final DataPackContents project;
    /** Registries and learned schemas for the version's JSON files. */
    private final JsonResources json;
    /** The project's resource pack files, relative to {@code assets/}: JSON files link to and suggest them. */
    private final DataPackContents assets;
    /** What the project's functions say about objectives, tags, storages and macros: completion and checks use it. */
    private final ProjectSymbols symbols;
    /** The id of the function this support is for ({@link #forFile}), or null: the scope of its {@code $(name)}. */
    private final String ownFunction;
    /** Shared by every {@link #withDataPackFiles} copy: line analysis does not depend on the project. */
    private final CommandAnalyzer analyzer;
    private final CommandCompletion completion;
    private final CommandLinks links;

    public McFunctionLanguageSupport(CommandGrammar grammar) {
        this(grammar, DataResources.EMPTY);
    }

    public McFunctionLanguageSupport(CommandGrammar grammar, DataResources builtIn) {
        this(grammar, builtIn, JsonResources.EMPTY);
    }

    public McFunctionLanguageSupport(CommandGrammar grammar, DataResources builtIn, JsonResources json) {
        this(grammar, builtIn, json, DataPackContents.EMPTY, DataPackContents.EMPTY, ProjectSymbols.EMPTY, null, null);
    }

    /** @param analyzer the analyzer of the support this one is a copy of, or null for a new one */
    private McFunctionLanguageSupport(CommandGrammar grammar, DataResources builtIn, JsonResources json,
                                      DataPackContents project, DataPackContents assets, ProjectSymbols symbols,
                                      String ownFunction, CommandAnalyzer analyzer) {
        this.grammar = grammar;
        this.builtIn = builtIn;
        this.json = json;
        this.project = project;
        this.assets = assets;
        this.symbols = symbols;
        this.ownFunction = ownFunction;
        this.analyzer = analyzer != null ? analyzer : new CommandAnalyzer(grammar, builtIn, json, this);
        DataResources resources = builtIn.plus(project);
        this.completion = new CommandCompletion(grammar, this, json, resources, project, assets, symbols);
        this.links = new CommandLinks(this.analyzer, this, json, builtIn, resources, project, assets, ownFunction);
    }

    @Override
    public McFunctionLanguageSupport withDataPackFiles(Collection<String> dataPackFiles) {
        if (dataPackFiles.isEmpty() && project.isEmpty()) {
            return this;
        }
        return new McFunctionLanguageSupport(grammar, builtIn, json, DataPackContents.of(dataPackFiles), assets, symbols,
                ownFunction, analyzer);
    }

    @Override
    public McFunctionLanguageSupport withResourcePackFiles(Collection<String> assetFiles) {
        if (assetFiles.isEmpty() && assets.isEmpty()) {
            return this;
        }
        return new McFunctionLanguageSupport(grammar, builtIn, json, project, DataPackContents.of(assetFiles), symbols,
                ownFunction, analyzer);
    }

    @Override
    public McFunctionLanguageSupport withSymbols(ProjectSymbols projectSymbols) {
        if (projectSymbols.equals(symbols)) {
            return this;
        }
        return new McFunctionLanguageSupport(grammar, builtIn, json, project, assets, projectSymbols, ownFunction,
                analyzer);
    }

    /** This support for the function {@code id} ({@code my_pack:spawn}), or for no function file when null. */
    private McFunctionLanguageSupport forFunction(String id) {
        if (Objects.equals(id, ownFunction)) {
            return this;
        }
        return new McFunctionLanguageSupport(grammar, builtIn, json, project, assets, symbols, id, analyzer);
    }

    @Override
    public LanguageSupport forFile(String path) {
        if (path == null) {
            return forFunction(null);
        }
        String normalized = path.replace('\\', '/');
        String name = normalized.substring(normalized.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        if (name.endsWith(".mcfunction")) {
            DataPackLayout layout = builtIn.layout();
            return forFunction(layout.dataPath(normalized).flatMap(layout::locate)
                    .filter(file -> !file.tag() && DataPackLayout.FUNCTION.equals(file.kind().id()))
                    .map(DataPackLayout.ResourceFile::id).orElse(null));
        }
        if (name.endsWith(".json") || name.endsWith(".mcmeta")) {
            DataPackLayout layout = builtIn.layout();
            DataPackLayout.ResourceFile file = name.endsWith(".json")
                    ? layout.dataPath(normalized).flatMap(layout::locate).orElse(null) : null;
            return new JsonLanguageSupport(this, path, json, builtIn.plus(project), project, assets, file);
        }
        return new PlainTextLanguageSupport(this, path);
    }

    @Override
    public DataPackLayout dataPackLayout() {
        return builtIn.layout();
    }

    @Override
    public String description() {
        return grammar.description();
    }

    @Override
    public String lineComment() {
        return "#";
    }

    @Override
    public List<SemanticToken> highlightLine(String line) {
        return analyzer.analyze(line).tokens();
    }

    @Override
    public List<Diagnostic> diagnose(String text) {
        List<Diagnostic> diagnostics = new ArrayList<>();
        int lineStart = 0;
        int lineIndex = 0;
        while (lineStart <= text.length()) {
            int newline = text.indexOf('\n', lineStart);
            int lineEnd = newline < 0 ? text.length() : newline;
            String line = text.substring(lineStart, lineEnd);
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            LineAnalysis analysis = analyzer.analyze(line);
            Problem problem = analysis.problem();
            if (problem != null) {
                diagnostics.add(new Diagnostic(lineIndex, lineStart + problem.start(), lineStart + problem.end(),
                        problem.message(), Diagnostic.Severity.ERROR));
            }
            for (Problem warning : analysis.warnings()) {
                diagnostics.add(new Diagnostic(lineIndex, lineStart + warning.start(), lineStart + warning.end(),
                        warning.message(), Diagnostic.Severity.WARNING));
            }
            if (symbols.indexed()) {
                for (SymbolUse use : analysis.symbols()) {
                    SymbolKey key = use.key();
                    if (key.kind() == SymbolKind.OBJECTIVE && !use.definition()
                            && !symbols.isDefined(SymbolKind.OBJECTIVE, key.name())) {
                        diagnostics.add(new Diagnostic(lineIndex, lineStart + use.start(), lineStart + use.end(),
                                "Objective '" + key.name() + "' is never created in this project (scoreboard objectives add)",
                                Diagnostic.Severity.WEAK_WARNING));
                    }
                }
            }
            if (newline < 0) {
                break;
            }
            lineStart = newline + 1;
            lineIndex++;
        }
        return diagnostics;
    }

    @Override
    public List<String> registryEntries(String registry) {
        return json.entries(registry);
    }

    @Override
    public List<String> vanillaTranslationKeys() {
        return json.translationKeys();
    }

    @Override
    public ProjectSymbols projectSymbols() {
        return symbols;
    }

    @Override
    public List<SymbolUse> symbols(String text) {
        List<SymbolUse> found = new ArrayList<>();
        int lineStart = 0;
        while (lineStart <= text.length()) {
            int newline = text.indexOf('\n', lineStart);
            String line = text.substring(lineStart, newline < 0 ? text.length() : newline);
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            for (SymbolUse use : analyzer.analyze(line).symbols()) {
                SymbolUse scoped = CommandLinks.scoped(use, ownFunction);
                if (scoped != null) {
                    found.add(scoped.shift(lineStart));
                }
            }
            if (newline < 0) {
                break;
            }
            lineStart = newline + 1;
        }
        return found;
    }

    @Override
    public Optional<DocumentLink> linkAt(String text, int offset) {
        return links.linkAt(text, offset);
    }

    @Override
    public Optional<Word> functionWordAt(String text, int caret) {
        return completion.functionWordAt(text, caret);
    }

    @Override
    public CompletionResult complete(String text, int caret) {
        return completion.complete(text, caret);
    }
}
