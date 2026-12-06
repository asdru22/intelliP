package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.HighlightingArgumentType;
import com.asdrucorp.intellip.language.argument.Readers;
import com.asdrucorp.intellip.language.argument.ArgumentContext;
import com.asdrucorp.intellip.language.argument.ComponentSection;
import com.asdrucorp.intellip.language.argument.ResourceArgument;
import com.asdrucorp.intellip.language.argument.SnbtArgument;
import com.asdrucorp.intellip.language.component.ComponentReferences;
import com.asdrucorp.intellip.language.argument.TokenSpanException;
import com.asdrucorp.intellip.language.json.JsonLanguageSupport;
import com.asdrucorp.intellip.language.json.JsonSchema;
import com.asdrucorp.intellip.language.json.JsonResources;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolCollector;
import com.asdrucorp.intellip.language.symbol.SymbolKey;
import com.asdrucorp.intellip.language.symbol.SymbolKind;
import com.asdrucorp.intellip.language.symbol.SymbolUse;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ImmutableStringReader;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.context.SuggestionContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * {@link LanguageSupport} for {@code .mcfunction} files, backed by a Brigadier tree loaded from the game's
 * {@code commands.json}. Lines are trimmed before parsing, like the game does.
 *
 * <p>It is also the root of its Minecraft version's languages: {@link #forFile} hands out the JSON support (with the
 * version's registries and learned {@link com.asdrucorp.intellip.language.json.JsonSchema}) and plain text support for
 * the other files of a project.
 */
public final class McFunctionLanguageSupport implements LanguageSupport {

    private static final int CACHE_SIZE = 2048;
    private static final LineAnalysis EMPTY = new LineAnalysis(List.of(), null, List.of(), List.of(), List.of(), List.of());

    private final CommandGrammar grammar;
    private final CommandDispatcher<ParseSource> dispatcher;
    /** The version's own resources (its layout and vanilla data pack). */
    private final DataResources builtIn;
    /** The project's data packs alone: links point at their files first, then at vanilla ones ({@link #builtIn}). */
    private final DataPackContents project;
    /** {@link #builtIn} plus {@link #project}: what completion suggests from. */
    private final ParseSource completionSource;
    /** Registries and learned schemas for the version's JSON files. */
    private final JsonResources json;
    /** The project's resource pack files, relative to {@code assets/}: JSON files link to and suggest them. */
    private final DataPackContents assets;
    /** What the project's functions say about objectives, tags, storages and macros: completion and checks use it. */
    private final ProjectSymbols symbols;
    /** The id of the function this support is for ({@link #forFile}), or null: the scope of its {@code $(name)}. */
    private final String ownFunction;
    /** Shared by every {@link #withDataPackFiles} copy: line analysis does not depend on the resources. */
    private final Map<String, LineAnalysis> cache;

    public McFunctionLanguageSupport(CommandGrammar grammar) {
        this(grammar, DataResources.EMPTY);
    }

    public McFunctionLanguageSupport(CommandGrammar grammar, DataResources builtIn) {
        this(grammar, builtIn, JsonResources.EMPTY);
    }

    public McFunctionLanguageSupport(CommandGrammar grammar, DataResources builtIn, JsonResources json) {
        this(grammar, builtIn, json, DataPackContents.EMPTY, DataPackContents.EMPTY, ProjectSymbols.EMPTY, null,
                Collections.synchronizedMap(
                new LinkedHashMap<>(256, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, LineAnalysis> eldest) {
                        return size() > CACHE_SIZE;
                    }
                }));
    }

    private McFunctionLanguageSupport(CommandGrammar grammar, DataResources builtIn, JsonResources json,
                                      DataPackContents project, DataPackContents assets, ProjectSymbols symbols,
                                      String ownFunction, Map<String, LineAnalysis> cache) {
        this.grammar = grammar;
        this.dispatcher = grammar.dispatcher();
        this.builtIn = builtIn;
        this.json = json;
        this.project = project;
        this.assets = assets;
        this.symbols = symbols;
        this.ownFunction = ownFunction;
        this.completionSource = new ParseSource(builtIn.plus(project), symbols, this::completeInline,
                json.translationKeys());
        this.cache = cache;
    }

    /**
     * What the schema of the kind finds wrong in a value written inline ({@code item modify … {type:"set_cout"}}), as
     * warnings at offsets of {@code line}. Depends on the version's schema only, so it is part of the cached analysis.
     */
    private void inlineWarnings(ResourceArgument argument, String line, int start, int end, List<Problem> warnings) {
        String snbt = line.substring(start, end);
        JsonLanguageSupport inline = JsonLanguageSupport.inline(this, argument.resourceKind(), argument.parser(), json,
                builtIn, DataPackContents.EMPTY, DataPackContents.EMPTY, snbt);
        if (inline == null) {
            return;
        }
        for (Diagnostic diagnostic : inline.diagnoseSnbt(snbt)) {
            warnings.add(new Problem(start + diagnostic.start(), start + diagnostic.end(), diagnostic.message()));
        }
    }

    /** {@link ParseSource.InlineValues}: a value of {@code kind} in SNBT, completed by the schema of its JSON files. */
    private CompletionResult completeInline(String kind, String parser, String snbt, int caret) {
        JsonLanguageSupport inline = JsonLanguageSupport.inline(this, kind, parser, json, completionSource.resources(),
                project, assets, snbt);
        return inline == null ? null : inline.completeSnbt(snbt, caret);
    }

    @Override
    public McFunctionLanguageSupport withDataPackFiles(Collection<String> dataPackFiles) {
        if (dataPackFiles.isEmpty() && project.isEmpty()) {
            return this;
        }
        return new McFunctionLanguageSupport(grammar, builtIn, json, DataPackContents.of(dataPackFiles), assets, symbols,
                ownFunction, cache);
    }

    @Override
    public McFunctionLanguageSupport withResourcePackFiles(Collection<String> assetFiles) {
        if (assetFiles.isEmpty() && assets.isEmpty()) {
            return this;
        }
        return new McFunctionLanguageSupport(grammar, builtIn, json, project, DataPackContents.of(assetFiles), symbols,
                ownFunction, cache);
    }

    @Override
    public McFunctionLanguageSupport withSymbols(ProjectSymbols projectSymbols) {
        if (projectSymbols.equals(symbols)) {
            return this;
        }
        return new McFunctionLanguageSupport(grammar, builtIn, json, project, assets, projectSymbols, ownFunction, cache);
    }

    /** This support for the function {@code id} ({@code my_pack:spawn}), or for no function file when null. */
    private McFunctionLanguageSupport forFunction(String id) {
        if (Objects.equals(id, ownFunction)) {
            return this;
        }
        return new McFunctionLanguageSupport(grammar, builtIn, json, project, assets, symbols, id, cache);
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
            return new JsonLanguageSupport(this, path, json, completionSource.resources(), project, assets, file);
        }
        return new PlainTextLanguageSupport(this, path);
    }

    @Override
    public DataPackLayout dataPackLayout() {
        return builtIn.layout();
    }

    /**
     * Tokens, the first problem, the resource references, the warnings of one line (what the game accepts but ignores) and
     * the objectives, tags, storages and macro parameters it names. Offsets are line-relative.
     */
    record LineAnalysis(List<SemanticToken> tokens, Problem problem, List<Reference> references,
                        List<Problem> warnings, List<SymbolUse> symbols, List<InlineValue> inline) {
    }

    /** A data pack file's value written inline ({@code {type:…}}): what links inside it resolve through. */
    record InlineValue(int start, int end, String kind, String parser) {
    }

    /** A parsed argument that names a data pack resource of {@code kind}: the id, with its {@code #} if a tag. */
    record Reference(int start, int end, String kind, String value) {
        Reference(int start, int end, String kind) {
            this(start, end, kind, null);
        }
    }

    record Problem(int start, int end, String message) {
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
        return analyze(line).tokens();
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
            LineAnalysis analysis = analyze(line);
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

    LineAnalysis analyze(String line) {
        LineAnalysis cached = cache.get(line);
        if (cached == null) {
            cached = compute(line);
            cache.put(line, cached);
        }
        return cached;
    }

    private LineAnalysis compute(String line) {
        int first = firstNonWhitespace(line);
        if (first == line.length()) {
            return EMPTY;
        }
        int last = lastNonWhitespace(line) + 1;
        TokenCollector tokens = new TokenCollector();
        char c = line.charAt(first);
        if (c == '#') {
            tokens.token(first, line.length(), TokenKind.COMMENT);
            return new LineAnalysis(tokens.build(), null, List.of(), List.of(), List.of(), List.of());
        }
        if (c == '$') {
            FallbackLexer.lexMacroLine(line, first, last, tokens);
            return new LineAnalysis(tokens.build(), null, List.of(), List.of(), SymbolCollector.macroParameters(line),
                    List.of());
        }

        Problem slashProblem = null;
        int commandStart = first;
        if (c == '/') {
            tokens.token(first, first + 1, TokenKind.ERROR);
            slashProblem = new Problem(first, first + 1, "Commands in functions must not start with '/'");
            commandStart = first + 1;
        }

        String command = line.substring(commandStart, last);
        ParseResults<ParseSource> parse = dispatcher.parse(command, ParseSource.INSTANCE);
        List<Reference> references = new ArrayList<>();
        List<Problem> warnings = new ArrayList<>();
        List<InlineValue> inlineValues = new ArrayList<>();
        int covered = highlightParse(line, commandStart, parse, tokens, references, warnings, inlineValues);
        if (covered < last) {
            FallbackLexer.lex(line, covered, last, tokens);
        }

        Problem problem = slashProblem;
        if (problem == null) {
            Problem relative = findProblem(command, parse);
            if (relative != null) {
                problem = new Problem(commandStart + relative.start(), commandStart + relative.end(), relative.message());
            }
        }
        List<SymbolUse> named = new ArrayList<>(SymbolCollector.collect(line, symbolSegments(parse, commandStart)));
        List<Reference> linked = new ArrayList<>();
        for (Reference reference : references) {
            if (!ComponentReferences.COMMAND.equals(reference.kind())) {
                linked.add(reference);
                continue;
            }
            // a command a text component runs on click: what it names, read with the grammar like any line
            String nested = reference.value();
            int offset = reference.start();
            if (nested.startsWith("/")) {
                nested = nested.substring(1);
                offset++;
            }
            if (nested.isBlank() || nested.length() >= line.length()) {
                continue;
            }
            LineAnalysis inner = analyze(nested);
            int shift = offset;
            inner.references().forEach(found -> linked.add(
                    new Reference(found.start() + shift, found.end() + shift, found.kind(), found.value())));
            inner.symbols().forEach(use -> named.add(use.shift(shift)));
        }
        return new LineAnalysis(tokens.build(), problem, List.copyOf(linked), List.copyOf(warnings), List.copyOf(named),
                List.copyOf(inlineValues));
    }

    /** The parsed nodes of each command context, with line offsets, for {@link SymbolCollector}. */
    private List<List<SymbolCollector.Node>> symbolSegments(ParseResults<ParseSource> parse, int offset) {
        List<List<SymbolCollector.Node>> segments = new ArrayList<>();
        for (CommandContextBuilder<ParseSource> context = parse.getContext(); context != null; context = context.getChild()) {
            segments.add(symbolNodes(context.getNodes(), offset, Integer.MAX_VALUE));
        }
        return segments;
    }

    /** The parsed nodes that end at or before {@code before} (relative to the parsed text), with {@code offset} added. */
    private List<SymbolCollector.Node> symbolNodes(List<ParsedCommandNode<ParseSource>> nodes, int offset, int before) {
        List<SymbolCollector.Node> found = new ArrayList<>();
        for (ParsedCommandNode<ParseSource> parsed : nodes) {
            if (parsed.getRange().getEnd() > before) {
                continue;
            }
            int start = offset + parsed.getRange().getStart();
            int end = offset + parsed.getRange().getEnd();
            switch (parsed.getNode()) {
                case LiteralCommandNode<ParseSource> literal ->
                        found.add(SymbolCollector.Node.literal(literal.getLiteral(), start, end));
                case ArgumentCommandNode<ParseSource, ?> argument -> found.add(SymbolCollector.Node.argument(
                        argument.getName(), grammar.parserId(argument.getType()), argument.getType(), start, end));
                default -> {
                }
            }
        }
        return found;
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
            for (SymbolUse use : analyze(line).symbols()) {
                SymbolUse scoped = scoped(use);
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

    /** A macro parameter of a {@code $} line belongs to this function; without one it is dropped. */
    private SymbolUse scoped(SymbolUse use) {
        if (use.key().kind() != SymbolKind.MACRO || !use.key().scope().isEmpty()) {
            return use;
        }
        return ownFunction == null ? null : use.withScope(ownFunction);
    }

    /** Emits tokens for every parsed node; returns the line offset where parsed text ends. */
    private int highlightParse(String line, int offset, ParseResults<ParseSource> parse, TokenSink sink,
                               List<Reference> references, List<Problem> warnings, List<InlineValue> inlineValues) {
        int covered = offset;
        CommandContextBuilder<ParseSource> context = parse.getContext();
        while (context != null) {
            List<ParsedCommandNode<ParseSource>> nodes = context.getNodes();
            for (int i = 0; i < nodes.size(); i++) {
                ParsedCommandNode<ParseSource> parsed = nodes.get(i);
                int start = offset + parsed.getRange().getStart();
                int end = offset + parsed.getRange().getEnd();
                CommandNode<ParseSource> node = parsed.getNode();
                if (node instanceof LiteralCommandNode<ParseSource>) {
                    boolean rootLiteral = i == 0 && context.getRootNode() == dispatcher.getRoot();
                    sink.token(start, end, rootLiteral ? TokenKind.COMMAND : TokenKind.LITERAL);
                } else if (node instanceof ArgumentCommandNode<ParseSource, ?> argument) {
                    highlightArgument(argument.getType(), line, start, end, sink);
                    if (argument.getType() instanceof SnbtArgument snbt) {
                        ArgumentContext before = ArgumentContext.of(parse.getContext(), line.substring(offset),
                                parsed.getRange().getStart());
                        snbt.warnings(line, start, end, before).forEach(warning -> warnings.add(
                                new Problem(warning.start(), warning.end(), warning.message())));
                        snbt.references(line, start, end, before).forEach(found -> references.add(
                                new Reference(found.start(), found.end(), found.kind(), found.value())));
                    }
                    if (argument.getType() instanceof ResourceArgument item) {
                        item.warnings(line, start, end).forEach(warning -> warnings.add(
                                new Problem(warning.start(), warning.end(), warning.message())));
                        if (item.isInlineValue(line, start, end)) {
                            inlineWarnings(item, line, start, end, warnings);
                            inlineValues.add(new InlineValue(start, end, item.resourceKind(), item.parser()));
                        }
                        int[] section = item.componentSection(line, start, end);
                        if (section != null) {
                            inlineValues.add(new InlineValue(section[0], section[1], JsonSchema.ITEM_COMPONENTS,
                                    item.componentPredicate() ? "|" : null));
                        }
                        item.references(line, start, end).forEach(found -> references.add(
                                new Reference(found.start(), found.end(), found.kind(), found.value())));
                    }
                    if (argument.getType() instanceof ResourceArgument resource && resource.resourceKind() != null) {
                        int idEnd = start;
                        while (idEnd < end && line.charAt(idEnd) != '[' && line.charAt(idEnd) != '{') {
                            idEnd++;
                        }
                        if (idEnd > start && line.charAt(start) != '*') {
                            references.add(new Reference(start, idEnd, resource.resourceKind()));
                        }
                    }
                }
                covered = Math.max(covered, end);
            }
            context = context.getChild();
        }
        return covered;
    }

    private static void highlightArgument(ArgumentType<?> type, String line, int start, int end, TokenSink sink) {
        switch (type) {
            case HighlightingArgumentType highlighting -> highlighting.highlight(line, start, end, sink);
            case BoolArgumentType _ -> sink.token(start, end, TokenKind.BOOLEAN);
            case StringArgumentType string ->
                    sink.token(start, end, string.getType() == StringArgumentType.StringType.SINGLE_WORD
                            ? TokenKind.IDENTIFIER : TokenKind.STRING);
            case null, default ->
                // brigadier:integer / long / float / double
                    sink.token(start, end, TokenKind.NUMBER);
        }
    }

    /** The first problem in a trimmed command, with offsets relative to the command; null when valid. */
    private Problem findProblem(String command, ParseResults<ParseSource> parse) {
        ImmutableStringReader reader = parse.getReader();
        if (reader.canRead()) {
            if (!parse.getExceptions().isEmpty()) {
                CommandSyntaxException best = parse.getExceptions().values().stream()
                        .max(Comparator.comparingInt(CommandSyntaxException::getCursor))
                        .orElseThrow();
                int position = best.getCursor() < 0 ? reader.getCursor() : best.getCursor();
                if (best instanceof TokenSpanException span && span.end() > position) {
                    return new Problem(position, Math.min(span.end(), command.length()), best.getRawMessage().getString());
                }
                return problemAt(command, position, best.getRawMessage().getString());
            }
            if (parse.getContext().getRange().isEmpty()) {
                int end = Readers.findTokenEnd(command, 0, command.length());
                return new Problem(0, end, "Unknown command '" + command.substring(0, end) + "'");
            }
            return problemAt(command, reader.getCursor(), "Incorrect argument for command");
        }

        CommandContextBuilder<ParseSource> last = parse.getContext().getLastChild();
        if (last.getCommand() == null) {
            int start = command.lastIndexOf(' ') + 1;
            return new Problem(start, command.length(), "Incomplete command" + describeExpected(lastNode(last)));
        }
        return null;
    }

    private static CommandNode<ParseSource> lastNode(CommandContextBuilder<ParseSource> context) {
        List<ParsedCommandNode<ParseSource>> nodes = context.getNodes();
        CommandNode<ParseSource> node = nodes.isEmpty() ? context.getRootNode() : nodes.getLast().getNode();
        return node.getChildren().isEmpty() && node.getRedirect() != null ? node.getRedirect() : node;
    }

    private static String describeExpected(CommandNode<ParseSource> node) {
        Collection<CommandNode<ParseSource>> children = node.getChildren();
        if (children.isEmpty()) {
            return "";
        }
        String names = children.stream().limit(6).map(CommandNode::getUsageText).collect(Collectors.joining(", "));
        return (children.size() == 1 ? ", expected " : ", expected one of: ") + names + (children.size() > 6 ? ", …" : "");
    }

    /** A problem covering the token at {@code position}; at the end of the line it covers the last character. */
    private static Problem problemAt(String command, int position, String message) {
        int start = Math.clamp(position, 0, command.length());
        int end = Readers.findTokenEnd(command, start, command.length());
        if (end == start) {
            start = Math.max(0, start - 1);
            end = command.length();
        }
        return new Problem(start, end, message);
    }

    @Override
    public Optional<DocumentLink> linkAt(String text, int offset) {
        if (offset < 0 || offset > text.length()) {
            return Optional.empty();
        }
        int lineStart = text.lastIndexOf('\n', offset - 1) + 1;
        int newline = text.indexOf('\n', offset);
        String line = text.substring(lineStart, newline < 0 ? text.length() : newline);
        if (line.endsWith("\r")) {
            line = line.substring(0, line.length() - 1);
        }
        int column = offset - lineStart;
        for (InlineValue value : analyze(line).inline()) {
            if (value.start() <= column && column < value.end()) {
                String snbt = line.substring(value.start(), value.end());
                int at = column - value.start();
                ComponentSection section = null;
                if (JsonSchema.ITEM_COMPONENTS.equals(value.kind())) {
                    // an item's [name=value, …], read as one compound
                    section = ComponentSection.of(snbt, value.parser() != null);
                    snbt = section.text();
                    at = section.toText(at);
                }
                JsonLanguageSupport inline = JsonLanguageSupport.inline(this, value.kind(),
                        section == null ? value.parser() : null, json, completionSource.resources(), project, assets, snbt);
                int shift = lineStart + value.start();
                int[] back = section == null ? null : section.back();
                Optional<DocumentLink> found = inline == null ? Optional.empty()
                        : inline.linkAtSnbt(snbt, at).map(link -> new DocumentLink(
                        (back == null ? link.start() : back[link.start()]) + shift,
                        (back == null ? link.end() : link.end() > link.start() ? back[link.end() - 1] + 1
                                : back[link.start()]) + shift,
                        link.target(), link.path(), link.root(), link.exists()));
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        for (Reference reference : analyze(line).references()) {
            if (reference.start() <= column && column < reference.end()) {
                String written = reference.value() != null ? reference.value()
                        : line.substring(reference.start(), reference.end());
                int start = lineStart + reference.start();
                int end = lineStart + reference.end();
                Optional<String> path = builtIn.layout().path(written, reference.kind());
                // the project's file, else the vanilla one (opened read-only from the game's jar)
                if (path.isPresent() && (project.contains(path.get()) || builtIn.contents().contains(path.get()))) {
                    return Optional.of(new DocumentLink(start, end, written, path.get()));
                }
                boolean creatable = path.isPresent() && DataPackLayout.FUNCTION.equals(reference.kind())
                        && !written.startsWith("#") && written.indexOf(':') > 0 && !written.startsWith("minecraft:");
                return creatable ? Optional.of(new DocumentLink(start, end, written, path.get(),
                        DocumentLink.Root.DATA, false)) : Optional.empty();
            }
        }
        for (SymbolUse use : analyze(line).symbols()) {
            SymbolUse scoped = scoped(use);
            if (scoped != null && scoped.key().kind() != SymbolKind.STORAGE_PATH
                    && use.start() <= column && column < use.end()) {
                return Optional.of(DocumentLink.symbol(lineStart + use.start(), lineStart + use.end(), scoped.key(),
                        scoped.definition()));
            }
        }
        Optional<DocumentLink> translation = translationLinkAt(line, column, lineStart);
        return translation.isPresent() ? translation : assetLinkAt(line, column, lineStart);
    }

    /**
     * {@code key:"ns:id"} (SNBT) or {@code "key": "ns:id"} (JSON) where the key names a folder of the project's resource
     * packs and the file exists ({@code font}, {@code texture} …): found lexically, like translation keys.
     */
    private static final Pattern KEYED_ID = Pattern.compile(
            "(?<![\\w.])([\"']?)([a-z_]+)\\1\\s*:\\s*(?:\"([a-z0-9_.-]+:[a-z0-9_./-]+)\"|'([a-z0-9_.-]+:[a-z0-9_./-]+)')");

    private Optional<DocumentLink> assetLinkAt(String line, int column, int lineStart) {
        if (assets.isEmpty() && json.vanillaAssets().isEmpty()) {
            return Optional.empty();
        }
        Matcher matcher = KEYED_ID.matcher(line);
        while (matcher.find()) {
            int group = matcher.group(3) != null ? 3 : 4;
            int start = matcher.start(group) - 1;
            int end = matcher.end(group) + 1;
            if (start <= column && column < end) {
                String value = matcher.group(group);
                Optional<String> own = com.asdrucorp.intellip.language.json.AssetNames.file(assets, matcher.group(2), value);
                return (own.isPresent() ? own
                        : com.asdrucorp.intellip.language.json.AssetNames.file(json.vanillaAssets(), matcher.group(2), value))
                        .map(path -> new DocumentLink(lineStart + start, lineStart + end, value, path,
                                DocumentLink.Root.ASSETS));
            }
        }
        return Optional.empty();
    }

    /**
     * {@code translate:"key"} (SNBT) or {@code "translate": "key"} (JSON) in a text component, e.g. in {@code tellraw} or an
     * item's {@code item_name}. Found lexically: text components nest inside many argument types.
     */
    private static final Pattern TRANSLATE = Pattern.compile(
            "(?<![\\w.])([\"']?)translate\\1\\s*:\\s*(?:\"((?:\\\\.|[^\"\\\\])*)\"|'((?:\\\\.|[^'\\\\])*)')");

    private static Optional<DocumentLink> translationLinkAt(String line, int column, int lineStart) {
        Matcher matcher = TRANSLATE.matcher(line);
        while (matcher.find()) {
            int group = matcher.group(2) != null ? 2 : 3;
            int start = matcher.start(group) - 1;
            int end = matcher.end(group) + 1;
            String key = matcher.group(group);
            if (start <= column && column < end && !key.isBlank()) {
                return Optional.of(DocumentLink.translation(lineStart + start, lineStart + end, key));
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<Word> functionWordAt(String text, int caret) {
        if (caret < 0 || caret > text.length()) {
            return Optional.empty();
        }
        int lineStart = text.lastIndexOf('\n', caret - 1) + 1;
        String line = text.substring(lineStart, caret);
        int wordStart = Math.max(line.lastIndexOf(' '), line.lastIndexOf('\t')) + 1;
        int first = firstNonWhitespace(line);
        if (wordStart == 0 || wordStart >= line.length() || line.charAt(first) == '#' || line.charAt(first) == '$') {
            return Optional.empty();
        }
        String typed = line.substring(first, wordStart);
        ParseResults<ParseSource> parse = dispatcher.parse(typed, completionSource);
        CommandNode<ParseSource> parent;
        try {
            parent = parse.getContext().findSuggestionContext(typed.length()).parent;
        } catch (IllegalStateException e) {
            return Optional.empty();
        }
        if (parent.getChildren().isEmpty() && parent.getRedirect() != null) {
            parent = parent.getRedirect();
        }
        boolean function = parent.getChildren().stream().anyMatch(child -> child instanceof ArgumentCommandNode<ParseSource, ?> argument
                && argument.getType() instanceof ResourceArgument resource
                && DataPackLayout.FUNCTION.equals(resource.resourceKind()));
        if (!function) {
            return Optional.empty();
        }
        // The word is the whole token, whatever part of it the caret is in.
        int end = caret;
        while (end < text.length() && !Character.isWhitespace(text.charAt(end))) {
            end++;
        }
        return Optional.of(new Word(lineStart + wordStart, end, text.substring(lineStart + wordStart, end)));
    }

    @Override
    public CompletionResult complete(String text, int caret) {
        int lineStart = text.lastIndexOf('\n', caret - 1) + 1;
        int newline = text.indexOf('\n', caret);
        String line = text.substring(lineStart, newline < 0 ? text.length() : newline);
        int column = caret - lineStart;
        int first = firstNonWhitespace(line);
        if (first < column && (line.charAt(first) == '#' || line.charAt(first) == '$')) {
            return CompletionResult.empty(caret);
        }
        int commandStart = Math.min(first, column);
        String typed = line.substring(commandStart, column);

        ParseResults<ParseSource> parse = dispatcher.parse(typed, completionSource);
        SuggestionContext<ParseSource> suggestionContext;
        try {
            suggestionContext = parse.getContext().findSuggestionContext(typed.length());
        } catch (IllegalStateException e) {
            return CompletionResult.empty(caret);
        }
        CommandNode<ParseSource> parent = suggestionContext.parent;
        if (parent.getChildren().isEmpty() && parent.getRedirect() != null) {
            parent = parent.getRedirect();
        }
        int start = Math.min(suggestionContext.startPos, typed.length());
        CommandContext<ParseSource> context = parse.getContext().build(typed);
        String typedLower = typed.toLowerCase(Locale.ROOT);

        List<Suggestion> suggestions = new ArrayList<>();
        Map<Suggestion, CommandNode<ParseSource>> producers = new LinkedHashMap<>();
        List<SymbolCollector.Node> before = symbolNodes(parse.getContext().getLastChild().getNodes(), 0, start);
        for (CommandNode<ParseSource> child : parent.getChildren()) {
            List<Suggestions> results = new ArrayList<>();
            try {
                results.add(child.listSuggestions(context, new SuggestionsBuilder(typed, typedLower, start)).join());
                Collection<String> names = symbolNames(before, child);
                if (!names.isEmpty()) {
                    results.add(Readers.suggest(names, new SuggestionsBuilder(typed, typedLower, start)).join());
                }
            } catch (CommandSyntaxException | RuntimeException e) {
                continue;
            }
            for (Suggestions result : results) {
                for (Suggestion suggestion : result.getList()) {
                    suggestions.add(suggestion);
                    producers.putIfAbsent(suggestion, child);
                }
            }
        }
        if (suggestions.isEmpty()) {
            return CompletionResult.empty(caret);
        }

        int replaceStart = suggestions.stream().mapToInt(s -> s.getRange().getStart()).min().orElse(start);
        StringRange fullRange = new StringRange(replaceStart, typed.length());
        Map<String, CompletionItem> items = new LinkedHashMap<>();
        boolean rootLevel = parent == dispatcher.getRoot();
        for (Suggestion suggestion : suggestions) {
            CommandNode<ParseSource> producer = producers.get(suggestion);
            String insert = suggestion.expand(typed, fullRange).getText();
            CompletionItem item = toItem(suggestion.getText(), insert, producer, rootLevel);
            if (suggestion.getTooltip() != null && producer instanceof ArgumentCommandNode<ParseSource, ?>) {
                item = new CompletionItem(item.label(), item.insertText(), suggestion.getTooltip().getString(), item.kind());
            }
            items.putIfAbsent(insert, item);
        }
        List<CompletionItem> sorted = new ArrayList<>(items.values());
        sorted.sort(Comparator.comparing(CompletionItem::label, String.CASE_INSENSITIVE_ORDER));
        return new CompletionResult(lineStart + commandStart + replaceStart, List.copyOf(sorted));
    }

    /** The project's names {@code child} reads: objectives, tags or storages, from what the functions mention. */
    private Collection<String> symbolNames(List<SymbolCollector.Node> before, CommandNode<ParseSource> child) {
        if (!(child instanceof ArgumentCommandNode<ParseSource, ?> argument)) {
            return List.of();
        }
        SymbolCollector.Completion completion = SymbolCollector.completes(before, argument.getName(),
                grammar.parserId(argument.getType()));
        if (completion == null) {
            return List.of();
        }
        if (completion.undefinedOnly()) {
            return symbols.names(completion.kind()).stream()
                    .filter(name -> !symbols.isDefined(completion.kind(), name)).toList();
        }
        return symbols.names(completion.kind());
    }

    private CompletionItem toItem(String label, String insert, CommandNode<ParseSource> producer, boolean rootLevel) {
        if (producer instanceof ArgumentCommandNode<ParseSource, ?> argument) {
            String parser = grammar.parserId(argument.getType()).replaceFirst("^(minecraft|brigadier):", "");
            return new CompletionItem(label, insert, "<" + argument.getName() + "> " + parser, CompletionItem.Kind.VALUE);
        }
        return rootLevel
                ? new CompletionItem(label, insert, "command", CompletionItem.Kind.COMMAND)
                : new CompletionItem(label, insert, "literal", CompletionItem.Kind.LITERAL);
    }

    private static int firstNonWhitespace(String line) {
        int i = 0;
        while (i < line.length() && Character.isWhitespace(line.charAt(i))) {
            i++;
        }
        return i;
    }

    private static int lastNonWhitespace(String line) {
        int i = line.length() - 1;
        while (i >= 0 && Character.isWhitespace(line.charAt(i))) {
            i--;
        }
        return i;
    }
}
