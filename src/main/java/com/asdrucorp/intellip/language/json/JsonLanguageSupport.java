package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.Breadcrumb;
import com.asdrucorp.intellip.language.CompletionResult;
import com.asdrucorp.intellip.language.DataPackContents;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.FoldRegion;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.OutlineNode;
import com.asdrucorp.intellip.language.SemanticToken;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolUse;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * {@link LanguageSupport} for the JSON files of data packs (advancements, recipes, loot tables, tags …), resource packs
 * and other JSON files such as {@code pack.mcmeta}. A facade over one part per job, sharing one parse of the text
 * ({@link JsonDocumentCache}) and one {@link JsonShapeResolver} (position to shapes):
 *
 * <ul>
 *   <li>Highlighting is lexical, like JetBrains' JSON: keys, strings, numbers, keywords ({@link JsonLexer}).</li>
 *   <li>{@link JsonDiagnostics}: syntax errors, duplicate keys, unknown registry entries, names, ranges, block
 *       states, removed keys, objectives never created.</li>
 *   <li>{@link JsonCompletion}: the keys and values the schema has at the caret ({@link JsonSchema}).</li>
 *   <li>{@link JsonLinks}: strings naming a file of the project's or vanilla's packs, translation keys and the
 *       symbols of text components. Resource pack assets the schema does not know are guessed from the keys around
 *       the value ({@link JsonAssetFolders}).</li>
 *   <li>Folds, breadcrumbs and the outline come from {@link JsonOutline}.</li>
 * </ul>
 */
public final class JsonLanguageSupport implements LanguageSupport {

    private final LanguageSupport home;
    private final String path;
    private final DataPackLayout.ResourceFile file;
    private final JsonDocumentCache documents = new JsonDocumentCache();
    private final JsonDiagnostics diagnostics;
    private final JsonCompletion completion;
    private final JsonLinks links;

    /**
     * @param home      the support of the same Minecraft version that {@link #forFile} and {@link #withDataPackFiles}
     *                  go back to, which also gives the {@link #description}
     * @param path      the file's path, kept for {@link #withDataPackFiles}
     * @param resources the version's resources plus the project's: what completion suggests
     * @param project   the project's data pack files alone: links only point at files the IDE can open
     * @param assets    the project's resource pack files, relative to {@code assets/}
     * @param file      what the file is in its data pack, or null when it is not in one
     */
    public JsonLanguageSupport(LanguageSupport home, String path, JsonResources json, DataResources resources,
                               DataPackContents project, DataPackContents assets, DataPackLayout.ResourceFile file) {
        this(home, path, file, JsonShapeResolver.forFile(json, path, file), json, resources, project, assets);
    }

    private JsonLanguageSupport(LanguageSupport home, String path, DataPackLayout.ResourceFile file,
                                JsonShapeResolver shapes, JsonResources json, DataResources resources,
                                DataPackContents project, DataPackContents assets) {
        this.home = home;
        this.path = path;
        this.file = file;
        JsonAssetFolders folders = new JsonAssetFolders(path, file, assets);
        this.links = new JsonLinks(shapes, json, resources, project, assets, folders, home, documents);
        this.diagnostics = new JsonDiagnostics(shapes, json, home, documents, links::symbols);
        this.completion = new JsonCompletion(shapes, json, resources, assets, folders, home, documents, path, file);
    }

    /**
     * The value of a data pack file of {@code kind} written inline in a command ({@code item modify … {type:…}}: the
     * game's {@code ResourceOrIdArgument}), completed and checked by the schema of the kind's files, learned from vanilla
     * files and codecs. Where the parser's own codec takes a form the files do not ({@code loot_modifier}: a list of
     * functions), that form comes from the parser's shape ({@link JsonSchema#argumentKind}). Null when neither has one.
     *
     * @param parser the argument's parser id ({@code minecraft:loot_modifier}), or null
     * @param snbt   the value as written, for its form ({@code {…}}, {@code […]})
     */
    public static JsonLanguageSupport inline(LanguageSupport home, String kind, String parser, JsonResources json,
                                             DataResources resources, DataPackContents project,
                                             DataPackContents assets, String snbt) {
        Shape root = kind == null ? null : json.schema().root(kind);
        Shape argument = parser == null ? null : json.schema().root(JsonSchema.argumentKind(parser));
        int form = snbt.isEmpty() ? Shape.OBJECT : switch (snbt.charAt(0)) {
            case '[' -> Shape.ARRAY;
            case '"', '\'' -> Shape.STRING;
            default -> Shape.OBJECT;
        };
        if (root == null || argument != null && !root.has(form) && argument.has(form)) {
            root = argument;
        }
        return root == null ? null : new JsonLanguageSupport(home, "", null, new JsonShapeResolver(json, root), json,
                resources, project, assets);
    }

    /**
     * Completion in SNBT ({@code {function:"set_count", count:}}) by this support's schema: the SNBT is read as the
     * tolerant JSON parser reads it (bare keys and words), single quotes as double ones. Keys are inserted the SNBT way
     * ({@code count:}), string values keep the quote typed before them.
     */
    public CompletionResult completeSnbt(String snbt, int caret) {
        return completion.completeSnbt(snbt, caret);
    }

    /**
     * What this support's schema finds wrong in SNBT written inline, at offsets of {@code snbt}: ids that name no registry
     * entry, names and numbers the codec does not take, duplicate keys, block states. All warnings, like those of JSON
     * files; syntax is the SNBT parser's business.
     */
    public List<Diagnostic> diagnoseSnbt(String snbt) {
        return diagnostics.diagnoseSnbt(snbt);
    }

    /**
     * The link at {@code offset} of SNBT written inline ({@code {type:"loot_table", value:"demo:chest"}}), like a JSON
     * file's at the same position; offsets of {@code snbt}.
     */
    public Optional<DocumentLink> linkAtSnbt(String snbt, int offset) {
        return links.linkAtSnbt(snbt, offset);
    }

    /** What the file is in its data pack, if it is in one. */
    public Optional<DataPackLayout.ResourceFile> file() {
        return Optional.ofNullable(file);
    }

    @Override
    public String description() {
        return home.description();
    }

    @Override
    public boolean indentsBlocks() {
        return true;
    }

    @Override
    public Optional<String> format(String text) {
        return JsonFormatter.format(text);
    }

    @Override
    public LanguageSupport forFile(String otherPath) {
        return home.forFile(otherPath);
    }

    @Override
    public LanguageSupport withDataPackFiles(Collection<String> dataPackFiles) {
        return home.withDataPackFiles(dataPackFiles).forFile(path);
    }

    @Override
    public LanguageSupport withSymbols(ProjectSymbols symbols) {
        return home.withSymbols(symbols).forFile(path);
    }

    @Override
    public LanguageSupport withResourcePackFiles(Collection<String> assetFiles) {
        return home.withResourcePackFiles(assetFiles).forFile(path);
    }

    @Override
    public List<SemanticToken> highlightLine(String line) {
        return JsonLexer.highlight(line);
    }

    @Override
    public List<Diagnostic> diagnose(String text) {
        return diagnostics.diagnose(text);
    }

    @Override
    public CompletionResult complete(String text, int caret) {
        return completion.complete(text, caret);
    }

    /** The objectives and storages the text components of {@code text} name, and what their click commands name. */
    @Override
    public List<SymbolUse> symbols(String text) {
        return links.symbols(text);
    }

    @Override
    public Optional<DocumentLink> linkAt(String text, int offset) {
        return links.linkAt(text, offset);
    }

    @Override
    public List<FoldRegion> folds(String text) {
        return JsonOutline.folds(documents.parse(text), text);
    }

    @Override
    public List<Breadcrumb> breadcrumbs(String text, int offset) {
        return JsonOutline.breadcrumbs(documents.parse(text), offset);
    }

    @Override
    public List<OutlineNode> outline(String text) {
        return JsonOutline.outline(documents.parse(text), text);
    }
}
