package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.LineAnalysis.Problem;
import com.asdrucorp.intellip.language.LineAnalysis.Reference;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolKey;
import com.asdrucorp.intellip.language.symbol.SymbolKind;
import com.asdrucorp.intellip.language.symbol.SymbolUse;

import java.util.ArrayList;
import java.util.List;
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
 * <p>{@link Languages} makes them, one per function file.
 */
public final class McFunctionLanguageSupport implements LanguageSupport {

    private final LanguageContext context;
    /** The id of the function this support is for ({@link Languages#forFile}), or null: the scope of its {@code $(name)}. */
    private final String ownFunction;
    /** Shared by every copy: line analysis does not depend on the project. */
    private final CommandAnalyzer analyzer;
    private final CommandCompletion completion;
    private final CommandLinks links;

    /** Made by {@link Languages}, which shares {@code analyzer} between all its supports. */
    McFunctionLanguageSupport(LanguageContext context, CommandAnalyzer analyzer, String ownFunction) {
        this.context = context;
        this.ownFunction = ownFunction;
        this.analyzer = analyzer;
        this.completion = new CommandCompletion(context, this);
        this.links = new CommandLinks(analyzer, context, this, ownFunction);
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
            if (!line.stripLeading().startsWith("$")) {
                // the game refuses to load a function that calls one nobody wrote
                for (Reference reference : analysis.references()) {
                    String written = reference.value() != null ? reference.value()
                            : line.substring(reference.start(), reference.end());
                    if (DataPackLayout.FUNCTION.equals(reference.kind())
                            && context.isMissingDataFile(written, reference.kind())) {
                        diagnostics.add(new Diagnostic(lineIndex, lineStart + reference.start(),
                                lineStart + reference.end(), (written.startsWith("#") ? "Unknown function tag '"
                                : "Unknown function '") + written + "'", Diagnostic.Severity.ERROR));
                    }
                }
            }
            ProjectSymbols symbols = context.symbols();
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
