package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.GameArgumentInfo;
import com.asdrucorp.intellip.language.argument.SelectorOptions;
import com.asdrucorp.intellip.language.component.ComponentInfo;
import com.asdrucorp.intellip.language.json.JsonSchema;
import com.asdrucorp.intellip.language.json.SchemaHistory;
import com.asdrucorp.intellip.language.nbt.NbtSchemas;

import java.util.List;
import java.util.Map;

/**
 * Everything learned from one Minecraft version apart from its command tree: what the argument types, JSON support and
 * the languages are built from. Each part has an empty value that turns the feature it feeds off, so the bundled
 * grammar and tests start from {@link #EMPTY} and set only what they know ({@code GameKnowledge.EMPTY.withBlocks(b)}).
 *
 * @param registries    {@code registries.json}
 * @param resources     the version's data pack layout and vanilla data pack
 * @param schema        the JSON schema learned from the vanilla files and the game's codecs
 * @param arguments     what the game's code says about each argument parser, by parser id
 * @param vanillaAssets the client jar's resource pack files, relative to {@code assets/}
 * @param blocks        the properties of every block ({@code blocks.json})
 * @param components    what the game's text component codec accepts
 * @param nbt           what each entity and block entity reads
 * @param history       what changed in the JSON schema since an older cached version
 * @param translations  the client jar's translation keys ({@code en_us.json})
 * @param selectorOptions the options entity selectors take, and what their values name
 * @param itemDefaults  the default components of every vanilla item ({@code reports/minecraft/components/item})
 */
public record GameKnowledge(RegistryData registries, DataResources resources, JsonSchema schema,
                            Map<String, GameArgumentInfo> arguments, DataPackContents vanillaAssets,
                            BlockStates blocks, ComponentInfo components, NbtSchemas nbt,
                            SchemaHistory history, List<String> translations, SelectorOptions selectorOptions,
                            ItemDefaults itemDefaults) {

    public static final GameKnowledge EMPTY = new GameKnowledge(RegistryData.EMPTY, DataResources.EMPTY,
            JsonSchema.EMPTY, Map.of(), DataPackContents.EMPTY, BlockStates.EMPTY, ComponentInfo.EMPTY,
            NbtSchemas.EMPTY, SchemaHistory.NONE, List.of(), SelectorOptions.EMPTY, ItemDefaults.EMPTY);

    public GameKnowledge {
        arguments = Map.copyOf(arguments);
        translations = List.copyOf(translations);
    }

    public GameKnowledge withRegistries(RegistryData registries) {
        return new GameKnowledge(registries, resources, schema, arguments, vanillaAssets, blocks, components, nbt,
                history, translations, selectorOptions, itemDefaults);
    }

    public GameKnowledge withResources(DataResources resources) {
        return new GameKnowledge(registries, resources, schema, arguments, vanillaAssets, blocks, components, nbt,
                history, translations, selectorOptions, itemDefaults);
    }

    public GameKnowledge withSchema(JsonSchema schema) {
        return new GameKnowledge(registries, resources, schema, arguments, vanillaAssets, blocks, components, nbt,
                history, translations, selectorOptions, itemDefaults);
    }

    public GameKnowledge withArguments(Map<String, GameArgumentInfo> arguments) {
        return new GameKnowledge(registries, resources, schema, arguments, vanillaAssets, blocks, components, nbt,
                history, translations, selectorOptions, itemDefaults);
    }

    public GameKnowledge withVanillaAssets(DataPackContents vanillaAssets) {
        return new GameKnowledge(registries, resources, schema, arguments, vanillaAssets, blocks, components, nbt,
                history, translations, selectorOptions, itemDefaults);
    }

    public GameKnowledge withBlocks(BlockStates blocks) {
        return new GameKnowledge(registries, resources, schema, arguments, vanillaAssets, blocks, components, nbt,
                history, translations, selectorOptions, itemDefaults);
    }

    public GameKnowledge withComponents(ComponentInfo components) {
        return new GameKnowledge(registries, resources, schema, arguments, vanillaAssets, blocks, components, nbt,
                history, translations, selectorOptions, itemDefaults);
    }

    public GameKnowledge withNbt(NbtSchemas nbt) {
        return new GameKnowledge(registries, resources, schema, arguments, vanillaAssets, blocks, components, nbt,
                history, translations, selectorOptions, itemDefaults);
    }

    public GameKnowledge withHistory(SchemaHistory history) {
        return new GameKnowledge(registries, resources, schema, arguments, vanillaAssets, blocks, components, nbt,
                history, translations, selectorOptions, itemDefaults);
    }

    public GameKnowledge withTranslations(List<String> translations) {
        return new GameKnowledge(registries, resources, schema, arguments, vanillaAssets, blocks, components, nbt,
                history, translations, selectorOptions, itemDefaults);
    }

    public GameKnowledge withSelectorOptions(SelectorOptions selectorOptions) {
        return new GameKnowledge(registries, resources, schema, arguments, vanillaAssets, blocks, components, nbt,
                history, translations, selectorOptions, itemDefaults);
    }

    public GameKnowledge withItemDefaults(ItemDefaults itemDefaults) {
        return new GameKnowledge(registries, resources, schema, arguments, vanillaAssets, blocks, components, nbt,
                history, translations, selectorOptions, itemDefaults);
    }
}
