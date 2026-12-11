package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.BlockStates;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.LanguageContext;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.Typos;
import com.asdrucorp.intellip.language.json.JsonNode.ArrayNode;
import com.asdrucorp.intellip.language.json.JsonNode.Member;
import com.asdrucorp.intellip.language.json.JsonNode.ObjectNode;
import com.asdrucorp.intellip.language.json.JsonNode.StringNode;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolKind;
import com.asdrucorp.intellip.language.symbol.SymbolUse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import static com.asdrucorp.intellip.language.json.JsonShapeResolver.fields;
import static com.asdrucorp.intellip.language.json.JsonShapeResolver.items;

/**
 * What is wrong in a JSON file: strict syntax errors ({@link JsonDocument}), duplicate keys, strings that should be an
 * entry of a registry but are not (with a "did you mean"), names and numbers the codec does not take, block states,
 * keys an older version read, and objectives the project never creates.
 */
final class JsonDiagnostics {

    private final JsonShapeResolver shapes;
    private final JsonResources json;
    private final ProjectSymbols project;
    private final LanguageContext context;
    private final JsonDocumentCache documents;
    private final Function<String, List<SymbolUse>> symbols;

    /**
     * @param context gives the version's schemas and the project's symbols, for objectives never created
     * @param symbols the symbols a text names (its text components' objectives)
     */
    JsonDiagnostics(JsonShapeResolver shapes, LanguageContext context, JsonDocumentCache documents,
                    Function<String, List<SymbolUse>> symbols) {
        this.shapes = shapes;
        this.json = context.json();
        this.project = context.symbols();
        this.context = context;
        this.documents = documents;
        this.symbols = symbols;
    }

    List<Diagnostic> diagnose(String text) {
        JsonDocument document = documents.parse(text);
        int[] lineStarts = lineStarts(text);
        List<Diagnostic> diagnostics = new ArrayList<>();
        for (JsonDocument.Problem problem : document.problems()) {
            diagnostics.add(diagnostic(lineStarts, problem.start(), problem.end(), problem.message(),
                    Diagnostic.Severity.ERROR));
        }
        if (document.root() != null) {
            check(text, document.root(), shapes.rootShapes(), true, lineStarts, diagnostics);
        }
        if (project.indexed()) {
            for (SymbolUse use : symbols.apply(text)) {
                if (use.key().kind() == SymbolKind.OBJECTIVE && !use.definition()
                        && !project.isDefined(SymbolKind.OBJECTIVE, use.key().name())) {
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
     * What the schema finds wrong in SNBT written inline, at offsets of {@code snbt}: ids that name no registry entry,
     * names and numbers the codec does not take, duplicate keys, block states. All warnings, like those of JSON files;
     * syntax is the SNBT parser's business.
     */
    List<Diagnostic> diagnoseSnbt(String snbt) {
        SnbtAsJson converted = SnbtAsJson.of(snbt);
        JsonDocument document = JsonDocument.parse(converted.text());
        if (document.root() == null) {
            return List.of();
        }
        List<Diagnostic> found = new ArrayList<>();
        check(converted.text(), document.root(), shapes.rootShapes(), true, new int[]{0}, found);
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
     * @param known whether {@code at} describe this very position; shapes borrowed from another position (an object
     *              whose type its position does not know, looked up anywhere) never warn
     */
    private void check(String text, JsonNode node, List<Shape> at, boolean known, int[] lineStarts,
                       List<Diagnostic> diagnostics) {
        switch (node) {
            case ObjectNode object -> {
                List<Shape> objects = shapes.objectShapes(at, object, false);
                boolean stillKnown = known && !shapes.borrowed(at, object);
                Set<String> seen = new HashSet<>();
                for (Member member : object.members()) {
                    StringNode key = member.key();
                    if (!seen.add(key.value())) {
                        diagnostics.add(diagnostic(lineStarts, key.start(), key.end(),
                                "Duplicate key '" + key.value() + "'", Diagnostic.Severity.WARNING));
                    }
                    if (member.value() instanceof ObjectNode states) {
                        BlockProperties props = BlockProperties.at(json.blocks(), object, key.value());
                        if (props != null) {
                            checkBlockStates(states, props, lineStarts, diagnostics);
                        }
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
                List<Shape> items = items(at);
                for (JsonNode item : array.items()) {
                    check(text, item, items, known, lineStarts, diagnostics);
                }
            }
            case StringNode string -> {
                if (known) {
                    checkReference(string, at, lineStarts, diagnostics);
                    checkFunction(string, at, lineStarts, diagnostics);
                    checkName(string, at, lineStarts, diagnostics);
                }
            }
            case JsonNode.NumberNode number -> {
                if (known) {
                    checkRange(text.substring(number.start(), number.end()), number, at, lineStarts, diagnostics);
                }
            }
            default -> {
            }
        }
    }

    /** Warns about a property the block does not have and about a value the property does not take. */
    private static void checkBlockStates(ObjectNode states, BlockProperties props, int[] lineStarts,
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
    private void checkReference(StringNode string, List<Shape> at, int[] lineStarts, List<Diagnostic> diagnostics) {
        if (at.isEmpty() || string.value().isEmpty() || string.value().startsWith("#")) {
            return;
        }
        Reference reference = at.getFirst().reference;
        for (Shape shape : at) {
            Reference other = shape.reference;
            if (other == null || !other.strict() || !other.registry() || !other.id().equals(reference.id())) {
                return;
            }
        }
        String id = RegistryData.normalize(string.value());
        if (json.isEntry(reference.id(), id)) {
            return;
        }
        String message = "Unknown " + reference.shortName() + " '" + string.value() + "'"
                + Typos.hint(id, json.entries(reference.id()));
        diagnostics.add(diagnostic(lineStarts, string.start(), string.end(), message, Diagnostic.Severity.WARNING));
    }

    /**
     * Warns about a function the position names that neither the project nor the game has: the game loads the file,
     * but logs and skips the call when it runs ({@code CacheableFunction}).
     */
    private void checkFunction(StringNode string, List<Shape> at, int[] lineStarts, List<Diagnostic> diagnostics) {
        if (at.isEmpty() || string.value().isEmpty()) {
            return;
        }
        for (Shape shape : at) {
            Reference reference = shape.reference;
            if (reference == null || reference.registry() || !DataPackLayout.FUNCTION.equals(reference.id())) {
                return;
            }
        }
        if (context.isMissingDataFile(string.value(), DataPackLayout.FUNCTION)) {
            diagnostics.add(diagnostic(lineStarts, string.start(), string.end(), (string.value().startsWith("#")
                    ? "Unknown function tag '" : "Unknown function '") + string.value() + "'",
                    Diagnostic.Severity.WARNING));
        }
    }

    /** Warns about a number outside the range every shape at its position gives. */
    private static void checkRange(String written, JsonNode number, List<Shape> at, int[] lineStarts,
                                   List<Diagnostic> diagnostics) {
        NumberRange range = commonRange(at);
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
    private static NumberRange commonRange(List<Shape> at) {
        NumberRange range = null;
        for (Shape shape : at) {
            if (shape.range == null || (range != null && !range.equals(shape.range))) {
                return null;
            }
            range = shape.range;
        }
        return range;
    }

    /** Warns about a string that is none of the names every shape at its position allows (an enum's names). */
    private static void checkName(StringNode string, List<Shape> at, int[] lineStarts,
                                  List<Diagnostic> diagnostics) {
        if (at.isEmpty()) {
            return;
        }
        Set<String> allowed = new LinkedHashSet<>();
        for (Shape shape : at) {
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
