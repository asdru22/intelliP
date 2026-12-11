package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.Readers;
import com.asdrucorp.intellip.language.argument.ResourceArgument;
import com.asdrucorp.intellip.language.json.JsonLanguageSupport;
import com.asdrucorp.intellip.language.json.JsonResources;
import com.asdrucorp.intellip.language.json.Shape;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolCollector;
import com.asdrucorp.intellip.language.symbol.SymbolKind;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.context.SuggestionContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Completion in function files with Brigadier's own algorithm: parse up to the caret, {@code findSuggestionContext}, ask
 * every child of the suggestion parent. The loop is ours only so each item knows which node produced it (its detail,
 * {@code <targets> entity}). Suggestions come from the version's resources plus the project's ({@link ParseSource});
 * values written inline are completed by the schema of their kind's JSON files.
 */
final class CommandCompletion {

    private final CommandGrammar grammar;
    private final CommandDispatcher<ParseSource> dispatcher;
    private final LanguageContext context;
    /** The support inline values' JSON support reads click commands with. */
    private final LanguageSupport home;
    private final JsonResources json;
    private final ProjectSymbols symbols;
    /** The version's resources plus the project's: what completion suggests from. */
    private final ParseSource source;

    CommandCompletion(LanguageContext context, LanguageSupport home) {
        this.context = context;
        this.grammar = context.grammar();
        this.dispatcher = grammar.dispatcher();
        this.home = home;
        this.json = context.json();
        this.symbols = context.symbols();
        this.source = new ParseSource(context.resources(), symbols, this::completeInline, json.translationKeys(),
                context.assets().plus(json.vanillaAssets()));
    }

    /** {@link ParseSource.InlineValues}: a value of {@code kind} in SNBT, completed by the schema of its JSON files. */
    private CompletionResult completeInline(String kind, String parser, String snbt, int caret) {
        JsonLanguageSupport inline = JsonLanguageSupport.inline(context, home, kind, parser, snbt);
        return inline == null ? null : inline.completeSnbt(snbt, caret);
    }

    CompletionResult complete(String text, int caret) {
        int lineStart = text.lastIndexOf('\n', caret - 1) + 1;
        int newline = text.indexOf('\n', caret);
        String line = text.substring(lineStart, newline < 0 ? text.length() : newline);
        int column = caret - lineStart;
        int first = CommandAnalyzer.firstNonWhitespace(line);
        if (first < column && (line.charAt(first) == '#' || line.charAt(first) == '$')) {
            return CompletionResult.empty(caret);
        }
        int commandStart = Math.min(first, column);
        String typed = line.substring(commandStart, column);

        ParseResults<ParseSource> parse = dispatcher.parse(typed, source);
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
        List<SymbolCollector.Node> before = CommandAnalyzer.symbolNodes(grammar,
                parse.getContext().getLastChild().getNodes(), 0, start);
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

    /** The function id argument the caret is in ({@link LanguageSupport#functionWordAt}). */
    Optional<LanguageSupport.Word> functionWordAt(String text, int caret) {
        if (caret < 0 || caret > text.length()) {
            return Optional.empty();
        }
        int lineStart = text.lastIndexOf('\n', caret - 1) + 1;
        String line = text.substring(lineStart, caret);
        int wordStart = Math.max(line.lastIndexOf(' '), line.lastIndexOf('\t')) + 1;
        int first = CommandAnalyzer.firstNonWhitespace(line);
        if (wordStart == 0 || wordStart >= line.length() || line.charAt(first) == '#' || line.charAt(first) == '$') {
            return Optional.empty();
        }
        String typed = line.substring(first, wordStart);
        ParseResults<ParseSource> parse = dispatcher.parse(typed, source);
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
        return Optional.of(new LanguageSupport.Word(lineStart + wordStart, end, text.substring(lineStart + wordStart, end)));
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
        if (completion.kind() == SymbolKind.TIME_MARKER) {
            // the game's own: the keys of vanilla timelines' time_markers, as the schema learned them
            Set<String> names = new TreeSet<>(symbols.names(SymbolKind.TIME_MARKER));
            Shape timeline = json.schema().root(SymbolCollector.TIMELINE);
            Shape markers = timeline == null ? null : timeline.fields().get(SymbolCollector.TIME_MARKERS);
            if (markers != null) {
                names.addAll(markers.fields().keySet());
            }
            return names;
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
}
