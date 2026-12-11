package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.LineAnalysis.InlineValue;
import com.asdrucorp.intellip.language.LineAnalysis.Reference;
import com.asdrucorp.intellip.language.argument.ComponentSection;
import com.asdrucorp.intellip.language.json.AssetKinds;
import com.asdrucorp.intellip.language.json.AssetNames;
import com.asdrucorp.intellip.language.json.JsonLanguageSupport;
import com.asdrucorp.intellip.language.json.JsonResources;
import com.asdrucorp.intellip.language.json.JsonSchema;
import com.asdrucorp.intellip.language.symbol.SymbolKind;
import com.asdrucorp.intellip.language.symbol.SymbolUse;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The link at an offset of a function file, tried in this order: ids inside values written inline (like a JSON file's
 * at the same position), resource arguments (the project's file, else the vanilla one; a missing function of the
 * project's own namespace can be created), objectives, tags, storages and macro parameters, translation keys and
 * resource pack files named in text components (found lexically).
 */
final class CommandLinks {

    /**
     * {@code key:"ns:id"} (SNBT) or {@code "key": "ns:id"} (JSON) where the key names a folder of the project's resource
     * packs and the file exists ({@code font}, {@code texture} …): found lexically, like translation keys.
     */
    private static final Pattern KEYED_ID = Pattern.compile(
            "(?<![\\w.])([\"']?)([a-z_]+)\\1\\s*:\\s*(?:\"([a-z0-9_.-]+:[a-z0-9_./-]+)\"|'([a-z0-9_.-]+:[a-z0-9_./-]+)')");

    /**
     * {@code translate:"key"} (SNBT) or {@code "translate": "key"} (JSON) in a text component, e.g. in {@code tellraw} or an
     * item's {@code item_name}. Found lexically: text components nest inside many argument types.
     */
    private static final Pattern TRANSLATE = Pattern.compile(
            "(?<![\\w.])([\"']?)translate\\1\\s*:\\s*(?:\"((?:\\\\.|[^\"\\\\])*)\"|'((?:\\\\.|[^'\\\\])*)')");

    private final CommandAnalyzer analyzer;
    private final LanguageContext context;
    /** The support inline values' JSON support reads click commands with. */
    private final LanguageSupport home;
    private final JsonResources json;
    private final DataResources builtIn;
    private final DataResources resources;
    private final DataPackContents project;
    private final DataPackContents assets;
    private final String ownFunction;

    /**
     * @param context     links point at the project's files first ({@link LanguageContext#project}), then at vanilla
     *                    ones ({@link LanguageContext#builtIn})
     * @param ownFunction the id of the open function, or null: the scope of its {@code $(name)}
     */
    CommandLinks(CommandAnalyzer analyzer, LanguageContext context, LanguageSupport home, String ownFunction) {
        this.analyzer = analyzer;
        this.context = context;
        this.home = home;
        this.json = context.json();
        this.builtIn = context.builtIn();
        this.resources = context.resources();
        this.project = context.project();
        this.assets = context.assets();
        this.ownFunction = ownFunction;
    }

    /** A macro parameter of a {@code $} line belongs to {@code function}; without one it is dropped (null). */
    static SymbolUse scoped(SymbolUse use, String function) {
        if (use.key().kind() != SymbolKind.MACRO || !use.key().scope().isEmpty()) {
            return use;
        }
        return function == null ? null : use.withScope(function);
    }

    Optional<DocumentLink> linkAt(String text, int offset) {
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
        LineAnalysis analysis = analyzer.analyze(line);
        for (InlineValue value : analysis.inline()) {
            if (value.start() <= column && column < value.end()) {
                Optional<DocumentLink> found = inlineLinkAt(line, value, column, lineStart);
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        for (Reference reference : analysis.references()) {
            if (reference.start() <= column && column < reference.end()) {
                return referenceLink(line, reference, lineStart);
            }
        }
        for (SymbolUse use : analysis.symbols()) {
            SymbolUse scoped = scoped(use, ownFunction);
            if (scoped != null && scoped.key().kind() != SymbolKind.STORAGE_PATH
                    && use.start() <= column && column < use.end()) {
                return Optional.of(DocumentLink.symbol(lineStart + use.start(), lineStart + use.end(), scoped.key(),
                        scoped.definition()));
            }
        }
        Optional<DocumentLink> translation = translationLinkAt(line, column, lineStart);
        return translation.isPresent() ? translation : assetLinkAt(line, column, lineStart);
    }

    /** The link inside a value written inline, by the schema of its kind; an item's components read as one compound. */
    private Optional<DocumentLink> inlineLinkAt(String line, InlineValue value, int column, int lineStart) {
        String snbt = line.substring(value.start(), value.end());
        int at = column - value.start();
        ComponentSection section = null;
        if (JsonSchema.ITEM_COMPONENTS.equals(value.kind())) {
            // an item's [name=value, …], read as one compound
            section = ComponentSection.of(snbt, value.parser() != null);
            snbt = section.text();
            at = section.toText(at);
        }
        JsonLanguageSupport inline = JsonLanguageSupport.inline(context, home, value.kind(),
                section == null ? value.parser() : null, snbt);
        if (inline == null) {
            return Optional.empty();
        }
        int shift = lineStart + value.start();
        int[] back = section == null ? null : section.back();
        return inline.linkAtSnbt(snbt, at).map(link -> new DocumentLink(
                (back == null ? link.start() : back[link.start()]) + shift,
                (back == null ? link.end() : link.end() > link.start() ? back[link.end() - 1] + 1
                        : back[link.start()]) + shift,
                link.target(), link.path(), link.root(), link.exists()));
    }

    /** The project's file, else the vanilla one (opened read-only from the game's jar), else a function to create. */
    private Optional<DocumentLink> referenceLink(String line, Reference reference, int lineStart) {
        String written = reference.value() != null ? reference.value()
                : line.substring(reference.start(), reference.end());
        int start = lineStart + reference.start();
        int end = lineStart + reference.end();
        String assetFolder = AssetKinds.folder(reference.kind());
        if (assetFolder != null) {
            // a resource pack file: the project's, else the client jar's
            String id = RegistryData.normalize(written);
            Optional<String> own = assets.file(assetFolder, id);
            return (own.isPresent() ? own : json.vanillaAssets().file(assetFolder, id))
                    .map(file -> new DocumentLink(start, end, written, file, DocumentLink.Root.ASSETS));
        }
        Optional<String> path = builtIn.layout().path(written, reference.kind());
        if (path.isPresent() && (project.contains(path.get()) || builtIn.contents().contains(path.get()))) {
            return Optional.of(new DocumentLink(start, end, written, path.get()));
        }
        boolean creatable = path.isPresent() && DataPackLayout.FUNCTION.equals(reference.kind())
                && !written.startsWith("#") && written.indexOf(':') > 0 && !written.startsWith("minecraft:");
        return creatable ? Optional.of(new DocumentLink(start, end, written, path.get(),
                DocumentLink.Root.DATA, false)) : Optional.empty();
    }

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
                Optional<String> own = AssetNames.file(assets, matcher.group(2), value);
                return (own.isPresent() ? own
                        : AssetNames.file(json.vanillaAssets(), matcher.group(2), value))
                        .map(path -> new DocumentLink(lineStart + start, lineStart + end, value, path,
                                DocumentLink.Root.ASSETS));
            }
        }
        return Optional.empty();
    }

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
}
