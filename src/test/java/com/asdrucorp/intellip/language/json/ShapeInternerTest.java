package com.asdrucorp.intellip.language.json;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ShapeInternerTest {

    /** A components map as learning copies it into each position: an object with a named text field. */
    private static Shape components() {
        Shape shape = Shape.of(Shape.OBJECT);
        shape.count = 3;
        Shape name = shape.field("minecraft:custom_name");
        name.types = Shape.STRING;
        name.addString("hello");
        Shape model = shape.field("minecraft:item_model");
        model.dispatchKey = "type";
        model.dispatchRegistry = "mapper:item_models";
        return shape;
    }

    private static Map<String, Shape> roots() {
        Shape recipe = Shape.of(Shape.OBJECT);
        recipe.field("result").field("components").mergeFrom(components());
        Shape lootTable = Shape.of(Shape.OBJECT);
        lootTable.field("functions").elements().field("components").mergeFrom(components());
        // the same keys, but another count: not the same shape
        Shape other = lootTable.field("other");
        other.mergeFrom(components());
        other.count = 4;
        Map<String, Shape> roots = new HashMap<>();
        roots.put("minecraft:recipe", recipe);
        roots.put("minecraft:loot_table", lootTable);
        return roots;
    }

    @Test
    void equalSubtreesBecomeOneShape() {
        Map<String, Shape> roots = roots();
        ShapeInterner.intern(roots, new HashMap<>());

        Shape fromRecipe = roots.get("minecraft:recipe").fields().get("result").fields().get("components");
        Shape fromLoot = roots.get("minecraft:loot_table").fields().get("functions").items().fields().get("components");
        Shape other = roots.get("minecraft:loot_table").fields().get("other");
        assertThat(fromRecipe).isSameAs(fromLoot);
        assertThat(other).isNotSameAs(fromRecipe);
        // children equal across both are shared too
        assertThat(other.fields().get("minecraft:custom_name")).isSameAs(fromRecipe.fields().get("minecraft:custom_name"));
        assertThat(fromRecipe.fields().get("minecraft:custom_name").strings()).containsExactly("hello");
    }

    @Test
    void sharedShapesAreWrittenOnceAndReadBackShared() throws IOException {
        Map<String, Shape> roots = roots();
        ShapeInterner.intern(roots, new HashMap<>());
        JsonSchema schema = new JsonSchema(roots);

        StringWriter written = new StringWriter();
        JsonSchemaCodec.write(schema, written);
        // the name's shape is shared by all three positions: its strings are written once
        assertThat(written.toString().split("hello", -1)).hasSize(2);

        JsonSchema read = JsonSchemaCodec.read(new StringReader(written.toString())).orElseThrow();
        Shape fromRecipe = read.root("minecraft:recipe").fields().get("result").fields().get("components");
        Shape fromLoot = read.root("minecraft:loot_table").fields().get("functions").items().fields().get("components");
        assertThat(fromRecipe).isSameAs(fromLoot);
        assertThat(fromRecipe.fields().get("minecraft:item_model").dispatchRegistry()).isEqualTo("mapper:item_models");
        assertThat(read.size()).isEqualTo(schema.size());

        StringWriter again = new StringWriter();
        JsonSchemaCodec.write(read, again);
        assertThat(again.toString()).isEqualTo(written.toString());
    }
}
