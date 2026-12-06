package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolUse;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * The language port that presenters hand to editor views. Implementations are pure, thread-safe
 * function objects: no UI types and no mutable shared state visible to callers.
 */
public interface LanguageSupport {

    /** Semantic tokens for a single line (no line terminator). Gaps between tokens are plain text. */
    List<SemanticToken> highlightLine(String line);

    /** Problems in the whole document. */
    List<Diagnostic> diagnose(String text);

    /** Completion proposals at {@code caret} (absolute document offset). */
    CompletionResult complete(String text, int caret);

    /** Short human-readable description of the grammar in use, e.g. "Minecraft 1.21.10". */
    String description();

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
     * This language support, also suggesting the resources of the open project's data packs.
     *
     * @param dataPackFiles every file in the project's {@code data/} folders, relative to {@code data/} with {@code /}
     *                      separators ({@code my_pack/function/tick.mcfunction}); replaces the previous project files
     */
    default LanguageSupport withDataPackFiles(Collection<String> dataPackFiles) {
        return this;
    }

    /**
     * This language support, also knowing the files of the open project's resource packs, so references to item models,
     * textures and other assets can be suggested and linked.
     *
     * @param assetFiles every file in the project's {@code assets/} folders, relative to {@code assets/}
     *                   ({@code my_pack/items/wand.json}); replaces the previous ones
     */
    default LanguageSupport withResourcePackFiles(Collection<String> assetFiles) {
        return this;
    }

    /**
     * This language support, also knowing the objectives, tags, storages and macro parameters the project's functions
     * name: they are completed, and an objective nobody creates is worth a weak warning.
     */
    default LanguageSupport withSymbols(ProjectSymbols symbols) {
        return this;
    }

    /**
     * The objectives, tags, storages, storage paths and macro parameters {@code text} names, offsets absolute. Empty for
     * languages other than functions.
     */
    default List<SymbolUse> symbols(String text) {
        return List.of();
    }

    /** The project's symbols this support was given ({@link #withSymbols}); empty when none. */
    default com.asdrucorp.intellip.language.symbol.ProjectSymbols projectSymbols() {
        return com.asdrucorp.intellip.language.symbol.ProjectSymbols.EMPTY;
    }

    /**
     * The language support of the same Minecraft version for the file at {@code path}: functions for
     * {@code .mcfunction}, JSON for {@code .json} and {@code .mcmeta} (knowing, from the path, whether the file is an
     * advancement, a loot table, a block tag …), plain text for anything else. The project files given to
     * {@link #withDataPackFiles} and the symbols of {@link #withSymbols} carry over.
     *
     * @param path the file's path, absolute or relative, either separator; null for a document without a file (functions)
     */
    default LanguageSupport forFile(String path) {
        return this;
    }

    /** Every entry of a registry of this Minecraft version ({@code minecraft:sound_event}), as ids; empty if unknown. */
    default java.util.List<String> registryEntries(String registry) {
        return java.util.List.of();
    }

    /** The game's own translation keys (from the client jar's {@code en_us.json}), sorted; empty without it. */
    default java.util.List<String> vanillaTranslationKeys() {
        return java.util.List.of();
    }

    /** Where data packs of this Minecraft version keep each kind of resource. */
    default DataPackLayout dataPackLayout() {
        return DataPackLayout.DEFAULT;
    }
}
