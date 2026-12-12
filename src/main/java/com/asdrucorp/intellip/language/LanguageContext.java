package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.json.JsonResources;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.google.gson.JsonObject;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Everything the languages of one Minecraft version and one open project know, immutable: the version's grammar, its
 * vanilla resources and learned JSON schemas, and the project's data pack files, resource pack files and symbols. Each
 * {@code with*} swaps one part and keeps the rest. It is also the version's {@link GameData}.
 */
public final class LanguageContext implements GameData {

    private final CommandGrammar grammar;
    private final DataResources builtIn;
    private final JsonResources json;
    private final DataPackContents project;
    private final DataPackContents assets;
    private final ProjectSymbols symbols;
    /** {@link #builtIn} plus {@link #project}, merged once (the vanilla data pack has thousands of files). */
    private final DataResources resources;

    private LanguageContext(CommandGrammar grammar, DataResources builtIn, JsonResources json, DataPackContents project,
                            DataPackContents assets, ProjectSymbols symbols, DataResources resources) {
        this.grammar = grammar;
        this.builtIn = builtIn;
        this.json = json;
        this.project = project;
        this.assets = assets;
        this.symbols = symbols;
        this.resources = resources != null ? resources : builtIn.plus(project);
    }

    /** The version alone, before a project is known. */
    public static LanguageContext of(CommandGrammar grammar, DataResources builtIn, JsonResources json) {
        return new LanguageContext(grammar, builtIn, json, DataPackContents.EMPTY, DataPackContents.EMPTY,
                ProjectSymbols.EMPTY, null);
    }

    /** The version's Brigadier tree. */
    public CommandGrammar grammar() {
        return grammar;
    }

    /** The version's own resources: its layout and vanilla data pack. Links fall back to these files. */
    public DataResources builtIn() {
        return builtIn;
    }

    /** Registries and learned schemas for the version's JSON files. */
    public JsonResources json() {
        return json;
    }

    /** The project's data packs alone, relative to {@code data/}: links point at their files first. */
    public DataPackContents project() {
        return project;
    }

    /** The project's resource pack files, relative to {@code assets/}. */
    public DataPackContents assets() {
        return assets;
    }

    /** What the project's files say about objectives, tags, storages and macros. */
    public ProjectSymbols symbols() {
        return symbols;
    }

    /** The version's resources plus the project's data packs: what completion suggests. */
    public DataResources resources() {
        return resources;
    }

    /**
     * Whether a reference to a data pack resource names a file neither the project's data packs nor the vanilla one
     * has ({@code my_pack:nope} of kind {@code function}, {@code #my_pack:missing}). Only once the project is indexed and
     * has data pack files; never for {@code minecraft:} ids (the game's own, maybe built in), ids holding a macro
     * placeholder or kinds without a folder.
     */
    public boolean isMissingDataFile(String written, String kindId) {
        if (!symbols.indexed() || project.isEmpty() || written.contains("$(")) {
            return false;
        }
        String id = RegistryData.normalize(written.startsWith("#") ? written.substring(1) : written);
        if (id.startsWith("minecraft:")) {
            return false;
        }
        Optional<String> path = builtIn.layout().path(written, kindId);
        return path.isPresent() && !resources.contents().contains(path.get());
    }

    /**
     * This context with the project's data pack files.
     *
     * @param dataPackFiles every file in the project's {@code data/} folders, relative to {@code data/} with {@code /}
     *                      separators ({@code my_pack/function/tick.mcfunction}); replaces the previous project files
     */
    public LanguageContext withDataPackFiles(Collection<String> dataPackFiles) {
        if (dataPackFiles.isEmpty() && project.isEmpty()) {
            return this;
        }
        return new LanguageContext(grammar, builtIn, json, DataPackContents.of(dataPackFiles), assets, symbols, null);
    }

    /**
     * This context with the project's resource pack files, so references to item models, textures and other assets can
     * be suggested and linked.
     *
     * @param assetFiles every file in the project's {@code assets/} folders, relative to {@code assets/}
     *                   ({@code my_pack/items/wand.json}); replaces the previous ones
     */
    public LanguageContext withResourcePackFiles(Collection<String> assetFiles) {
        if (assetFiles.isEmpty() && assets.isEmpty()) {
            return this;
        }
        return new LanguageContext(grammar, builtIn, json, project, DataPackContents.of(assetFiles), symbols,
                resources);
    }

    /** This context with the objectives, tags, storages and macro parameters the project's files name. */
    public LanguageContext withSymbols(ProjectSymbols projectSymbols) {
        if (projectSymbols.equals(symbols)) {
            return this;
        }
        return new LanguageContext(grammar, builtIn, json, project, assets, projectSymbols, resources);
    }

    @Override
    public String description() {
        return grammar.description();
    }

    @Override
    public List<String> registryEntries(String registry) {
        return json.entries(registry);
    }

    @Override
    public List<String> vanillaTranslationKeys() {
        return json.translationKeys();
    }

    @Override
    public DataPackLayout dataPackLayout() {
        return builtIn.layout();
    }

    @Override
    public Optional<JsonObject> defaultComponents(String item) {
        return json.itemDefaults().components(item);
    }

    @Override
    public LootTableFormat lootTableFormat() {
        return LootTableFormat.of(json.schema());
    }
}
