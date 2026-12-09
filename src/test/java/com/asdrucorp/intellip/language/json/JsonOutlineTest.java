package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.Breadcrumb;
import com.asdrucorp.intellip.language.FoldRegion;
import com.asdrucorp.intellip.language.OutlineNode;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class JsonOutlineTest {

    private static final String LOOT = """
            {
              "type": "minecraft:block",
              "pools": [
                {
                  "rolls": 1,
                  "entries": [
                    {"type": "minecraft:item", "name": "minecraft:stone"},
                    {
                      "type": "minecraft:item",
                      "functions": [{"function": "minecraft:set_count", "count": 2}]
                    }
                  ]
                }
              ]
            }
            """;

    private static List<Breadcrumb> pathAt(String text, String marker) {
        return JsonOutline.breadcrumbs(JsonDocument.parse(text), text.indexOf(marker));
    }

    private static List<String> labels(List<Breadcrumb> path) {
        return path.stream().map(crumb -> crumb.detail() == null ? crumb.label() : crumb.label() + " " + crumb.detail())
                .toList();
    }

    @Test
    void foldsEveryBlockOverSeveralLinesFromBracketToBracket() {
        List<FoldRegion> folds = JsonOutline.folds(JsonDocument.parse(LOOT), LOOT);

        assertThat(folds).extracting(fold -> LOOT.charAt(fold.start()) + "" + LOOT.charAt(fold.end()))
                .containsExactly("{}", "[]", "{}", "[]", "{}");
        assertThat(folds.getFirst()).isEqualTo(new FoldRegion(0, LOOT.lastIndexOf('}')));
        // The one-line entry and the one-line functions list do not fold.
        assertThat(folds).noneMatch(fold -> fold.start() == LOOT.indexOf("{\"type\": \"minecraft:item\", \"name\""));
    }

    @Test
    void unclosedBlocksDoNotFold() {
        String text = """
                {
                  "pools": [
                    {
                """;

        assertThat(JsonOutline.folds(JsonDocument.parse(text), text)).isEmpty();
    }

    @Test
    void pathNamesKeysAndArrayItemsWithTheirTypes() {
        assertThat(labels(pathAt(LOOT, "\"count\"")))
                .containsExactly("pools[0]", "entries[1] item", "functions[0] set_count", "count");
        assertThat(labels(pathAt(LOOT, "\"minecraft:stone\""))).containsExactly("pools[0]", "entries[0] item", "name");
    }

    @Test
    void stepsStartAtTheKeyAndEndWithTheValue() {
        List<Breadcrumb> path = pathAt(LOOT, "\"rolls\"");

        assertThat(path.getFirst().start()).isEqualTo(LOOT.indexOf("\"pools\""));
        // pools[0] is the first item: from the key of the list to the end of that item.
        assertThat(path.getFirst().end()).isEqualTo(LOOT.indexOf("}\n  ]\n}") + 1);
        assertThat(path.getLast().label()).isEqualTo("rolls");
    }

    @Test
    void onTheKeyOfAnArrayOrBetweenItemsThePathStopsAtTheArray() {
        assertThat(labels(pathAt(LOOT, "\"pools\""))).containsExactly("pools");
        String text = "{\"a\": [1,   2]}";
        assertThat(labels(pathAt(text, "  2"))).containsExactly("a");
    }

    @Test
    void topLevelArraysAndNestedArraysIndexEachLevel() {
        String text = "[[1, {\"x\": 2}]]";

        assertThat(labels(pathAt(text, "\"x\""))).containsExactly("[0][1]", "x");
    }

    @Test
    void outlineNestsMembersAndItemsWithTypesAndValues() {
        List<OutlineNode> rows = JsonOutline.outline(JsonDocument.parse(LOOT), LOOT);

        assertThat(rows).extracting(OutlineNode::label).containsExactly("type", "pools");
        assertThat(rows.getFirst().detail()).isEqualTo("\"minecraft:block\"");
        OutlineNode pools = rows.get(1);
        assertThat(pools.kind()).isEqualTo(OutlineNode.Kind.ARRAY);
        assertThat(pools.start()).isEqualTo(LOOT.indexOf("\"pools\""));
        OutlineNode entries = pools.children().getFirst().children().get(1);
        assertThat(entries.label()).isEqualTo("entries");
        assertThat(entries.children()).extracting(OutlineNode::label, OutlineNode::detail)
                .containsExactly(Tuple.tuple("[0]", "item"),
                        Tuple.tuple("[1]", "item"));
        assertThat(entries.children().get(1).children().get(1).children().getFirst().detail()).isEqualTo("set_count");
    }

    @Test
    void outlineStopsAfterTheRowLimit() {
        StringBuilder text = new StringBuilder("[");
        for (int i = 0; i < JsonOutline.MAX_ROWS + 10; i++) {
            text.append(i == 0 ? "" : ",").append(i);
        }
        String json = text.append("]").toString();

        assertThat(JsonOutline.outline(JsonDocument.parse(json), json)).hasSize(JsonOutline.MAX_ROWS);
    }

    @Test
    void theTopLevelHasNoPath() {
        assertThat(pathAt(LOOT, "{")).isEmpty();
        assertThat(JsonOutline.breadcrumbs(JsonDocument.parse(""), 0)).isEmpty();
    }
}
