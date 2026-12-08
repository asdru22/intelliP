package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.json.JsonNode.ObjectNode;
import com.asdrucorp.intellip.language.json.JsonNode.StringNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which {@link Shape}s describe a position of a JSON file: the file's root shape (learned from vanilla files and codecs,
 * or the fixed tag format), followed down a path of keys and array items, with objects narrowed to the variant their
 * type names. Shared by diagnostics, completion and links.
 */
final class JsonShapeResolver {

    /** One step from a value to a value inside it: a key of an object, or the items of an array ({@code key} null). */
    record Step(JsonNode container, String key) {
    }

    private final JsonResources json;
    private final Shape root;

    JsonShapeResolver(JsonResources json, Shape root) {
        this.json = json;
        this.root = root;
    }

    /** The shapes of the file at {@code path}: its data pack kind's root, a tag's format, or its asset kind's root. */
    static JsonShapeResolver forFile(JsonResources json, String path, DataPackLayout.ResourceFile file) {
        Shape root = file != null ? (file.tag() ? tagShape(json, file.kind().id()) : json.schema().root(file.kind().id()))
                : AssetKinds.ofFile(path).map(kind -> json.schema().root(kind)).orElse(null);
        return new JsonShapeResolver(json, root);
    }

    /**
     * Tags are not learned from vanilla: every tag has the same documented format, {@code {"replace": bool, "values":
     * [id | "#tag" | {"id": …, "required": bool}]}}, whose ids are of the kind the tag's folder names.
     */
    private static Shape tagShape(JsonResources json, String kind) {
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

    List<Shape> rootShapes() {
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
    List<Shape> objectShapes(List<Shape> shapes, ObjectNode object, boolean ignoreType) {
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
     * type nor which registry types come from there, and another position has that type. A position whose codec
     * dispatches on that key knows every type, so an unknown one there is a mistake, not a reason to borrow.
     */
    boolean borrowed(List<Shape> shapes, ObjectNode object) {
        String variant = Discriminators.of(object);
        return variant != null && shapes.stream().allMatch(shape -> variantAt(shape, variant) == null
                && !Discriminators.keyOf(variant).equals(shape.dispatchKey()))
                && !json.schema().variants(variant).isEmpty();
    }

    /** Whether the value at the end of {@code path} is inside a text component. */
    boolean inText(List<Step> path) {
        for (int i = 0; i < path.size(); i++) {
            if (shapesAt(path.subList(0, i), false).stream().anyMatch(JsonShapeResolver::isText)) {
                return true;
            }
        }
        return false;
    }

    /** Whether objects at {@code shape} are text components or their events. */
    static boolean isText(Shape shape) {
        String table = shape.dispatchRegistry();
        return table != null && (table.equals(CodecType.TEXT_TABLE) || table.startsWith(CodecType.TEXT_TABLE + "/"));
    }

    /** The shapes of the member {@code key} of objects described by {@code objects}. */
    static List<Shape> fields(List<Shape> objects, String key) {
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

    /** The shapes of the items of arrays described by {@code shapes}. */
    static List<Shape> items(List<Shape> shapes) {
        List<Shape> result = new ArrayList<>();
        for (Shape shape : shapes) {
            if (shape.items() != null) {
                result.add(shape.items());
            }
        }
        return result;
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
}
