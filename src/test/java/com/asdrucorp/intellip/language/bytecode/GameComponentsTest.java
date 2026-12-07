package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.component.ComponentInfo;
import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.NumberRange;
import com.asdrucorp.intellip.language.json.Shape;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GameComponentsTest {

    private final ComponentInfo info = GameComponents.read(GameFixtures.classes());

    @Test
    void theKindsOfContentAreTheOnesTheGameRegisters() {
        assertThat(info.typeKey()).isEqualTo("type");
        assertThat(info.contents()).containsOnlyKeys("text", "translatable", "nbt");
        assertThat(info.contents().get("text").fields()).containsOnlyKeys("text");
        assertThat(info.contents().get("text").required()).containsExactly("text");
    }

    @Test
    void requiredAndOptionalFieldsAreTold() {
        CodecType.Record translatable = info.contents().get("translatable");

        assertThat(translatable.fields()).containsOnlyKeys("translate", "fallback", "with");
        assertThat(translatable.required()).containsExactly("translate");
        assertThat(translatable.fields().get("with")).isEqualTo(new CodecType.ListOf(CodecType.TEXT));
    }

    @Test
    void fieldsOfAMatcherThatPicksAKindAreAllOptionalFields() {
        CodecType.Record nbt = info.contents().get("nbt");

        assertThat(nbt.fields()).containsOnlyKeys("nbt", "interpret", "source", "entity", "storage");
        assertThat(nbt.required()).containsExactly("nbt");
    }

    @Test
    void everyComponentHasExtraAndTheStyleFields() {
        assertThat(info.shared().fields().get("extra")).isEqualTo(new CodecType.ListOf(CodecType.TEXT));
        assertThat(info.style().fields()).containsOnlyKeys("color", "bold", "click_event", "hover_event");
        assertThat(info.style().fields().get("bold")).isEqualTo(new CodecType.Plain(Shape.BOOLEAN, false));
    }

    /** {@code TextColor.parseColor} looks names up in a map its class fills: offered, while {@code #RRGGBB} stays valid. */
    @Test
    void colorNamesComeFromTheMapTheParserReads() {
        assertThat(info.style().fields().get("color")).isEqualTo(CodecType.Plain.suggesting(List.of("black", "gold")));
        assertThat(CodecType.namesOf(info.style().fields().get("color"))).isNull();
    }

    @Test
    void eventsKnowTheirActionsAndTheFieldsOfEach() {
        ComponentInfo.Tagged click = info.tagged().get("click_event");

        assertThat(click.key()).isEqualTo("action");
        assertThat(click.types()).containsExactly("open_url", "run_command");
        assertThat(click.variants().get("open_url").fields()).containsOnlyKeys("url");
        assertThat(info.tagged().get("hover_event").variants().get("show_text").fields().get("value"))
                .isEqualTo(CodecType.TEXT);
    }

    @Test
    void withoutTheGameNothingIsRead() {
        assertThat(GameComponents.read(new ClassIndex(Map.of()))).isSameAs(ComponentInfo.EMPTY);
    }

    @Test
    void itemComponentsAreReadFromTheirRegistrations() {
        assertThat(info.items()).containsOnlyKeys("custom_name", "item_name", "lore", "damage", "max_stack_size",
                "rarity", "use_cooldown");
        assertThat(info.items().get("custom_name")).isEqualTo(CodecType.TEXT);
        assertThat(info.items().get("lore")).isEqualTo(new CodecType.ListOf(CodecType.TEXT));
        assertThat(info.items().get("damage")).isEqualTo(CodecType.Plain.number(NumberRange.INTEGER));
        assertThat(info.items().get("max_stack_size"))
                .isEqualTo(CodecType.Plain.number(new NumberRange(true, 1.0, false, 99.0, false)));
        // StringRepresentable.fromEnum(Rarity::values): the enum's serialized names
        assertThat(info.items().get("rarity")).isEqualTo(CodecType.Plain.names(List.of("common", "uncommon", "rare", "epic")));
    }
}
