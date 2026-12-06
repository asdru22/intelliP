package com.asdrucorp.intellip.language.json;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Makes equal shapes one shape. Learning copies whole subtrees into many positions (every {@code components} field gets
 * every item component, every item predicate every component predicate type, every entity predicate its sub predicates),
 * which made up most of a learned schema. Interning turns those copies into one shared subtree, so the tree becomes a
 * graph without cycles. Shapes are read-only once built, so sharing is invisible to readers.
 *
 * <p>Two shapes are equal when everything a reader or {@link JsonSchemaCodec} sees is equal and their children are the
 * same shapes; children are interned first, so comparing them by identity is enough.
 */
final class ShapeInterner {

    private record Key(int count, int types, List<String> strings, boolean manyStrings, boolean defaults,
                       Map<String, Shape> fields, Map<String, Shape> variants, Shape items, Shape any,
                       Reference reference, String dispatchKey, String dispatchRegistry, NumberRange range,
                       List<String> allowed) {
    }

    private final Map<Key, Shape> canonical = new HashMap<>();
    private final Map<Shape, Shape> done = new IdentityHashMap<>();

    private ShapeInterner() {
    }

    /** Interns every shape below {@code roots} and {@code tables}, replacing their values in place. */
    static void intern(Map<String, Shape> roots, Map<String, Map<String, Shape>> tables) {
        ShapeInterner interner = new ShapeInterner();
        roots.replaceAll((kind, shape) -> interner.intern(shape));
        tables.values().forEach(types -> types.replaceAll((type, shape) -> interner.intern(shape)));
    }

    private Shape intern(Shape shape) {
        Shape known = done.get(shape);
        if (known != null) {
            return known;
        }
        if (shape.fields != null) {
            shape.fields.replaceAll((key, field) -> intern(field));
        }
        if (shape.variants != null) {
            shape.variants.replaceAll((key, variant) -> intern(variant));
        }
        if (shape.items != null) {
            shape.items = intern(shape.items);
        }
        if (shape.any != null) {
            shape.any = intern(shape.any);
        }
        Key key = new Key(shape.count, shape.types, shape.strings == null ? null : List.copyOf(shape.strings),
                shape.manyStrings, shape.defaults, shape.fields, shape.variants, shape.items, shape.any,
                shape.reference, shape.dispatchKey, shape.dispatchRegistry, shape.range, shape.allowed);
        Shape result = canonical.putIfAbsent(key, shape);
        result = result == null ? shape : result;
        done.put(shape, result);
        return result;
    }
}
