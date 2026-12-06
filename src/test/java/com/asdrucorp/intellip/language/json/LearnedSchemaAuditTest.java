package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.RegistryData;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Audits the schema the IDE learned from the real game ({@code ~/.intellip/minecraft/<version>/vanilla-json-schema.json}),
 * to catch what the small stand-ins cannot: a position that the game defines through a registry but that the editor
 * offers nothing at. Skipped where the IDE never learned a version (CI, a fresh checkout) or learned it with an older
 * format; the IDE rewrites the cache on its next start.
 *
 * <p>Add a check here whenever a "registry-defined option is not picked up" bug is fixed, so the class of bug stays shut.
 */
class LearnedSchemaAuditTest {

    /** Registries whose entries are the keys of a map (components, component predicates, entity sub predicates). */
    private static final Set<String> KEY_REGISTRIES = Set.of("minecraft:data_component_type",
            "minecraft:data_component_predicate_type", "minecraft:entity_sub_predicate_type");
    /** Fields that really hold one id of such a registry (components to hide or copy, the component or predicate type a property reads). */
    private static final Set<String> SINGLE_ID_FIELDS = Set.of("exclude", "component", "include", "predicate",
            // tooltip_display: a list of the components to hide
            "hidden_components");

    @Test
    void everyPositionThatHoldsDataComponentsKnowsThem() throws IOException {
        for (JsonSchema schema : learnedSchemas()) {
            List<String> bare = new ArrayList<>();
            walk(schema, (path, name, shape) -> {
                if (name.equals("components") && !(shape.has(Shape.OBJECT) && shape.fields().size() > 10)) {
                    bare.add(path);
                }
            }, true);
            assertThat(bare).as("components objects with no component keys").isEmpty();
        }
    }

    /**
     * Every position that holds data components offers every component the game registers, not only those some item
     * has by default ({@code custom_name}, {@code custom_data}, {@code unbreakable} are on no item by default).
     */
    @Test
    void everyComponentsPositionOffersEveryRegisteredComponent() throws IOException {
        Path cache = Path.of(System.getProperty("user.home"), ".intellip", "minecraft");
        assumeTrue(Files.isDirectory(cache), "no learned versions");
        int audited = 0;
        try (Stream<Path> versions = Files.list(cache)) {
            for (Path version : versions.toList()) {
                Optional<JsonSchema> schema = read(version.resolve("vanilla-json-schema.json"));
                Path report = version.resolve("generated/reports/registries.json");
                if (schema.isEmpty() || !Files.isRegularFile(report)) {
                    continue;
                }
                List<String> registered;
                try (Reader reader = Files.newBufferedReader(report, StandardCharsets.UTF_8)) {
                    registered = RegistryData.fromReport(JsonParser.parseReader(reader).getAsJsonObject())
                            .entries("minecraft:data_component_type");
                }
                List<String> lacking = new ArrayList<>();
                walk(schema.get(), (path, name, shape) -> {
                    // the walk hands a map's values and an array's elements their parent's name: only the field itself
                    if ((path.endsWith("/components") || path.endsWith("/minecraft:components")) && shape.has(Shape.OBJECT)
                            && !shape.fields().keySet().containsAll(registered)) {
                        List<String> missing = new ArrayList<>(registered);
                        missing.removeAll(shape.fields().keySet());
                        lacking.add(path + " lacks " + missing.size() + " " + missing.stream().limit(3).toList());
                    }
                }, false);
                assertThat(lacking).as("components positions missing registered components in " + version).isEmpty();
                audited++;
            }
        }
        assumeTrue(audited > 0, "no learned schema with its registries");
    }

    private static Optional<JsonSchema> read(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return JsonSchemaCodec.read(reader);
        }
    }

    /**
     * A map keyed by the entries of a registry that the editor reads as a single id: the codec said "keyed by registry R",
     * the schema kept only "a string of R", and nothing is offered inside. Every such position needs its entries.
     */
    @Test
    void noRegistryKeyedMapIsLeftBare() throws IOException {
        for (JsonSchema schema : learnedSchemas()) {
            List<String> bare = new ArrayList<>();
            walk(schema, (path, name, shape) -> {
                Reference reference = shape.reference();
                if (shape.count() == 0 && shape.types() == Shape.STRING && reference != null
                        && KEY_REGISTRIES.contains(reference.id()) && !SINGLE_ID_FIELDS.contains(name)) {
                    bare.add(path + " -> " + reference.id());
                }
            }, false);
            assertThat(bare).as("positions keyed by a registry that offer none of its entries").isEmpty();
        }
    }

    private interface Visitor {
        void visit(String path, String name, Shape shape);
    }

    /** Visits every field below every root and variant table; {@code intoComponents} also looks inside component values. */
    private static void walk(JsonSchema schema, Visitor visitor, boolean intoComponents) {
        Set<Shape> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        schema.roots().forEach((kind, root) -> walk(root, kind, "", visitor, seen, intoComponents));
        schema.tables().forEach((registry, types) -> types.forEach((id, shape) ->
                walk(shape, registry + "/" + id, "", visitor, seen, intoComponents)));
    }

    private static void walk(Shape shape, String path, String name, Visitor visitor, Set<Shape> seen, boolean intoComponents) {
        if (!seen.add(shape)) {
            return;
        }
        visitor.visit(path, name, shape);
        if (name.equals("components") && intoComponents) {
            return;
        }
        shape.fields().forEach((key, field) -> walk(field, path + "/" + key, key, visitor, seen, intoComponents));
        shape.variants().forEach((key, variant) -> walk(variant, path + "/" + key, name, visitor, seen, intoComponents));
        if (shape.items() != null) {
            walk(shape.items(), path + "[]", name, visitor, seen, intoComponents);
        }
        if (shape.any() != null) {
            walk(shape.any(), path + "/*", name, visitor, seen, intoComponents);
        }
    }

    private static List<JsonSchema> learnedSchemas() throws IOException {
        Path cache = Path.of(System.getProperty("user.home"), ".intellip", "minecraft");
        assumeTrue(Files.isDirectory(cache), "no learned versions");
        List<JsonSchema> schemas = new ArrayList<>();
        try (Stream<Path> versions = Files.list(cache)) {
            for (Path version : versions.toList()) {
                Path file = version.resolve("vanilla-json-schema.json");
                if (Files.isRegularFile(file)) {
                    try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                        Optional<JsonSchema> schema = JsonSchemaCodec.read(reader);
                        schema.ifPresent(schemas::add);
                    }
                }
            }
        }
        assumeTrue(!schemas.isEmpty(), "no learned schema in the current format");
        return schemas;
    }
}
