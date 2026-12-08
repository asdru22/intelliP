package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.CompletionItem;
import com.asdrucorp.intellip.language.CompletionResult;
import com.asdrucorp.intellip.language.DataPackContents;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.component.ComponentReferences;
import com.asdrucorp.intellip.language.json.JsonNode.ArrayNode;
import com.asdrucorp.intellip.language.json.JsonNode.LiteralNode;
import com.asdrucorp.intellip.language.json.JsonNode.Member;
import com.asdrucorp.intellip.language.json.JsonNode.ObjectNode;
import com.asdrucorp.intellip.language.json.JsonNode.StringNode;
import com.asdrucorp.intellip.language.json.JsonShapeResolver.Step;
import com.asdrucorp.intellip.language.symbol.SymbolKind;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static com.asdrucorp.intellip.language.json.JsonShapeResolver.componentKey;

/**
 * Completion in a JSON file: the keys and values its schema has at the caret ({@link JsonSchema}: every recipe
 * serializer for a recipe's {@code type}, every item for a loot entry's {@code name}, the project's own functions in a
 * function tag), block states, resource pack files, texture variables, an advancement's criteria and translation keys.
 */
final class JsonCompletion {

    /** At most this many whole state strings are offered; past it, one {@code property=value} at a time. */
    private static final int MAX_STATE_STRINGS = 1024;

    /** A key SNBT reads without quotes. */
    private static final Pattern SNBT_WORD = Pattern.compile("[A-Za-z0-9._+-]+");

    private static final String ADVANCEMENT = "minecraft:advancement";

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

    private final JsonShapeResolver shapes;
    private final JsonResources json;
    private final DataResources resources;
    private final DataPackContents assets;
    private final JsonAssetFolders folders;
    private final LanguageSupport home;
    private final JsonDocumentCache documents;
    private final String path;
    private final DataPackLayout.ResourceFile file;

    /**
     * @param resources the version's resources plus the project's: what completion suggests
     * @param assets    the project's resource pack files, relative to {@code assets/}
     * @param home      gives the project's symbols (objectives, translation keys)
     * @param path      the open file's path
     * @param file      what the file is in its data pack, or null
     */
    JsonCompletion(JsonShapeResolver shapes, JsonResources json, DataResources resources, DataPackContents assets,
                   JsonAssetFolders folders, LanguageSupport home, JsonDocumentCache documents, String path,
                   DataPackLayout.ResourceFile file) {
        this.shapes = shapes;
        this.json = json;
        this.resources = resources;
        this.assets = assets;
        this.folders = folders;
        this.home = home;
        this.documents = documents;
        this.path = path;
        this.file = file;
    }

    CompletionResult complete(String text, int caret) {
        JsonDocument document = documents.parse(text);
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
     * Completion in SNBT ({@code {function:"set_count", count:}}) by the schema: the SNBT is read as the tolerant JSON
     * parser reads it (bare keys and words), single quotes as double ones. Keys are inserted the SNBT way
     * ({@code count:}), string values keep the quote typed before them.
     */
    CompletionResult completeSnbt(String snbt, int caret) {
        SnbtAsJson converted = SnbtAsJson.of(snbt.substring(0, caret));
        CompletionResult result = complete(converted.text(), converted.text().length());
        int start = converted.back()[result.replaceStart()];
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
        items.addAll(containerItems(converted.text()));
        return new CompletionResult(start, items);
    }

    /**
     * {@code {} and {@code [} where a value goes and nothing is typed yet ({@code [}, {@code count:}), when the schema
     * takes a compound or list there: the SNBT way to start one, as an argument's empty value offers {@code {}.
     */
    private List<CompletionItem> containerItems(String text) {
        JsonDocument document = documents.parse(text);
        Context context = document.root() == null ? null : locate(document.root(), text.length(), List.of());
        if (context == null || context.key() || context.node() != null || !expectsInput(text, text.length(), context)) {
            return List.of();
        }
        int types = 0;
        for (Shape shape : shapes.shapesAt(context.path(), false)) {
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

    // ---- block states ----

    /** Property names or values inside the block states of a block, or null when the caret is not in one. */
    private List<CompletionItem> blockStateItems(Context context, String typed, boolean quoted, boolean closed) {
        List<Step> steps = context.path();
        if (context.key() && steps.size() == 1 && "variants".equals(steps.getFirst().key())) {
            List<CompletionItem> variants = variantKeyItems(context, typed, quoted, closed);
            if (variants != null) {
                return variants;
            }
        }
        // a key: the path ends at the states object; a value: it ends at the states' member
        int statesStep = context.key() ? steps.size() - 1 : steps.size() - 2;
        if (statesStep < 0 || !(steps.get(statesStep).container() instanceof ObjectNode parent)
                || steps.get(statesStep).key() == null || context.object() == null) {
            return null;
        }
        BlockProperties props = BlockProperties.at(json.blocks(), parent, steps.get(statesStep).key());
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
            for (String value : props.allowed().getOrDefault(steps.getLast().key(), List.of())) {
                addValue(values, value, "block state", typed, quoted, closed);
            }
            items.addAll(values.values());
        }
        items.sort(Comparator.comparing(CompletionItem::label, String.CASE_INSENSITIVE_ORDER));
        return items;
    }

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

    // ---- keys ----

    private List<CompletionItem> keyItems(Context context, String typed, boolean quoted, boolean closed) {
        List<Shape> positions = shapes.shapesAt(context.path(), false);
        List<Shape> objects = shapes.objectShapes(positions, context.object(), false);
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

    // ---- values ----

    private List<CompletionItem> valueItems(Context context, String typed, boolean quoted, boolean closed) {
        Step last = context.path().getLast();
        boolean typeValue = context.object() != null && last.key() != null
                && last.key().equals(Discriminators.keyOf(context.object()));
        List<Shape> at = shapes.shapesAt(context.path(), typeValue);
        Set<Reference> references = new LinkedHashSet<>();
        Set<String> strings = new LinkedHashSet<>();
        boolean booleans = false;
        // the names a codec reads (an enum) are all there is: strings vanilla wrote at the same path for other types
        // (a select's "when" under every property) are left out then
        boolean enumerated = at.stream().anyMatch(shape -> shape.reference == null && shape.allowed != null);
        for (Shape shape : at) {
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
                assetFolder = JsonAssetFolders.filledIn(assetFolder, context.path());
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
        List<AssetNames.Folder> around = folders.namedAt(at) ? folders.around(context.path()) : List.of();
        for (AssetNames.Folder guessed : around) {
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
        if (references.isEmpty() && (around.isEmpty() || !fileLike)) {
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
        if (ComponentReferences.TRANSLATE.equals(last.key()) && shapes.inText(context.path())) {
            for (String key : home.projectSymbols().translations()) {
                addValue(items, key, "translation key", typed, quoted, closed);
            }
            for (String key : json.translationKeys()) {
                addValue(items, key, "translation key", typed, quoted, closed);
            }
        }
        SymbolKind symbol = last.key() == null ? null : ComponentReferences.namedSymbol(last.key());
        if (symbol != null && shapes.inText(context.path())) {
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
        List<Step> steps = context.path();
        if (file == null || !ADVANCEMENT.equals(file.kind().id()) || steps.size() != 3
                || !"requirements".equals(steps.getFirst().key())
                || !(steps.getFirst().container() instanceof ObjectNode advancement)
                || !(advancement.get("criteria") instanceof ObjectNode criteria)) {
            return List.of();
        }
        return criteria.members().stream().map(member -> member.key().value()).toList();
    }

    /**
     * The values a {@code select} item model's {@code cases[].when} compares the held block's state with, when it selects
     * on {@code minecraft:block_state}: the values of its {@code block_state_property} in any block
     * ({@code reports/blocks.json}). The property's codec reads any string, so only these say what fits.
     */
    private List<String> blockStateCaseValues(Context context) {
        List<Step> steps = context.path();
        for (int i = steps.size() - 1; i >= 0; i--) {
            Step step = steps.get(i);
            if (!"cases".equals(step.key())) {
                continue;
            }
            boolean atWhen = i + 2 < steps.size() && "when".equals(steps.get(i + 2).key()) && steps.size() - i <= 4;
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

    // ---- caret position ----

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
}
