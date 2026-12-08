package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.symbol.SymbolUse;

import java.util.List;
import java.util.Optional;

/**
 * The language port that presenters hand to editor views: what the editor of one file asks (highlighting, problems,
 * completion, links, folds, outline). Implementations are pure, thread-safe function objects: no UI types and no mutable
 * shared state visible to callers. {@link Languages} picks the one for each file and knows the project; the version's
 * registries and layout are {@link GameData}.
 */
public interface LanguageSupport {

    /** Semantic tokens for a single line (no line terminator). Gaps between tokens are plain text. */
    List<SemanticToken> highlightLine(String line);

    /** Problems in the whole document. */
    List<Diagnostic> diagnose(String text);

    /** Completion proposals at {@code caret} (absolute document offset). */
    CompletionResult complete(String text, int caret);

    /** What starts a line comment ({@code #} in functions), or null if the language has none (JSON). */
    default String lineComment() {
        return null;
    }

    /**
     * Whether {@code {} and {@code [} open indented blocks (JSON): Enter after them indents the next line, and Enter after
     * {@code {} also closes the brace. Functions are one command per line, so they do not.
     */
    default boolean indentsBlocks() {
        return false;
    }

    /**
     * {@code text} reformatted (Code → Reformat File), or empty when the language has no formatter or the text cannot
     * be formatted (syntax errors).
     */
    default Optional<String> format(String text) {
        return Optional.empty();
    }

    /**
     * The link at {@code offset} (absolute document offset): a reference to a file of the project's data packs, for
     * example the function in {@code function my_pack:tick}. Empty when there is none or the project has no such file.
     */
    default Optional<DocumentLink> linkAt(String text, int offset) {
        return Optional.empty();
    }

    /**
     * The blocks of {@code text} the editor can fold away (JSON objects and arrays over several lines), outer ones
     * before the blocks inside them. Empty for languages without blocks.
     */
    default List<FoldRegion> folds(String text) {
        return List.of();
    }

    /**
     * Where {@code offset} lies in the document's structure, from the top down ({@code pools[0] › entries[2]}), for the
     * breadcrumb bar. Empty for languages without structure.
     */
    default List<Breadcrumb> breadcrumbs(String text, int offset) {
        return List.of();
    }

    /**
     * The structure of {@code text} for the Structure tool window: JSON members and array items, nested. Empty for
     * languages without structure.
     */
    default List<OutlineNode> outline(String text) {
        return List.of();
    }

    /** A word the user may expand with Tab: where it is in the document and what was written. */
    record Word(int start, int end, String text) {
    }

    /**
     * The word that ends at {@code caret} when a function id is expected there ({@code function this},
     * {@code function /sibling}); empty elsewhere. The Tab shortcuts of the editor start from it.
     */
    default Optional<Word> functionWordAt(String text, int caret) {
        return Optional.empty();
    }

    /**
     * The objectives, tags, storages, storage paths and macro parameters {@code text} names, offsets absolute. Empty for
     * languages other than functions.
     */
    default List<SymbolUse> symbols(String text) {
        return List.of();
    }
}
