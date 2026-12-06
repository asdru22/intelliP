package com.asdrucorp.intellip.language.component;

import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.Shape;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What the game's text component codec reads, written by hand in the shape {@code GameComponents} gives. */
public final class ComponentFixtures {

    private ComponentFixtures() {
    }

    private static final CodecType STRING = new CodecType.Plain(Shape.STRING, false);
    private static final CodecType BOOLEAN = new CodecType.Plain(Shape.BOOLEAN, false);

    private static CodecType.Record record(String name, Object... fields) {
        CodecType.Record record = new CodecType.Record(name);
        for (int i = 0; i < fields.length; i += 3) {
            String field = (String) fields[i];
            record.fields().put(field, (CodecType) fields[i + 1]);
            if ((Boolean) fields[i + 2]) {
                record.optional().add(field);
            }
        }
        return record;
    }

    public static ComponentInfo info() {
        Map<String, CodecType.Record> contents = new LinkedHashMap<>();
        contents.put("text", record("text", "text", STRING, false));
        contents.put("translatable", record("translatable", "translate", STRING, false, "fallback", STRING, true,
                "with", new CodecType.ListOf(CodecType.TEXT), true));
        contents.put("score", record("score", "score", record("score_value", "name", STRING, false, "objective", STRING,
                false), false));
        contents.put("nbt", record("nbt", "nbt", STRING, false, "interpret", BOOLEAN, true,
                "separator", CodecType.TEXT, true, "source", STRING, true, "entity", STRING, true,
                "storage", STRING, true));
        contents.put("object", record("object", "object", STRING, true, "atlas", STRING, true, "sprite", STRING, true,
                "fallback", CodecType.TEXT, true));
        CodecType.Record shared = record("shared", "extra", new CodecType.ListOf(CodecType.TEXT), true);
        CodecType.Record style = record("style", "color", STRING, true, "bold", BOOLEAN, true,
                "click_event", new CodecType.Dispatch("action", CodecType.UNKNOWN), true,
                "hover_event", new CodecType.Dispatch("action", CodecType.UNKNOWN), true);
        Map<String, ComponentInfo.Tagged> tagged = Map.of(
                "click_event", new ComponentInfo.Tagged("action",
                        List.of("open_url", "run_command", "show_dialog", "custom"),
                        Map.of("open_url", record("open_url", "url", STRING, false),
                                "run_command", record("run_command", "command", STRING, false),
                                "show_dialog", record("show_dialog", "dialog",
                                        new CodecType.Ref("minecraft:dialog", false), false))),
                "hover_event", new ComponentInfo.Tagged("action", List.of("show_text", "show_item"),
                        Map.of("show_text", record("show_text", "value", CodecType.TEXT, false),
                                "show_item", record("show_item", "id", new CodecType.Ref("minecraft:item", false), false,
                                        "count", new CodecType.Plain(Shape.NUMBER, false), true))));
        return new ComponentInfo("type", contents, shared, style, tagged);
    }
}
