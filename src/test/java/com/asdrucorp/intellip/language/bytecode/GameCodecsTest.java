package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.NumberRange;
import com.asdrucorp.intellip.language.json.Shape;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GameCodecsTest {

    private final GameCodecs.Result codecs = GameCodecs.read(GameFixtures.classes());

    private CodecType.Record record(String className) {
        return codecs.records().stream().filter(r -> r.name().startsWith(className + ".")).findFirst().orElseThrow();
    }

    @Test
    void recordFieldsAndWhatTheyReadAreFound() {
        Map<String, CodecType> rewards = record("net/minecraft/advancements/AdvancementRewards").fields();

        assertThat(rewards).containsOnlyKeys("experience", "loot", "recipes", "function");
        assertThat(rewards.get("experience")).isEqualTo(CodecType.Plain.number(NumberRange.INTEGER));
        assertThat(rewards.get("loot")).isEqualTo(new CodecType.ListOf(new CodecType.Ref("minecraft:loot_table", false)));
        assertThat(rewards.get("recipes")).isEqualTo(new CodecType.ListOf(new CodecType.Ref("minecraft:recipe", false)));
        assertThat(rewards.get("function")).isEqualTo(new CodecType.Ref("function", false));
    }

    @Test
    void rangesComeFromValidatingCodecs() {
        Map<String, CodecType> cooldown = record("net/minecraft/world/item/component/UseCooldown").fields();

        // ExtraCodecs.POSITIVE_FLOAT: compareTo(0) > 0, the upper bound is Float.MAX_VALUE (no bound)
        assertThat(cooldown.get("seconds")).isEqualTo(CodecType.Plain.number(new NumberRange(false, 0.0, true, null, false)));
        assertThat(cooldown.get("uses")).isEqualTo(CodecType.Plain.number(new NumberRange(true, 0.0, false, null, false)));
        // Codec.floatRange(0, 1): a DataFixerUpper method, known by name
        assertThat(cooldown.get("chance")).isEqualTo(CodecType.Plain.number(new NumberRange(false, 0.0, false, 1.0, false)));
    }

    @Test
    void positionsAreListsOfWholeNumbers() {
        // Vec3i.CODEC = Codec.INT_STREAM.comapFlatMap(…): [x, y, z]
        assertThat(GameCodecs.describeField(GameFixtures.classes(), "net/minecraft/core/Vec3i", "CODEC"))
                .isEqualTo(new CodecType.ListOf(CodecType.Plain.number(NumberRange.INTEGER)));
    }

    @Test
    void limitedStringsAreStrings() {
        assertThat(GameCodecs.describeField(GameFixtures.classes(), "net/minecraft/world/item/component/WritableBookContent",
                "PAGE_CODEC")).isEqualTo(new CodecType.Plain(Shape.STRING, false));
    }

    @Test
    void aRecursiveCodecIsTheRecordItBuildsPointingAtItself() {
        CodecType type = GameCodecs.describeField(GameFixtures.classes(), "net/minecraft/world/effect/MobEffectInstance",
                "MAP_CODEC");

        assertThat(type).isInstanceOf(CodecType.Record.class);
        CodecType.Record effect = (CodecType.Record) type;
        assertThat(effect.fields()).containsOnlyKeys("amplifier", "hidden_effect");
        assertThat(effect.fields().get("hidden_effect")).isSameAs(effect);
    }

    @Test
    void aLazilyInitializedCodecIsTheMapCodecItWraps() {
        // ItemStack.CODEC = Codec.lazyInitialized(MAP_CODEC::codec): a bound method reference into DataFixerUpper
        CodecType type = GameCodecs.describeField(GameFixtures.classes(), "net/minecraft/world/item/ItemStack", "CODEC");

        assertThat(type).isInstanceOf(CodecType.Record.class);
        CodecType.Record item = (CodecType.Record) type;
        assertThat(item.fields()).containsOnlyKeys("id", "count", "components");
        // ExtraCodecs.optionalAlwaysPresentFieldOf → Codec.optionalField(name, codec, lenient)
        assertThat(item.fields().get("count")).isEqualTo(CodecType.Plain.number(new NumberRange(true, 1.0, false, 99.0, false)));
        assertThat(item.optional()).contains("count", "components");
        // keys parsed from strings say nothing about the object: unknown, not a string
        assertThat(item.fields().get("components")).isEqualTo(CodecType.UNKNOWN);
    }

    @Test
    void aMapKeyedByAnEnumsNamesIsARecordOfThoseNames() {
        CodecType type = GameCodecs.describeField(GameFixtures.classes(), "net/minecraft/world/entity/EntityEquipment", "CODEC");

        assertThat(type).isInstanceOf(CodecType.Record.class);
        CodecType.Record equipment = (CodecType.Record) type;
        assertThat(equipment.fields()).containsOnlyKeys("common", "uncommon", "rare", "epic");
        assertThat(equipment.optional()).containsExactlyInAnyOrder("common", "uncommon", "rare", "epic");
        assertThat(equipment.fields().get("rare")).isInstanceOf(CodecType.Record.class);
    }

    /** {@code debug_stick_state}: keyed by blocks, every value a property name, whatever the block. */
    @Test
    void anObjectKeyedByARegistryWhoseValuesShareOneCodecKnowsThatCodec() {
        CodecType type = GameCodecs.describeField(GameFixtures.classes(),
                "net/minecraft/world/item/component/DebugStickState", "CODEC");

        assertThat(type).isInstanceOf(CodecType.KeyedMap.class);
        assertThat(((CodecType.KeyedMap) type).keys().kind()).isEqualTo("minecraft:rule_test");
        assertThat(((CodecType.KeyedMap) type).values()).isInstanceOf(CodecType.Plain.class);
    }

    @Test
    void checksWrittenAsIfStatementsGiveTheirBounds() {
        CodecType type = GameCodecs.describeField(GameFixtures.classes(), "net/minecraft/util/ExtraCodecs", "AT_MOST_TEN");

        assertThat(type).isEqualTo(CodecType.Plain.number(new NumberRange(true, null, false, 10.0, false)));
    }

    @Test
    void nestedCodecsAndMapsAreFollowed() {
        Map<String, CodecType> advancement = record("net/minecraft/advancements/Advancement").fields();

        assertThat(advancement.get("rewards")).isSameAs(record("net/minecraft/advancements/AdvancementRewards"));
        assertThat(advancement.get("criteria")).isEqualTo(new CodecType.MapOf(new CodecType.Plain(Shape.STRING, false)));
        assertThat(advancement.get("sends_telemetry_event")).isEqualTo(new CodecType.Plain(Shape.BOOLEAN, false));
    }

    @Test
    void rootCodecsComeFromRegistryCodecPairs() {
        assertThat(codecs.roots()).containsOnlyKeys("minecraft:advancement");
        assertThat(codecs.roots().get("minecraft:advancement")).isSameAs(record("net/minecraft/advancements/Advancement"));
    }

    @Test
    void registeredTypesOfADispatchingCodecAreItsVariants() {
        Map<String, CodecType> types = codecs.variants().get("minecraft:float_provider_type");

        assertThat(types).containsOnlyKeys("minecraft:constant", "minecraft:add");
        assertThat(((CodecType.Record) types.get("minecraft:constant")).fields())
                .containsOnlyKeys("value");
        // through a register(registry, name, codec) helper; the inputs are providers again
        assertThat(((CodecType.Record) types.get("minecraft:add")).fields().get("inputs")).isEqualTo(new CodecType.ListOf(
                new CodecType.Dispatch("type", new CodecType.Ref("minecraft:float_provider_type", false))));
    }

    /** 26.3 rule tests and structure processors: {@code Registry.register(RULE_TEST, name, () -> codec)} in a helper. */
    @Test
    void typesThatAreLambdasHandingBackTheirCodecGiveVariants() {
        Map<String, CodecType> types = codecs.variants().get("minecraft:rule_test");

        assertThat(types).containsOnlyKeys("minecraft:tag_match");
        assertThat(((CodecType.Record) types.get("minecraft:tag_match")).fields()).containsOnlyKeys("tag");
    }

    /** Density function types: registered in loops over an enum's constants, by getter or by field. */
    @Test
    void typesRegisteredInALoopOverAnEnumAreOnePerConstant() {
        Map<String, CodecType> types = codecs.variants().get("minecraft:looped_type");

        assertThat(types).containsOnlyKeys("minecraft:floor", "minecraft:ceil", "minecraft:abs");
        assertThat(((CodecType.Record) types.get("minecraft:floor")).fields()).containsOnlyKeys("value");
    }

    /**
     * Dialog actions: {@code WRAPPED_CODECS.forEach((action, codec) -> Registry.register(registry, …))} over a map
     * filled in a loop. The loop's guard is not followed: the registry report drops what it lets through wrongly.
     */
    @Test
    void typesRegisteredFromTheEntriesOfAMapAreOnePerEntry() {
        assertThat(codecs.variants().get("minecraft:action_type"))
                .containsOnlyKeys("minecraft:open_url", "minecraft:open_file");
    }

    /** 26.4: bootstrap methods take a {@code WritableRegistry}. */
    @Test
    void bootstrapsTakingAWritableRegistryGiveVariantsToo() {
        Map<String, CodecType> types = codecs.variants().get("minecraft:int_provider_type");

        assertThat(types).containsOnlyKeys("minecraft:constant");
        assertThat(((CodecType.Record) types.get("minecraft:constant")).fields()).containsOnlyKeys("value");
    }

    @Test
    void typesKeptInAnIdMapperAreAVariantTableOfTheirOwn() {
        Map<String, CodecType> types = codecs.variants().get("mapper:item_models");

        assertThat(types).containsOnlyKeys("minecraft:model", "minecraft:empty", "minecraft:select");
        assertThat(((CodecType.Record) types.get("minecraft:model")).fields()).containsOnlyKeys("model");
        // a type whose codec says nothing is still a type
        assertThat(((CodecType.Record) types.get("minecraft:empty")).fields()).isEmpty();
        assertThat(record("net/minecraft/client/renderer/item/ClientItem").fields().get("model"))
                .isEqualTo(new CodecType.Dispatch("type", new CodecType.Ref("mapper:item_models", false)));
    }

    /**
     * Select properties are {@code Type} objects made by {@code Type.create(propertyCodec, valueCodec)}, not codecs: the
     * factory is followed with its arguments bound, so each property's {@code cases[].when} reads its own values.
     */
    @Test
    void typesMadeByAFactoryOfTheGamesAreReadThroughIt() {
        Map<String, CodecType> properties = codecs.variants().get("mapper:select_item_model_properties");

        assertThat(properties).containsOnlyKeys("minecraft:main_hand");
        CodecType.Record mainHand = (CodecType.Record) properties.get("minecraft:main_hand");
        CodecType.ListOf cases = (CodecType.ListOf) mainHand.fields().get("cases");
        CodecType.ListOf when = (CodecType.ListOf) ((CodecType.Record) cases.element()).fields().get("when");
        // the serialized name, not the translation key the constructor also takes
        assertThat(((CodecType.Plain) when.element()).values()).containsExactly("left", "right");
    }

    /** {@code PROPERTIES.dispatchMap("property", …)} inside a record: a field, and a dispatch the record inlines. */
    @Test
    void aDispatchMapInsideARecordIsInlined() {
        CodecType.Record select = (CodecType.Record) codecs.variants().get("mapper:item_models").get("minecraft:select");

        assertThat(select.fields()).containsKeys("property", "fallback");
        assertThat(select.inlined()).containsOnlyKeys("property");
        assertThat(select.inlined().get("property"))
                .isEqualTo(new CodecType.Ref("mapper:select_item_model_properties", false));
    }

    @Test
    void theCodecAFolderIsReadWithIsItsRoot() {
        assertThat(codecs.folders()).containsOnlyKeys("items", "atlases");
        assertThat(codecs.folders().get("items")).isSameAs(record("net/minecraft/client/renderer/item/ClientItem"));
    }

    /** {@code new FileToIdConverter("atlases", ".json")} lists a folder like {@code FileToIdConverter.json("atlases")}. */
    @Test
    void aConverterBuiltWithItsConstructorListsAFolderToo() {
        assertThat(codecs.folders().get("atlases"))
                .isSameAs(record("net/minecraft/client/renderer/texture/atlas/SpriteSources"));
    }

    @Test
    void anEmptyJarHasNoCodecs() {
        assertThat(GameCodecs.read(new ClassIndex(Map.of()))).isEqualTo(GameCodecs.Result.EMPTY);
    }
}
