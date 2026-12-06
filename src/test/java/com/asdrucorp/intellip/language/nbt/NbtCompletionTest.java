package com.asdrucorp.intellip.language.nbt;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NbtCompletionTest {

    private static NbtType.Compound root() {
        NbtType.Compound item = new NbtType.Compound(true, true);
        item.put("id", new NbtType.Ref("minecraft:item"));
        item.put("components", new NbtType.MapOf(NbtType.ANY));
        NbtType.Compound root = new NbtType.Compound(true, true);
        root.put("Inventory", new NbtType.ListOf(item, true));
        root.put("odd key", new NbtType.Scalar(NbtType.Kind.INT, true));
        return root;
    }

    private static List<String> path(String text) {
        return NbtCompletion.path(text, root(), NbtSchemas.EMPTY).items().stream().map(NbtCompletion.Item::text).toList();
    }

    @Test
    void pathsStepThroughListsAndFilters() {
        assertThat(path("Inventory[0].")).containsExactly("id", "components");
        assertThat(path("Inventory[{Slot:0b}].i")).containsExactly("id", "components");
        assertThat(path("{a:1}.Inv")).contains("Inventory");
        assertThat(path("Inventory[0]")).isEmpty();
    }

    @Test
    void keysThatNeedQuotesAreQuoted() {
        assertThat(path("")).contains("\"odd key\"");
        assertThat(NbtCompletion.path("Inventory[0].", root(), NbtSchemas.EMPTY).start()).isEqualTo("Inventory[0].".length());
    }

    @Test
    void pathChecksStopWhereTheTypeIsUnknown() {
        assertThat(NbtCompletion.checkPath("Inventory[0].components.anything", 0, root(), null, NbtSchemas.EMPTY))
                .isEmpty();
        assertThat(NbtCompletion.checkPath("Inventory[0].idd", 10, root(), null, NbtSchemas.EMPTY)).singleElement()
                .satisfies(problem -> {
                    assertThat(problem.start()).isEqualTo(10 + "Inventory[0].".length());
                    assertThat(problem.message()).contains("did you mean 'id'");
                });
        assertThat(NbtCompletion.checkPath("\"odd key\"", 0, root(), null, NbtSchemas.EMPTY)).isEmpty();
    }

    @Test
    void snbtInsideStringsAndTypedArraysIsSkipped() {
        NbtType.Compound root = root();
        assertThat(NbtCompletion.snbt("{\"odd key\":1,Inventory:[{id:\"a,b{\",", root, NbtSchemas.EMPTY).items())
                .extracting(NbtCompletion.Item::text).containsExactly("components");
        assertThat(NbtCompletion.snbt("{x:[I;1,2],", root, NbtSchemas.EMPTY).items())
                .extracting(NbtCompletion.Item::text).contains("Inventory");
        assertThat(NbtCompletion.snbt("{Inventory:", root,
                NbtSchemas.EMPTY).items()).extracting(NbtCompletion.Item::text).containsExactly("[");
    }
}
