package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.LineAnalysis.InlineValue;
import com.asdrucorp.intellip.language.LineAnalysis.Problem;
import com.asdrucorp.intellip.language.LineAnalysis.Reference;
import com.asdrucorp.intellip.language.argument.ArgumentContext;
import com.asdrucorp.intellip.language.argument.HighlightingArgumentType;
import com.asdrucorp.intellip.language.argument.Readers;
import com.asdrucorp.intellip.language.argument.EntityArgument;
import com.asdrucorp.intellip.language.argument.ResourceArgument;
import com.asdrucorp.intellip.language.argument.SnbtArgument;
import com.asdrucorp.intellip.language.argument.TokenSpanException;
import com.asdrucorp.intellip.language.component.ComponentReferences;
import com.asdrucorp.intellip.language.json.JsonLanguageSupport;
import com.asdrucorp.intellip.language.json.JsonResources;
import com.asdrucorp.intellip.language.json.JsonSchema;
import com.asdrucorp.intellip.language.symbol.SymbolCollector;
import com.asdrucorp.intellip.language.symbol.SymbolUse;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ImmutableStringReader;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Parses one line of a function with the version's Brigadier tree and keeps what it found ({@link LineAnalysis}):
 * semantic tokens, the first problem, warnings, references, symbols and inline values. Lines are trimmed before
 * parsing, like the game does. The analysis depends on the version alone (grammar and schema, never the project), so
 * one analyzer and its cache are shared by every copy of a {@link McFunctionLanguageSupport}.
 */
final class CommandAnalyzer {

    private static final int CACHE_SIZE = 2048;

    private final CommandGrammar grammar;
    private final CommandDispatcher<ParseSource> dispatcher;
    private final DataResources builtIn;
    private final JsonResources json;
    /** The version alone, without a project: what inline values are checked with. */
    private final LanguageContext context;
    /** The function support inline values' JSON support reads click commands with; its project data is not used. */
    private final LanguageSupport home;
    private final Map<String, LineAnalysis> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, LineAnalysis> eldest) {
                    return size() > CACHE_SIZE;
                }
            });

    /** @param context the version's context; its project data is not used */
    CommandAnalyzer(LanguageContext context) {
        this.context = context;
        this.grammar = context.grammar();
        this.dispatcher = grammar.dispatcher();
        this.builtIn = context.builtIn();
        this.json = context.json();
        this.home = new McFunctionLanguageSupport(context, this, null);
    }

    /** The analysis of {@code line}, from the cache when it was seen before. */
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
            return LineAnalysis.EMPTY;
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

    /**
     * What the schema of the kind finds wrong in a value written inline ({@code item modify … {type:"set_cout"}}), as
     * warnings at offsets of {@code line}. Depends on the version's schema only, so it is part of the cached analysis.
     */
    private void inlineWarnings(ResourceArgument argument, String line, int start, int end, List<Problem> warnings) {
        String snbt = line.substring(start, end);
        JsonLanguageSupport inline = JsonLanguageSupport.inline(context, home, argument.resourceKind(),
                argument.parser(), snbt);
        if (inline == null) {
            return;
        }
        for (Diagnostic diagnostic : inline.diagnoseSnbt(snbt)) {
            warnings.add(new Problem(start + diagnostic.start(), start + diagnostic.end(), diagnostic.message()));
        }
    }

    /** The parsed nodes of each command context, with line offsets, for {@link SymbolCollector}. */
    private List<List<SymbolCollector.Node>> symbolSegments(ParseResults<ParseSource> parse, int offset) {
        List<List<SymbolCollector.Node>> segments = new ArrayList<>();
        for (CommandContextBuilder<ParseSource> context = parse.getContext(); context != null; context = context.getChild()) {
            segments.add(symbolNodes(grammar, context.getNodes(), offset, Integer.MAX_VALUE));
        }
        return segments;
    }

    /** The parsed nodes that end at or before {@code before} (relative to the parsed text), with {@code offset} added. */
    static List<SymbolCollector.Node> symbolNodes(CommandGrammar grammar, List<ParsedCommandNode<ParseSource>> nodes,
                                                  int offset, int before) {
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
                    if (argument.getType() instanceof EntityArgument entity) {
                        entity.references(line, start, end).forEach(found -> references.add(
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
    private static Problem findProblem(String command, ParseResults<ParseSource> parse) {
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

    static int firstNonWhitespace(String line) {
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
