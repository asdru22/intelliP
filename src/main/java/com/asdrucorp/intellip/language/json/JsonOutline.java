package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.Breadcrumb;
import com.asdrucorp.intellip.language.FoldRegion;
import com.asdrucorp.intellip.language.OutlineNode;
import com.asdrucorp.intellip.language.json.JsonNode.ArrayNode;
import com.asdrucorp.intellip.language.json.JsonNode.Member;
import com.asdrucorp.intellip.language.json.JsonNode.ObjectNode;
import com.asdrucorp.intellip.language.json.JsonNode.StringNode;

import java.util.ArrayList;
import java.util.List;

/** The shape of a JSON document for finding one's way through it: its foldable blocks and the path to an offset. */
final class JsonOutline {

    /** Rows past this many are left out of the outline, so a huge worldgen file cannot flood the tree. */
    static final int MAX_ROWS = 20_000;
    private static final int MAX_DETAIL = 60;

    private JsonOutline() {
    }

    /**
     * The rows of the document's top-level value: one per member of a top-level object, one per item of a top-level
     * array, each holding the rows of its own value. Empty for a scalar or empty document.
     */
    static List<OutlineNode> outline(JsonDocument document, String text) {
        int[] budget = {MAX_ROWS};
        return document.root() == null ? List.of() : rowsOf(document.root(), text, budget);
    }

    private static List<OutlineNode> rowsOf(JsonNode value, String text, int[] budget) {
        List<OutlineNode> rows = new ArrayList<>();
        switch (value) {
            case ObjectNode object -> {
                for (Member member : object.members()) {
                    if (budget[0]-- <= 0) {
                        break;
                    }
                    JsonNode child = member.value();
                    rows.add(row(member.key().value(), member.key().start(),
                            child == null ? member.key().end() : child.end(), child, text, budget));
                }
            }
            case ArrayNode array -> {
                for (int i = 0; i < array.items().size(); i++) {
                    if (budget[0]-- <= 0) {
                        break;
                    }
                    JsonNode item = array.items().get(i);
                    rows.add(row("[" + i + "]", item.start(), item.end(), item, text, budget));
                }
            }
            default -> {
            }
        }
        return rows;
    }

    private static OutlineNode row(String label, int start, int end, JsonNode value, String text, int[] budget) {
        return switch (value) {
            case ObjectNode object -> new OutlineNode(label, typeOf(object), OutlineNode.Kind.OBJECT, start, end,
                    rowsOf(object, text, budget));
            case ArrayNode array -> new OutlineNode(label, array.items().isEmpty() ? "[]" : null,
                    OutlineNode.Kind.ARRAY, start, end, rowsOf(array, text, budget));
            case null -> new OutlineNode(label, null, OutlineNode.Kind.VALUE, start, end, List.of());
            default -> new OutlineNode(label, scalar(value, text), OutlineNode.Kind.VALUE, start, end, List.of());
        };
    }

    /** A scalar's text as written, cut short when long. */
    private static String scalar(JsonNode value, String text) {
        String written = text.substring(Math.max(0, value.start()), Math.min(text.length(), value.end()));
        return written.length() <= MAX_DETAIL ? written : written.substring(0, MAX_DETAIL - 1) + "…";
    }

    /**
     * Every closed object and array that spans more than one line, outer ones first: from its opening bracket to its
     * closing one.
     */
    static List<FoldRegion> folds(JsonDocument document, String text) {
        List<FoldRegion> folds = new ArrayList<>();
        if (document.root() != null) {
            collectFolds(document.root(), text, folds);
        }
        return folds;
    }

    private static void collectFolds(JsonNode node, String text, List<FoldRegion> folds) {
        switch (node) {
            case ObjectNode object -> {
                addFold(object.start(), object.end(), object.closed(), text, folds);
                for (Member member : object.members()) {
                    if (member.value() != null) {
                        collectFolds(member.value(), text, folds);
                    }
                }
            }
            case ArrayNode array -> {
                addFold(array.start(), array.end(), array.closed(), text, folds);
                for (JsonNode item : array.items()) {
                    collectFolds(item, text, folds);
                }
            }
            default -> {
            }
        }
    }

    private static void addFold(int start, int end, boolean closed, String text, List<FoldRegion> folds) {
        int close = end - 1;
        if (!closed || close <= start || close >= text.length()) {
            return;
        }
        int newline = text.indexOf('\n', start);
        if (newline >= 0 && newline < close) {
            folds.add(new FoldRegion(start, close));
        }
    }

    /**
     * The steps from the top of the document down to the innermost member or array item holding {@code offset}: one per
     * member key, its array index added when the offset is inside an item ({@code pools[0]}). Empty at the top level.
     */
    static List<Breadcrumb> breadcrumbs(JsonDocument document, int offset) {
        List<Breadcrumb> path = new ArrayList<>();
        JsonNode node = document.root();
        if (node instanceof ArrayNode root) {
            node = item(root, offset, "", path);
        }
        while (node instanceof ObjectNode object) {
            Member member = memberAt(object, offset);
            if (member == null) {
                break;
            }
            JsonNode value = member.value();
            int end = value == null ? member.key().end() : value.end();
            String key = member.key().value();
            if (value instanceof ArrayNode array && inside(array, offset)) {
                path.add(new Breadcrumb(key, null, member.key().start(), end));
                node = item(array, offset, key, path);
            } else {
                path.add(new Breadcrumb(key, typeOf(value), member.key().start(), end));
                node = value;
            }
        }
        return path;
    }

    /**
     * The item of {@code array} holding {@code offset}, added to the path as {@code key[index]} in place of the step for
     * the array itself (the last one, when there is one); null when the offset is between items.
     */
    private static JsonNode item(ArrayNode array, int offset, String key, List<Breadcrumb> path) {
        List<JsonNode> items = array.items();
        for (int i = 0; i < items.size(); i++) {
            JsonNode item = items.get(i);
            if (item.start() <= offset && offset <= item.end()) {
                int start = item.start();
                if (!key.isEmpty() && !path.isEmpty()) {
                    start = path.removeLast().start();
                }
                path.add(new Breadcrumb(key + "[" + i + "]", typeOf(item), start, item.end()));
                return item instanceof ArrayNode nested ? item(nested, offset, key + "[" + i + "]", path) : item;
            }
        }
        return null;
    }

    /** The member whose key or value holds {@code offset}, or null between members. */
    private static Member memberAt(ObjectNode object, int offset) {
        for (Member member : object.members()) {
            int end = member.value() == null ? member.key().end() : member.value().end();
            if (member.key().start() <= offset && offset <= end) {
                return member;
            }
        }
        return null;
    }

    /** Whether {@code offset} lies between the brackets of {@code array}, not on the key in front of it. */
    private static boolean inside(ArrayNode array, int offset) {
        return array.start() < offset && offset <= array.end();
    }

    /** {@code set_count} for an object naming its type {@code minecraft:set_count}; null for anything else. */
    private static String typeOf(JsonNode node) {
        if (!(node instanceof ObjectNode object)) {
            return null;
        }
        String key = Discriminators.keyOf(object);
        if (key == null || !(object.get(key) instanceof StringNode type)) {
            return null;
        }
        String value = type.value();
        return value.startsWith("minecraft:") ? value.substring("minecraft:".length()) : value;
    }
}
