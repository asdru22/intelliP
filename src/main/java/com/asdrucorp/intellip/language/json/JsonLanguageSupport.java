package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.BlockStates;
import com.asdrucorp.intellip.language.Breadcrumb;
import com.asdrucorp.intellip.language.CompletionItem;
import com.asdrucorp.intellip.language.CompletionResult;
import com.asdrucorp.intellip.language.DataPackContents;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.FoldRegion;
import com.asdrucorp.intellip.language.OutlineNode;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.SemanticToken;
import com.asdrucorp.intellip.language.Typos;
import com.asdrucorp.intellip.language.component.ComponentReferences;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolKind;
import com.asdrucorp.intellip.language.symbol.SymbolUse;
import com.asdrucorp.intellip.language.json.JsonNode.ArrayNode;
import com.asdrucorp.intellip.language.json.JsonNode.LiteralNode;
import com.asdrucorp.intellip.language.json.JsonNode.Member;
import com.asdrucorp.intellip.language.json.JsonNode.ObjectNode;
import com.asdrucorp.intellip.language.json.JsonNode.StringNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * {@link LanguageSupport} for the JSON files of data packs (advancements, recipes, loot tables, tags, worldgen …) and
 * other JSON files such as {@code pack.mcmeta}.
 *
 * <ul>
 *   <li>Highlighting is lexical, like JetBrains' JSON: keys, strings, numbers, keywords ({@link JsonLexer}).</li>
 *   <li>Diagnostics: strict JSON syntax errors ({@link JsonDocument}), duplicate keys, and strings that should be an
 *       entry of a registry but are not ({@code "item": "minecraft:stonee"}, with a "did you mean").</li>
 *   <li>Completion suggests the keys and values the vanilla data pack uses at the caret's position, for the file's kind
 *       ({@link JsonSchema}): every recipe serializer for a recipe's {@code type}, every item for a loot entry's
 *       {@code name}, the project's own functions in a function tag.</li>
 *   <li>Links: strings naming a file of the project's data packs (an advancement's {@code parent}, a function tag's
 *       values, a loot table reference) are Ctrl+click links.</li>
 *   <li>Resource pack assets: the game's server jar knows nothing about assets, so a value whose key names a folder of
 *       the project's resource packs suggests and links that folder's files. The key's name, or its first word, is
 *       the folder in singular: {@code item_model} names {@code items/}, {@code model} names {@code models/},
 *       {@code texture} names {@code textures/}.</li>
 * </ul>
 *
 * <p>Tags are not learned from vanilla: every tag has the same documented format, {@code {"replace": bool, "values":
 * [id | "#tag" | {"id": …, "required": bool}]}}, whose ids are of the kind the tag's folder names.
 */
public final class JsonLanguageSupport implements LanguageSupport {

    private final LanguageSupport home;
    private final String path;
    private final JsonResources json;
    private final DataResources resources;
    private final DataPackContents project;
    private final DataPackContents assets;
    private final DataPackLayout.ResourceFile file;
    private final Shape root;
    private volatile Parsed parsed;

    private record Parsed(String text, JsonDocument document) {
    }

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
        this.home = home;
        this.path = path;
        this.json = json;
        this.resources = resources;
        this.project = project;
        this.assets = assets;
        this.file = file;
        this.root = file != null ? (file.tag() ? tagShape(file.kind().id()) : json.schema().root(file.kind().id()))
                : AssetKinds.ofFile(path).map(kind -> json.schema().root(kind)).orElse(null);
    }

    private JsonLanguageSupport(LanguageSupport home, JsonResources json, DataResources resources,
                                DataPackContents project, DataPackContents assets, Shape root) {
        this.home = home;
        this.path = "";
        this.json = json;
        this.resources = resources;
        this.project = project;
        this.assets = assets;
        this.file = null;
        this.root = root;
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
        return root == null ? null : new JsonLanguageSupport(home, json, resources, project, assets, root);
    }

    /**
     * Completion in SNBT ({@code {function:"set_count", count:}}) by this support's schema: the SNBT is read as the
     * tolerant JSON parser reads it (bare keys and words), single quotes as double ones. Keys are inserted the SNBT way
     * ({@code count:}), string values keep the quote typed before them.
     */
    public CompletionResult completeSnbt(String snbt, int caret) {
        SnbtAsJson json = SnbtAsJson.of(snbt.substring(0, caret));
        CompletionResult result = complete(json.text(), json.text().length());
        int start = json.back()[result.replaceStart()];
        char typedQuote = start > 0 && start <= snbt.length() ? snbt.charAt(start - 1) : 0;
        List<CompletionItem> items = new ArrayList<>(result.items().size());
        for (CompletionItem item : result.items()) {
            String insert = item.insertText();
            if (insert.equals("\"" + item.label() + "\": ") && SNBT_WORD.matcher(item.label()).matches()) {
                insert = item.label() + ":";
            } else if (typedQuote == '\'' && insert.endsWith("\"")) {
                insert = insert.substring(0, insert.length() - 1) + "'";
            }
            items.add(new CompletionItem(item.label(), insert, item.detail(), item.kind()));
        }
        items.addAll(containerItems(json.text()));
        return new CompletionResult(start, items);
    }

    /**
     * {@code {} and {@code [} where a value goes and nothing is typed yet ({@code [}, {@code count:}), when the schema
     * takes a compound or list there: the SNBT way to start one, as an argument's empty value offers {@code {}.
     */
    private List<CompletionItem> containerItems(String text) {
        JsonDocument document = parse(text);
        Context context = document.root() == null ? null : locate(document.root(), text.length(), List.of());
        if (context == null || context.key() || context.node() != null || !expectsInput(text, text.length(), context)) {
            return List.of();
        }
        int types = 0;
        for (Shape shape : shapesAt(context.path(), false)) {
            types |= shape.types();
        }
        List<CompletionItem> items = new ArrayList<>(2);
        if ((types & Shape.OBJECT) != 0) {
            items.add(new CompletionItem("{", "{", "compound", CompletionItem.Kind.VALUE));
        }
        if ((types & Shape.ARRAY) != 0) {
            items.add(new CompletionItem("[", "[", "list", CompletionItem.Kind.VALUE));
        }
        return items;
    }

    /**
     * What this support's schema finds wrong in SNBT written inline, at offsets of {@code snbt}: ids that name no registry
     * entry, names and numbers the codec does not take, duplicate keys, block states. All warnings, like those of JSON
     * files; syntax is the SNBT parser's business.
     */
    public List<Diagnostic> diagnoseSnbt(String snbt) {
        SnbtAsJson converted = SnbtAsJson.of(snbt);
        JsonDocument document = JsonDocument.parse(converted.text());
        if (document.root() == null) {
            return List.of();
        }
        List<Diagnostic> found = new ArrayList<>();
        check(converted.text(), document.root(), rootShapes(), true, new int[]{0}, found);
        int[] back = converted.back();
        List<Diagnostic> mapped = new ArrayList<>(found.size());
        for (Diagnostic diagnostic : found) {
            int start = back[diagnostic.start()];
            int end = diagnostic.end() > diagnostic.start() ? back[diagnostic.end() - 1] + 1 : start;
            mapped.add(new Diagnostic(0, start, Math.max(end, start), diagnostic.message(), diagnostic.severity()));
        }
        mapped.sort(Comparator.comparingInt(Diagnostic::start));
        return mapped;
    }

    /**
     * The link at {@code offset} of SNBT written inline ({@code {type:"loot_table", value:"demo:chest"}}), like a JSON
     * file's at the same position; offsets of {@code snbt}.
     */
    public Optional<DocumentLink> linkAtSnbt(String snbt, int offset) {
        SnbtAsJson converted = SnbtAsJson.of(snbt);
        int[] back = converted.back();
        int at = -1;
        for (int i = 0; i < converted.text().length(); i++) {
            if (back[i] == offset) {
                at = i;
                break;
            }
            if (back[i] > offset) {
                at = Math.max(0, i - 1);
                break;
            }
        }
        if (at < 0) {
            return Optional.empty();
        }
        return linkAt(converted.text(), at).map(link -> new DocumentLink(back[link.start()],
                link.end() > link.start() ? back[link.end() - 1] + 1 : back[link.start()], link.target(), link.path(),
                link.root(), link.exists()));
    }

    /** A key SNBT reads without quotes. */
    private static final Pattern SNBT_WORD = Pattern.compile("[A-Za-z0-9._+-]+");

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

    private Shape tagShape(String kind) {
        boolean registry = !json.registries().entries(kind).isEmpty();
        Shape value = Shape.of(Shape.STRING | Shape.OBJECT);
        value.reference = new Reference(kind, registry, true, registry);
        Shape id = value.field("id");
        id.types = Shape.STRING;
        // An entry with "required": false may name something that does not exist.
        id.reference = new Reference(kind, registry, true, false);
        value.field("required").types = Shape.BOOLEAN;
        Shape tag = Shape.of(Shape.OBJECT);
        tag.field("replace").types = Shape.BOOLEAN;
        Shape values = tag.field("values");
        values.types = Shape.ARRAY;
        values.items = value;
        return tag;
    }

    // ---- highlighting and diagnostics ----

    @Override
    public List<SemanticToken> highlightLine(String line) {
        return JsonLexer.highlight(line);
    }

    @Override
    public List<Diagnostic> diagnose(String text) {
        JsonDocument document = parse(text);
        int[] lineStarts = lineStarts(text);
        List<Diagnostic> diagnostics = new ArrayList<>();
        for (JsonDocument.Problem problem : document.problems()) {
            diagnostics.add(diagnostic(lineStarts, problem.start(), problem.end(), problem.message(),
                    Diagnostic.Severity.ERROR));
        }
        if (document.root() != null) {
            check(text, document.root(), rootShapes(), true, lineStarts, diagnostics);
        }
        var symbols = home.projectSymbols();
        if (symbols.indexed()) {
            for (SymbolUse use : symbols(text)) {
                if (use.key().kind() == SymbolKind.OBJECTIVE && !use.definition()
                        && !symbols.isDefined(SymbolKind.OBJECTIVE, use.key().name())) {
                    diagnostics.add(diagnostic(lineStarts, use.start(), use.end(), "Objective '" + use.key().name()
                            + "' is never created in this project (scoreboard objectives add)",
                            Diagnostic.Severity.WEAK_WARNING));
                }
            }
        }
        diagnostics.sort(Comparator.comparingInt(Diagnostic::start));
        return diagnostics;
    }

    /**
     * @param known whether {@code shapes} describe this very position; shapes borrowed from another position (an object
     *              whose type its position does not know, looked up anywhere) never warn
     */
    private void check(String text, JsonNode node, List<Shape> shapes, boolean known, int[] lineStarts,
                       List<Diagnostic> diagnostics) {
        switch (node) {
            case ObjectNode object -> {
                List<Shape> objects = objectShapes(shapes, object, false);
                boolean stillKnown = known && !borrowed(shapes, object);
                Set<String> seen = new HashSet<>();
                for (Member member : object.members()) {
                    StringNode key = member.key();
                    if (!seen.add(key.value())) {
                        diagnostics.add(diagnostic(lineStarts, key.start(), key.end(),
                                "Duplicate key '" + key.value() + "'", Diagnostic.Severity.WARNING));
                    }
                    if (member.value() instanceof ObjectNode states && blockProperties(object, key.value()) != null) {
                        checkBlockStates(states, blockProperties(object, key.value()), lineStarts, diagnostics);
                    }
                    List<Shape> values = fields(objects, key.value());
                    if (stillKnown && values.isEmpty()) {
                        checkRemoved(key, objects, lineStarts, diagnostics);
                    }
                    if (member.value() != null) {
                        check(text, member.value(), values, stillKnown, lineStarts, diagnostics);
                    }
                }
            }
            case ArrayNode array -> {
                List<Shape> items = items(shapes);
                for (JsonNode item : array.items()) {
                    check(text, item, items, known, lineStarts, diagnostics);
                }
            }
            case StringNode string -> {
                if (known) {
                    checkReference(string, shapes, lineStarts, diagnostics);
                    checkName(string, shapes, lineStarts, diagnostics);
                }
            }
            case JsonNode.NumberNode number -> {
                if (known) {
                    checkRange(text.substring(number.start(), number.end()), number, shapes, lineStarts, diagnostics);
                }
            }
            default -> {
            }
        }
    }

    /** The properties a block may have, for {@code block} (null: a tag, any property some block has). */
    record BlockProps(String block, Map<String, List<String>> allowed) {
    }

    /**
     * The block states that the object {@code parent} holds in its member {@code key}, if {@code key} is one of the
     * places the game keeps them: {@code Name} + {@code Properties} (a block state), {@code block} + {@code properties}
     * (a loot table condition) or {@code blocks} + {@code state} (a block predicate); null otherwise or for an unknown block.
     */
    private BlockProps blockProperties(ObjectNode parent, String key) {
        BlockStates blocks = json.blocks();
        String nameKey = switch (key) {
            case "Properties" -> "Name";
            case "properties" -> "block";
            case "state" -> "blocks";
            default -> null;
        };
        if (blocks.isEmpty() || nameKey == null) {
            return null;
        }
        for (Member member : parent.members()) {
            if (member.key().value().equals(nameKey) && member.value() instanceof StringNode name) {
                String id = name.value();
                if (id.startsWith("#")) {
                    return new BlockProps(null, blocks.anyBlock());
                }
                return blocks.knows(id) ? new BlockProps(RegistryData.normalize(id), blocks.properties(id)) : null;
            }
        }
        return null;
    }

    /** Warns about a property the block does not have and about a value the property does not take. */
    private static void checkBlockStates(ObjectNode states, BlockProps props, int[] lineStarts,
                                         List<Diagnostic> diagnostics) {
        for (Member member : states.members()) {
            StringNode key = member.key();
            List<String> values = props.allowed().get(key.value());
            if (values == null) {
                diagnostics.add(diagnostic(lineStarts, key.start(), key.end(),
                        BlockStates.unknownProperty(props.block(), props.allowed(), key.value()),
                        Diagnostic.Severity.WARNING));
            } else if (member.value() instanceof StringNode value && !values.contains(value.value())) {
                diagnostics.add(diagnostic(lineStarts, value.start(), value.end(),
                        BlockStates.unknownValue(key.value(), values, value.value()), Diagnostic.Severity.WARNING));
            }
        }
    }

    /** Warns about a string that every shape at its position says must be an entry of one registry, and is not. */
    private void checkReference(StringNode string, List<Shape> shapes, int[] lineStarts, List<Diagnostic> diagnostics) {
        if (shapes.isEmpty() || string.value().isEmpty() || string.value().startsWith("#")) {
            return;
        }
        Reference reference = shapes.getFirst().reference;
        for (Shape shape : shapes) {
            Reference other = shape.reference;
            if (other == null || !other.strict() || !other.registry() || !other.id().equals(reference.id())) {
                return;
            }
        }
        String id = RegistryData.normalize(string.value());
        if (json.isEntry(reference.id(), id)) {
            return;
        }
        StringBuilder message = new StringBuilder("Unknown ").append(reference.shortName()).append(" '")
                .append(string.value()).append("'");
        closest(id, json.entries(reference.id()))
                .ifPresent(best -> message.append(", did you mean '").append(best).append("'?"));
        diagnostics.add(diagnostic(lineStarts, string.start(), string.end(), message.toString(),
                Diagnostic.Severity.WARNING));
    }

    /** Warns about a number outside the range every shape at its position gives. */
    private static void checkRange(String written, JsonNode number, List<Shape> shapes, int[] lineStarts,
                                   List<Diagnostic> diagnostics) {
        NumberRange range = commonRange(shapes);
        if (range == null || !range.bounded()) {
            return;
        }
        double value;
        try {
            value = Double.parseDouble(written);
        } catch (NumberFormatException e) {
            return;
        }
        if (!range.contains(value)) {
            diagnostics.add(diagnostic(lineStarts, number.start(), number.end(), range.outOfRange(written),
                    Diagnostic.Severity.WARNING));
        }
    }

    /** The range every shape agrees on, or null when one has none or two disagree. */
    private static NumberRange commonRange(List<Shape> shapes) {
        NumberRange range = null;
        for (Shape shape : shapes) {
            if (shape.range == null || (range != null && !range.equals(shape.range))) {
                return null;
            }
            range = shape.range;
        }
        return range;
    }

    /** Warns about a string that is none of the names every shape at its position allows (an enum's names). */
    private static void checkName(StringNode string, List<Shape> shapes, int[] lineStarts,
                                  List<Diagnostic> diagnostics) {
        if (shapes.isEmpty()) {
            return;
        }
        Set<String> allowed = new LinkedHashSet<>();
        for (Shape shape : shapes) {
            if (shape.allowed == null) {
                return;
            }
            allowed.addAll(shape.allowed);
        }
        if (!allowed.contains(string.value())) {
            diagnostics.add(diagnostic(lineStarts, string.start(), string.end(),
                    CodecType.unknownName(string.value(), List.copyOf(allowed)), Diagnostic.Severity.WARNING));
        }
    }

    /** Warns about a key the objects here had in the older version compared with, and no longer have. */
    private void checkRemoved(StringNode key, List<Shape> objects, int[] lineStarts, List<Diagnostic> diagnostics) {
        SchemaHistory history = json.history();
        if (history.isEmpty() || objects.isEmpty()) {
            return;
        }
        for (Shape object : objects) {
            if (object.any() != null || !history.isRemoved(object, key.value())) {
                return;
            }
        }
        diagnostics.add(diagnostic(lineStarts, key.start(), key.end(), "'" + key.value() + "' was read in "
                + history.previous() + " but is not in " + history.version(), Diagnostic.Severity.WARNING));
    }

    /** The entry closest to {@code id} by edit distance, if it is close enough to be a typo. */
    static Optional<String> closest(String id, List<String> entries) {
        return Typos.closest(id, entries);
    }

    // ---- completion ----

    /** One step from a value to a value inside it: a key of an object, or the items of an array ({@code key} null). */
    record Step(JsonNode container, String key) {
    }

    /**
     * What the caret is on.
     *
     * @param key    whether a key is being written; otherwise a value
     * @param path   for a key, the steps to the object; for a value, the steps to the value
     * @param object for a key, the object; for a value in an object, that object; else null
     * @param node   the string or bare word being written, or null at an empty position
     */
    record Context(boolean key, List<Step> path, ObjectNode object, JsonNode node) {
    }

    @Override
    public CompletionResult complete(String text, int caret) {
        JsonDocument document = parse(text);
        Context context = document.root() == null ? null : locate(document.root(), caret, List.of());
        if (context == null || context.node() == null && !expectsInput(text, caret, context)) {
            return CompletionResult.empty(caret);
        }
        int replaceStart = context.node() == null ? caret
                : context.node() instanceof StringNode string ? string.contentStart() : context.node().start();
        String typed = text.substring(Math.min(replaceStart, caret), caret);
        boolean quoted = context.node() instanceof StringNode string && string.quoted();
        boolean closed = quoted && ((StringNode) context.node()).closed();
        List<CompletionItem> items = blockStateItems(context, typed, quoted, closed);
        if (items == null) {
            items = context.key()
                    ? keyItems(context, typed, quoted, closed)
                    : valueItems(context, typed, quoted, closed);
        }
        return items.isEmpty() ? CompletionResult.empty(caret) : new CompletionResult(replaceStart, items);
    }

    /**
     * Whether an empty position really expects a key or value: after {@code {} or {@code ,} for a key, after {@code :}
     * for a value in an object, after {@code [} or {@code ,} in an array. Right after a value nothing is expected but
     * a comma.
     */
    private static boolean expectsInput(String text, int caret, Context context) {
        int i = caret - 1;
        while (i >= 0 && Character.isWhitespace(text.charAt(i))) {
            i--;
        }
        char before = i < 0 ? ' ' : text.charAt(i);
        if (context.key()) {
            return before == '{' || before == ',';
        }
        return context.object() != null ? before == ':' : before == '[' || before == ',';
    }

    /** Property names or values inside the block states of a block, or null when the caret is not in one. */
    private List<CompletionItem> blockStateItems(Context context, String typed, boolean quoted, boolean closed) {
        List<Step> path = context.path();
        if (context.key() && path.size() == 1 && "variants".equals(path.getFirst().key())) {
            List<CompletionItem> variants = variantKeyItems(context, typed, quoted, closed);
            if (variants != null) {
                return variants;
            }
        }
        // a key: the path ends at the states object; a value: it ends at the states' member
        int statesStep = context.key() ? path.size() - 1 : path.size() - 2;
        if (statesStep < 0 || !(path.get(statesStep).container() instanceof ObjectNode parent)
                || path.get(statesStep).key() == null || context.object() == null) {
            return null;
        }
        BlockProps props = blockProperties(parent, path.get(statesStep).key());
        if (props == null) {
            return null;
        }
        List<CompletionItem> items = new ArrayList<>();
        if (context.key()) {
            Set<String> present = new HashSet<>();
            for (Member member : context.object().members()) {
                if (member.key() != context.node()) {
                    present.add(member.key().value());
                }
            }
            props.allowed().forEach((name, values) -> {
                if (!present.contains(name) && matches(name, typed)) {
                    String insert = quoted ? (closed ? name : name + "\": ") : "\"" + name + "\": ";
                    items.add(new CompletionItem(name, insert, "block property", CompletionItem.Kind.LITERAL));
                }
            });
        } else {
            Map<String, CompletionItem> values = new LinkedHashMap<>();
            for (String value : props.allowed().getOrDefault(path.getLast().key(), List.of())) {
                addValue(values, value, "block state", typed, quoted, closed);
            }
            items.addAll(values.values());
        }
        items.sort(Comparator.comparing(CompletionItem::label, String.CASE_INSENSITIVE_ORDER));
        return items;
    }

    /** At most this many whole state strings are offered; past it, one {@code property=value} at a time. */
    private static final int MAX_STATE_STRINGS = 1024;

    /**
     * The keys of a blockstates file's {@code variants}: state strings of the file's block ({@code
     * "facing=east,half=bottom"}, properties in name order, as the game writes them) from the data generator's
     * {@code blocks.json}. They use the properties the other keys use (a variant may leave some out, like
     * {@code waterlogged}), or all of them. Every string not written yet, or past {@link #MAX_STATE_STRINGS} the
     * properties left after what is typed. Null when the file is no blockstates file of a known block.
     */
    private List<CompletionItem> variantKeyItems(Context context, String typed, boolean quoted, boolean closed) {
        String block = blockstatesBlock();
        Map<String, List<String>> allowed = block == null ? Map.of() : json.blocks().properties(block);
        if (allowed.isEmpty()) {
            return null;
        }
        Set<String> present = new HashSet<>();
        Set<String> used = new TreeSet<>();
        for (Member member : context.object().members()) {
            if (member.key() == context.node()) {
                continue;
            }
            present.add(member.key().value());
            for (String pair : member.key().value().split(",")) {
                int equals = pair.indexOf('=');
                if (equals > 0 && allowed.containsKey(pair.substring(0, equals))) {
                    used.add(pair.substring(0, equals));
                }
            }
        }
        if (used.isEmpty()) {
            used.addAll(allowed.keySet());
        }
        List<String> strings = new ArrayList<>(List.of(""));
        long count = 1;
        for (String name : used) {
            count *= allowed.get(name).size();
        }
        if (count <= MAX_STATE_STRINGS) {
            for (String name : used) {
                List<String> next = new ArrayList<>();
                for (String prefix : strings) {
                    for (String value : allowed.get(name)) {
                        next.add((prefix.isEmpty() ? "" : prefix + ",") + name + "=" + value);
                    }
                }
                strings = next;
            }
        } else {
            // one property at a time after what is typed: "facing=east," offers "half=bottom", "half=top" …
            int comma = typed.lastIndexOf(',');
            String prefix = comma < 0 ? "" : typed.substring(0, comma + 1);
            Set<String> done = new HashSet<>();
            for (String pair : prefix.split(",")) {
                done.add(pair.contains("=") ? pair.substring(0, pair.indexOf('=')) : pair);
            }
            strings = new ArrayList<>();
            for (String name : used) {
                if (!done.contains(name)) {
                    for (String value : allowed.get(name)) {
                        strings.add(prefix + name + "=" + value);
                    }
                }
            }
        }
        List<CompletionItem> items = new ArrayList<>();
        for (String state : strings) {
            if (!present.contains(state) && matches(state, typed)) {
                String insert = quoted ? (closed ? state : state + "\": ") : "\"" + state + "\": ";
                items.add(new CompletionItem(state, insert, "block state", CompletionItem.Kind.LITERAL));
            }
        }
        return items;
    }

    /**
     * A learned folder template with its enclosing keys filled in: {@code textures/entity/equipment/{1}} at
     * {@code layers.humanoid[].texture} is {@code textures/entity/equipment/humanoid}; {@code {0}} is the value's own key.
     * Null when a key is missing or is no plain folder name.
     */
    static String filledIn(String template, List<Step> path) {
        List<String> keys = new ArrayList<>();
        for (int i = path.size() - 1; i >= 0; i--) {
            if (path.get(i).key() != null) {
                keys.add(path.get(i).key());
            }
        }
        StringBuilder folder = new StringBuilder();
        for (String part : template.split("/")) {
            if (part.startsWith("{") && part.endsWith("}")) {
                int index = Integer.parseInt(part.substring(1, part.length() - 1));
                if (index >= keys.size() || !keys.get(index).matches("[a-z0-9_.-]+")) {
                    return null;
                }
                part = keys.get(index);
            }
            folder.append(folder.isEmpty() ? "" : "/").append(part);
        }
        return folder.toString();
    }

    /** The block a blockstates file is for: {@code assets/demo/blockstates/lamp.json} is {@code demo:lamp}. */
    private String blockstatesBlock() {
        if (path == null || AssetKinds.ofFile(path).filter("assets/blockstates"::equals).isEmpty()) {
            return null;
        }
        String normalized = path.replace('\\', '/');
        int assetsAt = normalized.lastIndexOf("assets/");
        String[] parts = normalized.substring(assetsAt + "assets/".length()).split("/", 3);
        if (parts.length < 3 || !parts[2].endsWith(".json")) {
            return null;
        }
        return parts[0] + ":" + parts[2].substring(0, parts[2].length() - ".json".length());
    }

    private List<CompletionItem> keyItems(Context context, String typed, boolean quoted, boolean closed) {
        List<Shape> positions = shapesAt(context.path(), false);
        List<Shape> objects = objectShapes(positions, context.object(), false);
        Map<String, Integer> types = new LinkedHashMap<>();
        Map<String, Reference> references = new LinkedHashMap<>();
        Map<String, Shape> firsts = new LinkedHashMap<>();
        // the type key of a dispatching position: a variant from the game's table has only its own fields
        for (Shape position : positions) {
            if (position.dispatchKey() != null) {
                Shape field = position.fields().get(position.dispatchKey());
                types.merge(position.dispatchKey(), field == null ? Shape.STRING : field.types, (x, y) -> x | y);
                if (field != null) {
                    firsts.putIfAbsent(position.dispatchKey(), field);
                    if (field.reference != null) {
                        references.putIfAbsent(position.dispatchKey(), field.reference);
                    }
                }
            }
        }
        Set<String> added = new HashSet<>();
        Set<String> old = new HashSet<>();
        SchemaHistory history = json.history();
        for (Shape object : objects) {
            object.fields().forEach((key, field) -> {
                types.merge(key, field.types, (a, b) -> a | b);
                firsts.putIfAbsent(key, field);
                if (field.reference != null) {
                    references.putIfAbsent(key, field.reference);
                }
                (history.isAdded(object, key) ? added : old).add(key);
            });
        }
        added.removeAll(old);
        Set<String> present = new HashSet<>();
        for (Member member : context.object().members()) {
            if (member.key() != context.node()) {
                present.add(componentKey(member.key().value()));
            }
        }
        List<CompletionItem> items = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : types.entrySet()) {
            String key = entry.getKey();
            if (present.contains(componentKey(key)) || !matches(key, typed)) {
                continue;
            }
            String insert = quoted ? (closed ? key : key + "\": ") : "\"" + key + "\": ";
            String detail = detail(entry.getValue(), firsts.get(key), references.get(key))
                    + (added.contains(key) ? " · since " + history.version() : "");
            items.add(new CompletionItem(key, insert, detail, CompletionItem.Kind.LITERAL));
        }
        items.sort(Comparator.comparing(CompletionItem::label, String.CASE_INSENSITIVE_ORDER));
        return items;
    }

    /**
     * What a key's value is, for its completion item: {@code number} as its range ({@code int 0..255}), a string as its
     * names when it has a few ({@code common | uncommon | rare | epic}), then the registry or kind it names.
     */
    static String detail(int types, Shape field, Reference reference) {
        String described = Shape.describe(types);
        if (field != null && field.range != null && (types & Shape.NUMBER) != 0) {
            described = described.replace("number", field.range.describe());
        }
        if (field != null && field.allowed != null && (types & Shape.STRING) != 0) {
            String names = field.allowed.size() <= 4 ? String.join(" | ", field.allowed)
                    : "one of " + field.allowed.size() + " names";
            described = described.replace("string", names);
        }
        return described + (reference == null ? "" : " · " + reference.shortName());
    }

    private List<CompletionItem> valueItems(Context context, String typed, boolean quoted, boolean closed) {
        Step last = context.path().getLast();
        boolean typeValue = context.object() != null && last.key() != null
                && last.key().equals(Discriminators.keyOf(context.object()));
        List<Shape> shapes = shapesAt(context.path(), typeValue);
        Set<Reference> references = new LinkedHashSet<>();
        Set<String> strings = new LinkedHashSet<>();
        boolean booleans = false;
        // the names a codec reads (an enum) are all there is: strings vanilla wrote at the same path for other types
        // (a select's "when" under every property) are left out then
        boolean enumerated = shapes.stream().anyMatch(shape -> shape.reference == null && shape.allowed != null);
        for (Shape shape : shapes) {
            if (shape.reference != null) {
                references.add(shape.reference);
            } else if (shape.allowed != null) {
                strings.addAll(shape.allowed);
            } else if (shape.strings != null && !shape.manyStrings && !enumerated) {
                strings.addAll(shape.strings);
            }
            booleans |= shape.has(Shape.BOOLEAN);
        }
        Map<String, CompletionItem> items = new LinkedHashMap<>();
        for (Reference reference : references) {
            String assetFolder = AssetKinds.folder(reference.id());
            if (assetFolder != null && assetFolder.contains("{")) {
                assetFolder = filledIn(assetFolder, context.path());
                if (assetFolder == null) {
                    continue;
                }
            }
            if (AssetKinds.qualified(assetFolder)) {
                // the file's whole path below its namespace: minecraft:textures/entity/copper_golem/copper_golem.png
                String folder = AssetKinds.bare(assetFolder);
                for (String id : assets.fileIds(folder)) {
                    addValue(items, qualify(id, folder), folder + " · resource pack", typed, quoted, closed);
                }
                for (String id : json.vanillaAssets().fileIds(folder)) {
                    addValue(items, qualify(id, folder), folder + " · vanilla", typed, quoted, closed);
                }
                continue;
            }
            if (assetFolder != null) {
                // a resource pack file: the project's first, then the client jar's
                for (String id : reference.extension() ? assets.fileIds(assetFolder) : assets.ids(assetFolder)) {
                    addValue(items, id, assetFolder + " · resource pack", typed, quoted, closed);
                }
                for (String id : reference.extension() ? json.vanillaAssets().fileIds(assetFolder)
                        : json.vanillaAssets().ids(assetFolder)) {
                    addValue(items, id, assetFolder + " · vanilla", typed, quoted, closed);
                }
                continue;
            }
            if (reference.tagIds()) {
                for (String tag : resources.tags(reference.id())) {
                    addValue(items, tag, reference.shortName() + " tag", typed, quoted, closed);
                }
                continue;
            }
            List<String> entries = reference.registry() ? json.entries(reference.id())
                    : resources.elements(reference.id());
            for (String entry : entries) {
                addValue(items, entry, reference.shortName(), typed, quoted, closed);
            }
            if (reference.tags()) {
                for (String tag : resources.tags(reference.id())) {
                    addValue(items, "#" + tag, reference.shortName() + " tag", typed, quoted, closed);
                }
            }
        }
        // every folder the keys around suggest, innermost first, as links try them ("particle" in a model's
        // "textures" is no particles/ file but a texture)
        List<AssetFolder> folders = namesAssets(shapes) ? assetFolders(context.path()) : List.of();
        AssetFolder folder = folders.isEmpty() ? null : folders.getFirst();
        for (AssetFolder guessed : folders) {
            for (String id : assets.ids(guessed.name(), guessed.extension())) {
                addValue(items, id, guessed.name() + " · resource pack", typed, quoted, closed);
            }
            if (guessed.name().equals("textures")) {
                // textures an atlas makes (trim permutations): no file, named like one
                for (String sprite : json.schema().textureVariables().sprites()) {
                    addValue(items, sprite, "textures · atlas", typed, quoted, closed);
                }
            }
        }
        // a folder guessed from the keys around ("texture" in a .mcmeta) does not hide names vanilla writes that are
        // no file ids at all ("mipmap_strategy": "mean")
        boolean fileLike = strings.stream().anyMatch(string -> string.contains(":") || string.contains("/"));
        if (references.isEmpty() && (folder == null || !fileLike)) {
            for (String string : strings) {
                addValue(items, string, "value", typed, quoted, closed);
            }
        }
        for (String variable : textureVariables(context)) {
            addValue(items, "#" + variable, "texture variable", typed, quoted, closed);
        }
        for (String criterion : requiredCriteria(context)) {
            addValue(items, criterion, "criterion", typed, quoted, closed);
        }
        for (String value : blockStateCaseValues(context)) {
            addValue(items, value, "block state value", typed, quoted, closed);
        }
        if (ComponentReferences.TRANSLATE.equals(last.key()) && inText(context.path())) {
            for (String key : home.projectSymbols().translations()) {
                addValue(items, key, "translation key", typed, quoted, closed);
            }
            for (String key : json.translationKeys()) {
                addValue(items, key, "translation key", typed, quoted, closed);
            }
        }
        SymbolKind symbol = last.key() == null ? null : ComponentReferences.namedSymbol(last.key());
        if (symbol != null && inText(context.path())) {
            for (String name : home.projectSymbols().names(symbol)) {
                addValue(items, name, symbol.label(), typed, quoted, closed);
            }
        }
        if (booleans && !quoted) {
            for (String keyword : List.of("true", "false")) {
                if (matches(keyword, typed)) {
                    items.putIfAbsent(keyword, new CompletionItem(keyword, keyword, "boolean", CompletionItem.Kind.LITERAL));
                }
            }
        }
        List<CompletionItem> sorted = new ArrayList<>(items.values());
        sorted.sort(Comparator.comparing(CompletionItem::label, String.CASE_INSENSITIVE_ORDER));
        return sorted;
    }

    /** {@code minecraft:copper_golem/a.png} in {@code textures/entity} → {@code minecraft:textures/entity/copper_golem/a.png}. */
    private static String qualify(String id, String folder) {
        int colon = id.indexOf(':');
        return id.substring(0, colon + 1) + folder + "/" + id.substring(colon + 1);
    }

    private static void addValue(Map<String, CompletionItem> items, String value, String detail, String typed,
                                 boolean quoted, boolean closed) {
        if (!matches(value, typed) || items.containsKey(value)) {
            return;
        }
        String escaped = value.replace("\\", "\\\\").replace("\"", "\\\"");
        String insert = quoted ? (closed ? escaped : escaped + "\"") : "\"" + escaped + "\"";
        items.put(value, new CompletionItem(value, insert, detail, CompletionItem.Kind.VALUE));
    }

    /**
     * A key as the game reads it in a map keyed by ids (data components): {@code item_model} and
     * {@code !minecraft:item_model} (which removes the component) both mean {@code minecraft:item_model}.
     */
    static String componentKey(String key) {
        String id = key.startsWith("!") ? key.substring(1) : key;
        return id.isEmpty() || id.indexOf(':') >= 0 || !id.chars().allMatch(c -> c >= 'a' && c <= 'z'
                || c >= '0' && c <= '9' || c == '_' || c == '.' || c == '-' || c == '/') ? id : "minecraft:" + id;
    }

    /** Whether {@code candidate} starts with what was typed, with or without the {@code minecraft:} namespace. */
    static boolean matches(String candidate, String typed) {
        if (typed.isEmpty()) {
            return true;
        }
        String lower = candidate.toLowerCase(Locale.ROOT);
        String prefix = typed.toLowerCase(Locale.ROOT);
        if (lower.startsWith(prefix)) {
            return true;
        }
        String bare = lower.startsWith("#") ? lower.substring(1) : lower;
        String typedBare = prefix.startsWith("#") ? prefix.substring(1) : prefix;
        return lower.startsWith("#") == prefix.startsWith("#") && bare.startsWith("minecraft:")
                && bare.substring("minecraft:".length()).startsWith(typedBare);
    }

    /** What the caret is on inside {@code node}, or null if it is not inside it. */
    static Context locate(JsonNode node, int caret, List<Step> path) {
        if (node instanceof ObjectNode object) {
            if (!insideContainer(object.start(), object.end(), object.closed(), caret)) {
                return null;
            }
            for (Member member : object.members()) {
                StringNode key = member.key();
                if (insideString(key, caret)) {
                    return new Context(true, path, object, key);
                }
                JsonNode value = member.value();
                List<Step> inner = append(path, new Step(object, key.value()));
                if (value != null && caret >= value.start() && caret <= value.end()) {
                    Context found = locateValue(value, caret, inner, object);
                    if (found != null) {
                        return found;
                    }
                }
                if (member.colon() >= 0 && caret > member.colon() && (value == null || caret < value.start())) {
                    return new Context(false, inner, object, null);
                }
            }
            return new Context(true, path, object, null);
        }
        if (node instanceof ArrayNode array) {
            if (!insideContainer(array.start(), array.end(), array.closed(), caret)) {
                return null;
            }
            List<Step> inner = append(path, new Step(array, null));
            for (JsonNode item : array.items()) {
                if (caret >= item.start() && caret <= item.end()) {
                    Context found = locateValue(item, caret, inner, null);
                    if (found != null) {
                        return found;
                    }
                }
            }
            return new Context(false, inner, null, null);
        }
        return null;
    }

    private static Context locateValue(JsonNode value, int caret, List<Step> path, ObjectNode object) {
        return switch (value) {
            case ObjectNode _, ArrayNode _ -> locate(value, caret, path);
            case StringNode string when insideString(string, caret) -> new Context(false, path, object, string);
            case LiteralNode literal when caret > literal.start() -> new Context(false, path, object, literal);
            default -> null;
        };
    }

    private static boolean insideContainer(int start, int end, boolean closed, int caret) {
        return caret > start && (!closed || caret < end);
    }

    private static boolean insideString(StringNode string, int caret) {
        if (!string.quoted()) {
            return caret > string.start() && caret <= string.end();
        }
        return caret > string.start() && (string.closed() ? caret < string.end() : caret <= string.end());
    }

    private static List<Step> append(List<Step> path, Step step) {
        List<Step> result = new ArrayList<>(path.size() + 1);
        result.addAll(path);
        result.add(step);
        return result;
    }

    // ---- text components: objectives, storages, click commands ----

    /** A string of a text component that names something in the project ({@code objective}) or is a command. */
    private record TextString(String key, StringNode string) {

        /** Where the value is inside the quotes, when it is written without escapes; else -1. */
        int valueStart() {
            return string.quoted() && string.end() - string.start() - 2 == string.value().length() ? string.start() + 1 : -1;
        }
    }

    /** Whether objects at {@code shape} are text components or their events. */
    private static boolean isText(Shape shape) {
        String table = shape.dispatchRegistry();
        return table != null && (table.equals(CodecType.TEXT_TABLE) || table.startsWith(CodecType.TEXT_TABLE + "/"));
    }

    private List<TextString> textStrings(JsonDocument document) {
        List<TextString> found = new ArrayList<>();
        if (document.root() != null) {
            textStrings(document.root(), rootShapes(), false, null, found, 0);
        }
        return found;
    }

    private void textStrings(JsonNode node, List<Shape> shapes, boolean inText, String key, List<TextString> found,
                             int depth) {
        if (depth > 64) {
            return;
        }
        boolean text = inText || shapes.stream().anyMatch(JsonLanguageSupport::isText);
        switch (node) {
            case ObjectNode object -> {
                List<Shape> objects = objectShapes(shapes, object, false);
                for (Member member : object.members()) {
                    String name = member.key().value();
                    textStrings(member.value(), fields(objects, name), text, name, found, depth + 1);
                }
            }
            case ArrayNode array -> array.items().forEach(item -> textStrings(item, items(shapes), text, key, found,
                    depth + 1));
            case StringNode string -> {
                if (text && key != null && (ComponentReferences.namedSymbol(key) != null
                        || ComponentReferences.COMMAND.equals(key))) {
                    found.add(new TextString(key, string));
                }
            }
            default -> {
            }
        }
    }

    /** The objectives and storages the text components of {@code text} name, and what their click commands name. */
    @Override
    public List<SymbolUse> symbols(String text) {
        List<SymbolUse> uses = new ArrayList<>();
        if (!ComponentReferences.mayName(text)) {
            return uses;
        }
        for (TextString found : textStrings(parse(text))) {
            int start = found.valueStart();
            if (start < 0) {
                continue;
            }
            String value = found.string().value();
            SymbolUse use = ComponentReferences.symbolUse(found.key(), value, start, start + value.length());
            if (use != null) {
                uses.add(use);
            } else if (ComponentReferences.COMMAND.equals(found.key()) && value.indexOf('\n') < 0) {
                home.symbols(value).forEach(nested -> uses.add(nested.shift(start)));
            }
        }
        return uses;
    }

    /** A link inside a text component's string: an objective or storage, or what its click command names. */
    private Optional<DocumentLink> textLinkAt(JsonDocument document, int offset) {
        for (TextString found : textStrings(document)) {
            StringNode string = found.string();
            int start = found.valueStart();
            if (start < 0 || offset < start || offset >= string.end() - 1) {
                continue;
            }
            String value = string.value();
            SymbolUse use = ComponentReferences.symbolUse(found.key(), value, start, start + value.length());
            if (use != null) {
                return Optional.of(DocumentLink.symbol(use.start(), use.end(), use.key(), false));
            }
            if (ComponentReferences.COMMAND.equals(found.key()) && value.indexOf('\n') < 0) {
                return home.linkAt(value, offset - start).map(link -> link.shift(start));
            }
        }
        return Optional.empty();
    }

    /** Whether the value at the end of {@code path} is inside a text component. */
    private boolean inText(List<Step> path) {
        for (int i = 0; i < path.size(); i++) {
            if (shapesAt(path.subList(0, i), false).stream().anyMatch(JsonLanguageSupport::isText)) {
                return true;
            }
        }
        return false;
    }

    // ---- outline ----

    @Override
    public List<FoldRegion> folds(String text) {
        return JsonOutline.folds(parse(text), text);
    }

    @Override
    public List<Breadcrumb> breadcrumbs(String text, int offset) {
        return JsonOutline.breadcrumbs(parse(text), offset);
    }

    @Override
    public List<OutlineNode> outline(String text) {
        return JsonOutline.outline(parse(text), text);
    }

    // ---- links ----

    @Override
    public Optional<DocumentLink> linkAt(String text, int offset) {
        JsonDocument document = parse(text);
        List<Step> path = new ArrayList<>();
        StringNode string = document.root() == null ? null : stringAt(document.root(), offset, path);
        if (string == null) {
            return Optional.empty();
        }
        Optional<DocumentLink> inText = textLinkAt(document, offset);
        if (inText.isPresent()) {
            return inText;
        }
        // A text component's translation key: {"translate": "item.demo.wand"}, anywhere a text component goes.
        if (!path.isEmpty() && "translate".equals(path.getLast().key()) && !string.value().isBlank()) {
            return Optional.of(DocumentLink.translation(string.start(), string.end(), string.value()));
        }
        List<Shape> shapes = shapesAt(path, false);
        for (Shape shape : shapes) {
            Reference reference = shape.reference;
            if (reference == null) {
                continue;
            }
            String assetFolder = AssetKinds.folder(reference.id());
            if (assetFolder != null && assetFolder.contains("{")) {
                assetFolder = filledIn(assetFolder, path);
                if (assetFolder == null) {
                    continue;
                }
            }
            if (assetFolder != null && !string.value().startsWith("#")) {
                String normalized = RegistryData.normalize(string.value());
                Optional<String> asset = AssetKinds.qualified(assetFolder)
                        ? Optional.of(normalized.replaceFirst(":", "/")).filter(this::linksAsset)
                        : reference.extension()
                        ? Optional.of(normalized.replaceFirst(":", "/" + assetFolder + "/")).filter(this::linksAsset)
                        : linkedAsset(assetFolder, normalized);
                if (asset.isPresent()) {
                    return Optional.of(new DocumentLink(string.start(), string.end(), string.value(), asset.get(),
                            DocumentLink.Root.ASSETS));
                }
                continue;
            }
            String written = reference.tagIds() && !string.value().startsWith("#") ? "#" + string.value() : string.value();
            Optional<String> target = resources.layout().path(written, reference.id()).filter(this::linksData);
            if (target.isPresent()) {
                return Optional.of(new DocumentLink(string.start(), string.end(), string.value(), target.get()));
            }
        }
        String id = RegistryData.normalize(string.value());
        int colon = id.indexOf(':');
        if (!namesAssets(shapes) || colon == id.length() - 1 || string.value().startsWith("#")) {
            return Optional.empty();
        }
        // the folders the keys around the value suggest, innermost first: the first that has the file wins
        // ("particle" would be the particles folder, but in a model's "textures" it names a texture)
        for (AssetFolder folder : assetFolders(path)) {
            String asset = id.substring(0, colon) + "/" + folder.name() + "/" + id.substring(colon + 1)
                    + folder.extension();
            if (linksAsset(asset)) {
                return Optional.of(new DocumentLink(string.start(), string.end(), string.value(), asset,
                        DocumentLink.Root.ASSETS));
            }
        }
        return Optional.empty();
    }

    /**
     * Whether a link may point at the data file {@code dataPath}: one of the project's, else one of the vanilla data pack
     * (opened read-only from the game's jar).
     */
    private boolean linksData(String dataPath) {
        return project.contains(dataPath) || resources.contents().contains(dataPath);
    }

    /** Whether a link may point at the resource pack file {@code assetPath}: the project's, else the client jar's. */
    private boolean linksAsset(String assetPath) {
        return assets.contains(assetPath) || json.vanillaAssets().contains(assetPath);
    }

    /** The file {@code id} names in {@code folder} of the project's resource packs, else of the client jar. */
    private Optional<String> linkedAsset(String folder, String id) {
        Optional<String> own = assets.file(folder, id);
        return own.isPresent() ? own : json.vanillaAssets().file(folder, id);
    }

    /**
     * Whether a value may name a resource pack asset by its key: not where it must be a registry entry, and in a data
     * pack file only at positions vanilla uses (a guess from the key alone is too weak there).
     */
    private boolean namesAssets(List<Shape> shapes) {
        boolean strict = shapes.stream().anyMatch(shape -> shape.reference != null && shape.reference.strict());
        // what goes here is named otherwise: enum names (a select's "when" of charge_type) or a data pack kind's ids
        // (trim_material), never a file the enclosing key's name suggests. Registry ids may be learned by chance
        // ("item_model": "minecraft:stone" is an item too), so they do not count.
        boolean named = shapes.stream().anyMatch(shape -> shape.allowed != null
                || shape.reference != null && !shape.reference.registry() && !shape.reference.id().startsWith("mapper:")
                && AssetKinds.folder(shape.reference.id()) == null);
        return !strict && !named && (file == null || !shapes.isEmpty());
    }

    /** A folder below {@code assets/<namespace>/} and the extension of the files a reference names there. */
    record AssetFolder(String name, String extension) {
    }

    /** The resource pack folder that values of {@code key} name, if the project has files there ({@link AssetNames}). */
    AssetFolder assetFolder(String key) {
        return AssetNames.folder(assets, key).map(folder -> new AssetFolder(folder.name(), folder.extension()))
                .orElse(null);
    }

    /**
     * Every resource pack folder the value at the end of {@code path} may name, without repeats: by its key, then by
     * the keys around it, innermost first ({@code "textures": {"layer0": "demo:item/wand"}} names a texture). A model's
     * {@code parent} names a file of the folder the open file is in.
     */
    List<AssetFolder> assetFolders(List<Step> path) {
        List<AssetFolder> found = new ArrayList<>();
        for (int i = path.size() - 1; i >= 0; i--) {
            String key = path.get(i).key();
            if (key == null) {
                continue;
            }
            AssetFolder folder = key.equals("parent") && i == path.size() - 1 ? ownAssetFolder() : assetFolder(key);
            if (folder != null && !found.contains(folder)) {
                found.add(folder);
            }
        }
        return found;
    }

    /**
     * The texture variables a model's texture position may name ({@code "#all"}): at a face's {@code texture} or a value
     * of {@code textures}, those the open model writes (but for the string being written, and the key's own name) and
     * those of the vanilla models its {@code parent} chain reaches. Empty elsewhere and in other files.
     */
    private Set<String> textureVariables(Context context) {
        List<Step> steps = context.path();
        boolean texture = steps.size() == 2 && "textures".equals(steps.getFirst().key());
        boolean face = steps.size() >= 3 && "texture".equals(steps.getLast().key())
                && "faces".equals(steps.get(steps.size() - 3).key());
        if (!(texture || face) || AssetKinds.ofFile(path).filter("assets/models"::equals).isEmpty()) {
            return Set.of();
        }
        TextureVariables.Model own = TextureVariables.of(steps.getFirst().container(), context.node());
        Set<String> variables = new LinkedHashSet<>(own.variables());
        if (own.parent() != null) {
            variables.addAll(json.schema().textureVariables().inherited(own.parent()));
        }
        if (texture) {
            // a variable may be left to the models built on this one: any name models use
            variables.remove(steps.getLast().key());
            // vanilla writes "up": "#up" too: the variable is the children's to set
            variables.addAll(json.schema().textureVariables().names());
        }
        return variables;
    }

    /**
     * The criteria an advancement's {@code requirements[][]} may name: the keys of its own {@code criteria} (the game's
     * {@code AdvancementRequirements.validate}), which no codec spells out. Empty anywhere else.
     */
    private List<String> requiredCriteria(Context context) {
        List<Step> path = context.path();
        if (file == null || !ADVANCEMENT.equals(file.kind().id()) || path.size() != 3
                || !"requirements".equals(path.getFirst().key())
                || !(path.getFirst().container() instanceof ObjectNode advancement)
                || !(advancement.get("criteria") instanceof ObjectNode criteria)) {
            return List.of();
        }
        return criteria.members().stream().map(member -> member.key().value()).toList();
    }

    private static final String ADVANCEMENT = "minecraft:advancement";

    /**
     * The values a {@code select} item model's {@code cases[].when} compares the held block's state with, when it selects
     * on {@code minecraft:block_state}: the values of its {@code block_state_property} in any block
     * ({@code reports/blocks.json}). The property's codec reads any string, so only these say what fits.
     */
    private List<String> blockStateCaseValues(Context context) {
        List<Step> path = context.path();
        for (int i = path.size() - 1; i >= 0; i--) {
            Step step = path.get(i);
            if (!"cases".equals(step.key())) {
                continue;
            }
            boolean atWhen = i + 2 < path.size() && "when".equals(path.get(i + 2).key()) && path.size() - i <= 4;
            if (!atWhen || !(step.container() instanceof ObjectNode select)
                    || !(select.get("property") instanceof StringNode property)
                    || !RegistryData.normalize(property.value()).equals("minecraft:block_state")
                    || !(select.get("block_state_property") instanceof StringNode name)) {
                return List.of();
            }
            return json.blocks().anyBlock().getOrDefault(name.value(), List.of());
        }
        return List.of();
    }

    private AssetFolder ownAssetFolder() {
        if (path == null) {
            return null;
        }
        String normalized = path.replace('\\', '/');
        int assetsAt = normalized.lastIndexOf("/assets/");
        if (assetsAt < 0) {
            return null;
        }
        String[] parts = normalized.substring(assetsAt + "/assets/".length()).split("/");
        if (parts.length < 3) {
            return null;
        }
        String name = parts[parts.length - 1];
        String extension = name.lastIndexOf('.') < 0 ? "" : name.substring(name.lastIndexOf('.'));
        return assets.ids(parts[1], extension).isEmpty() ? null : new AssetFolder(parts[1], extension);
    }

    /** The string value (not a key) covering {@code offset}, filling {@code path} with the steps to it. */
    private static StringNode stringAt(JsonNode node, int offset, List<Step> path) {
        switch (node) {
            case ObjectNode object -> {
                for (Member member : object.members()) {
                    JsonNode value = member.value();
                    if (value != null && offset >= value.start() && offset < value.end()) {
                        path.add(new Step(object, member.key().value()));
                        return stringAt(value, offset, path);
                    }
                }
                return null;
            }
            case ArrayNode array -> {
                for (JsonNode item : array.items()) {
                    if (offset >= item.start() && offset < item.end()) {
                        path.add(new Step(array, null));
                        return stringAt(item, offset, path);
                    }
                }
                return null;
            }
            case StringNode string -> {
                return string.quoted() ? string : null;
            }
            default -> {
                return null;
            }
        }
    }

    // ---- schema navigation ----

    private List<Shape> rootShapes() {
        return root == null ? List.of() : List.of(root);
    }

    /**
     * The shapes of the value at the end of {@code path}.
     *
     * @param typeValue whether that value is the type of its object: then every type is offered, not only its own
     */
    List<Shape> shapesAt(List<Step> path, boolean typeValue) {
        List<Shape> shapes = rootShapes();
        for (int i = 0; i < path.size(); i++) {
            Step step = path.get(i);
            if (step.container() instanceof ObjectNode object) {
                // the type value itself: by the usual type keys, or the key this position's codec dispatches on
                boolean ignoreType = typeValue && i == path.size() - 1
                        || shapes.stream().anyMatch(shape -> step.key().equals(shape.dispatchKey()));
                shapes = fields(objectShapes(shapes, object, ignoreType), step.key());
            } else {
                shapes = items(shapes);
            }
        }
        return shapes;
    }

    /**
     * The shapes that describe {@code object}: the variant of its type where known (at its position, or anywhere when
     * its position is unknown or never had that type), otherwise every variant. A position whose codec dispatches on
     * another key ({@code "action"} of a click event) finds the variant by that key; one where the object names no type
     * yet also offers the types of its table whose fields hold every key written that some type has.
     */
    private List<Shape> objectShapes(List<Shape> shapes, ObjectNode object, boolean ignoreType) {
        String variant = ignoreType ? null : Discriminators.of(object);
        List<Shape> result = new ArrayList<>();
        if (variant != null) {
            for (Shape shape : shapes) {
                Shape match = variantAt(shape, variant);
                if (match != null) {
                    result.add(match);
                }
            }
            if (result.isEmpty()) {
                result.addAll(json.schema().variants(variant));
            }
            if (!result.isEmpty()) {
                return inlinedVariants(result, object);
            }
        }
        for (Shape shape : shapes) {
            String own = ignoreType ? null : dispatchedVariant(shape, object);
            Shape match = own == null ? null : variantAt(shape, own);
            if (match != null) {
                result.add(match);
                continue;
            }
            result.add(shape);
            result.addAll(shape.variants().values());
            result.addAll(inferredVariants(shape, object));
        }
        return inlinedVariants(result, object);
    }

    /**
     * Adds, for each shape whose codec inlines a dispatch ({@code select} model's {@code "property"}), the variant the
     * object names by that key: its fields ({@code cases} of that property's values) come from that variant.
     */
    private List<Shape> inlinedVariants(List<Shape> shapes, ObjectNode object) {
        List<Shape> result = null;
        for (Shape shape : shapes) {
            String own = dispatchedVariant(shape, object);
            if (own == null || Discriminators.keyOf(own).equals(Discriminators.keyOf(object))) {
                continue;
            }
            Shape inlined = variantAt(shape, own);
            if (inlined != null && !shapes.contains(inlined)) {
                if (result == null) {
                    result = new ArrayList<>(shapes);
                }
                result.add(inlined);
            }
        }
        return result == null ? shapes : result;
    }

    /** The variant key of {@code object} by the key {@code shape}'s codec dispatches on, or null. */
    private static String dispatchedVariant(Shape shape, ObjectNode object) {
        return shape.dispatchKey() != null && object.get(shape.dispatchKey()) instanceof StringNode type
                && !type.value().isEmpty() ? Discriminators.variantKey(shape.dispatchKey(), type.value()) : null;
    }

    /**
     * For an object at a dispatching position that names no type: the types of the table whose fields hold every key
     * written that some type has (all of them before any is written). Keys no type has (being typed, misspelled) are
     * left out of the choice.
     */
    private List<Shape> inferredVariants(Shape shape, ObjectNode object) {
        if (shape.dispatchRegistry() == null || object.get(shape.dispatchKey()) instanceof StringNode) {
            return List.of();
        }
        Map<String, Shape> table = json.schema().tables().get(shape.dispatchRegistry());
        if (table == null) {
            return List.of();
        }
        Set<String> known = new HashSet<>();
        table.values().forEach(type -> known.addAll(type.fields().keySet()));
        List<String> written = new ArrayList<>();
        for (JsonNode.Member member : object.members()) {
            String key = member.key().value();
            if (!key.equals(shape.dispatchKey()) && known.contains(key)) {
                written.add(key);
            }
        }
        return table.values().stream().filter(type -> type.fields().keySet().containsAll(written)).toList();
    }

    /**
     * The variant {@code variantKey} ({@code type=minecraft:add}) of objects at {@code shape}: learned there, or from the
     * variant table of the type registry the game's codec dispatches on there. Null when the position does not know it.
     */
    private Shape variantAt(Shape shape, String variantKey) {
        Shape learned = shape.variants().get(variantKey);
        if (learned != null || shape.dispatchRegistry() == null
                || !Discriminators.keyOf(variantKey).equals(shape.dispatchKey())) {
            return learned;
        }
        return json.schema().variant(shape.dispatchRegistry(), Discriminators.valueOf(variantKey));
    }

    /**
     * Whether describing {@code object} borrows its type's shape from other positions: its position knows neither the
     * type nor which registry types come from there, and another position has that type. A position whose codec dispatches on that key knows every type, so
     * an unknown one there is a mistake, not a reason to borrow.
     */
    private boolean borrowed(List<Shape> shapes, ObjectNode object) {
        String variant = Discriminators.of(object);
        return variant != null && shapes.stream().allMatch(shape -> variantAt(shape, variant) == null
                && !Discriminators.keyOf(variant).equals(shape.dispatchKey()))
                && !json.schema().variants(variant).isEmpty();
    }

    private static List<Shape> fields(List<Shape> objects, String key) {
        List<Shape> result = new ArrayList<>();
        for (Shape object : objects) {
            Shape field = object.fields().get(key);
            if (field == null) {
                field = object.fields().get(componentKey(key));
            }
            if (field == null) {
                field = object.any();
            }
            if (field != null) {
                result.add(field);
            }
        }
        return result;
    }

    private static List<Shape> items(List<Shape> shapes) {
        List<Shape> result = new ArrayList<>();
        for (Shape shape : shapes) {
            if (shape.items() != null) {
                result.add(shape.items());
            }
        }
        return result;
    }

    // ---- helpers ----

    private JsonDocument parse(String text) {
        Parsed last = parsed;
        if (last != null && last.text().equals(text)) {
            return last.document();
        }
        JsonDocument document = JsonDocument.parse(text);
        parsed = new Parsed(text, document);
        return document;
    }

    private static int[] lineStarts(String text) {
        int[] starts = new int[16];
        int count = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                if (count == starts.length) {
                    starts = Arrays.copyOf(starts, count * 2);
                }
                starts[count++] = i + 1;
            }
        }
        return Arrays.copyOf(starts, count);
    }

    private static Diagnostic diagnostic(int[] lineStarts, int start, int end, String message,
                                         Diagnostic.Severity severity) {
        int line = Arrays.binarySearch(lineStarts, start);
        line = line >= 0 ? line : -line - 2;
        return new Diagnostic(line, start, end, message, severity);
    }
}
