package com.asdrucorp.intellip.minecraft;

import com.asdrucorp.intellip.language.BlockStates;
import com.asdrucorp.intellip.language.CommandGrammar;
import com.asdrucorp.intellip.language.CommandTreeLoader;
import com.asdrucorp.intellip.language.DataPackContents;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.GameKnowledge;
import com.asdrucorp.intellip.language.ItemDefaults;
import com.asdrucorp.intellip.language.Languages;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.asdrucorp.intellip.language.argument.GameArgumentInfo;
import com.asdrucorp.intellip.language.bytecode.ClassIndex;
import com.asdrucorp.intellip.language.bytecode.GameArguments;
import com.asdrucorp.intellip.language.argument.SelectorOptions;
import com.asdrucorp.intellip.language.bytecode.GameCodecs;
import com.asdrucorp.intellip.language.bytecode.GameComponents;
import com.asdrucorp.intellip.language.bytecode.GameNbt;
import com.asdrucorp.intellip.language.component.ComponentInfo;
import com.asdrucorp.intellip.language.json.AssetKinds;
import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.JsonSchema;
import com.asdrucorp.intellip.language.json.JsonSchemaBuilder;
import com.asdrucorp.intellip.language.json.JsonSchemaCodec;
import com.asdrucorp.intellip.language.json.SchemaHistory;
import com.asdrucorp.intellip.language.nbt.NbtSchemaCodec;
import com.asdrucorp.intellip.language.nbt.NbtSchemas;
import com.asdrucorp.intellip.project.PackFormats;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Reads what one cached Minecraft version teaches the IDE into a {@link GameKnowledge}: its reports, vanilla data and
 * assets, and what the game's code says (argument parsers, codecs, text components, entity NBT), with the JSON schema
 * and entity NBT cached next to the version. Plain Java: no downloads, no events, no threads; {@link
 * MinecraftDataService} obtains the files and decides when to load.
 *
 * <p>Every part degrades on its own: one that cannot be read is left empty and the feature it feeds stays off.
 */
public final class VersionLoader {

    private static final Logger log = LoggerFactory.getLogger(VersionLoader.class);
    private static final String FALLBACK = "/minecraft/fallback/";
    static final String SCHEMA_CACHE = "vanilla-json-schema.json";
    private static final String NBT_CACHE = "entity-nbt.json";

    private final Consumer<String> progress;

    /** @param progress told about long steps (learning the JSON schema), for a busy status */
    public VersionLoader(Consumer<String> progress) {
        this.progress = progress;
    }

    /**
     * What the version in {@code versionDir} teaches, from its {@code reports} (the data generator's output) and
     * whatever jars are cached there.
     */
    public GameKnowledge load(Path versionDir, Path reports) throws IOException {
        String version = versionDir.getFileName().toString();
        RegistryData registries = RegistryData.fromReport(readJson(reports.resolve("registries.json")));
        DataResources resources = dataResources(versionDir, reports);
        DataPackContents vanillaAssets = vanillaAssets(versionDir);
        ClassIndex classes = gameClasses(versionDir);
        ComponentInfo components = textComponents(classes, version);
        JsonSchema schema = jsonSchema(versionDir, registries, resources, classes, vanillaAssets, components);
        return new GameKnowledge(registries, resources, schema, gameArguments(classes, version), vanillaAssets,
                blockStates(reports), components, entityNbt(versionDir, classes), schemaHistory(versionDir, schema),
                translationKeys(versionDir), selectorOptions(classes, version),
                ItemDefaults.fromReports(itemComponentReports(versionDir)));
    }

    /** The options entity selectors take, from the game's code; the defaults when it cannot be read. */
    static SelectorOptions selectorOptions(ClassIndex classes, String version) {
        try {
            return GameArguments.selectorOptions(classes);
        } catch (RuntimeException e) {
            log.warn("Cannot read the selector options of {}", version, e);
            return SelectorOptions.EMPTY;
        }
    }

    /** The languages of {@code commands} (a {@code commands.json} tree) with what {@code game} knows. */
    public static Languages languages(JsonObject commands, GameKnowledge game, String description) {
        CommandGrammar grammar = new CommandTreeLoader(new ArgumentTypeFactory(game)).load(commands, description);
        return new Languages(grammar, game);
    }

    /** The bundled fallback grammar: a few basic commands, used until a version loads. */
    public static Languages bundled() {
        GameKnowledge game = GameKnowledge.EMPTY
                .withRegistries(RegistryData.fromReport(readResource(FALLBACK + "registries.json")))
                .withResources(new DataResources(DataPackLayout.fromReport(readResource(FALLBACK + "datapack.json")),
                        DataPackContents.EMPTY));
        return languages(readResource(FALLBACK + "commands.json"), game, "bundled fallback grammar");
    }

    /** The properties of every block from {@code reports/blocks.json}; none when the report is missing or unreadable. */
    static BlockStates blockStates(Path reports) {
        Path file = reports.resolve("blocks.json");
        if (!Files.isRegularFile(file)) {
            return BlockStates.EMPTY;
        }
        try {
            return BlockStates.fromReport(readJson(file));
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot read {}: block states are not completed or checked", file, e);
            return BlockStates.EMPTY;
        }
    }

    /** The client jar's translation keys ({@code en_us.json}), or none without a client jar. */
    static List<String> translationKeys(Path versionDir) {
        try {
            return VanillaDataPack.translationKeys(versionDir);
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot read the vanilla translation keys of {}", versionDir.getFileName(), e);
            return List.of();
        }
    }

    /** The client jar's resource pack files (relative to {@code assets/}), or nothing without a client jar. */
    static DataPackContents vanillaAssets(Path versionDir) {
        try {
            List<String> files = VanillaDataPack.assetFiles(versionDir);
            if (!files.isEmpty()) {
                log.info("Indexed {} vanilla resource pack files of {}", files.size(), versionDir.getFileName());
            }
            return DataPackContents.of(files);
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot list the vanilla assets of {}", versionDir.getFileName(), e);
            return DataPackContents.EMPTY;
        }
    }

    /**
     * The game's classes, to read what its argument parsers and codecs accept. Only bytes are read; nothing is loaded
     * into this JVM. Empty (the IDE keeps its defaults) when the jar is missing or unreadable.
     */
    static ClassIndex gameClasses(Path versionDir) {
        try {
            long started = System.nanoTime();
            ClassIndex classes = new ClassIndex(VanillaDataPack.gameClasses(versionDir));
            log.info("Read {} game classes of {} in {} ms", classes.names().size(), versionDir.getFileName(),
                    (System.nanoTime() - started) / 1_000_000);
            return classes;
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot read the game classes of {}: argument and JSON details fall back to defaults",
                    versionDir.getFileName(), e);
            return new ClassIndex(Map.of());
        }
    }

    /** What the game's text component codec accepts; nothing (components are not checked) when it cannot be read. */
    private static ComponentInfo textComponents(ClassIndex classes, String version) {
        try {
            ComponentInfo components = GameComponents.read(classes);
            log.info("Read {} text component kinds from the code of {}", components.contents().size(), version);
            return components;
        } catch (RuntimeException e) {
            log.warn("Cannot read the text components of {}: they are not checked", version, e);
            return ComponentInfo.EMPTY;
        }
    }

    /**
     * What each entity and block entity reads, walked from the game's code once and cached as {@code entity-nbt.json};
     * nothing (NBT is then neither completed nor checked) when it cannot be read.
     */
    private static NbtSchemas entityNbt(Path versionDir, ClassIndex classes) {
        Path cache = versionDir.resolve(NBT_CACHE);
        if (Files.isRegularFile(cache)) {
            try (Reader reader = Files.newBufferedReader(cache, StandardCharsets.UTF_8)) {
                Optional<NbtSchemas> cached = NbtSchemaCodec.read(reader);
                if (cached.isPresent()) {
                    return cached.get();
                }
            } catch (IOException | RuntimeException e) {
                log.warn("Cannot read {}, reading entity NBT from the game's code again", cache, e);
            }
        }
        try {
            long started = System.nanoTime();
            NbtSchemas nbt = GameNbt.read(classes);
            long incomplete = nbt.entities().values().stream().filter(compound -> !compound.complete()).count();
            log.info("Read the NBT of {} entities ({} not completely) and {} block entities from the code of {} in {} ms",
                    nbt.entities().size(), incomplete, nbt.blockEntities().size(), versionDir.getFileName(),
                    (System.nanoTime() - started) / 1_000_000);
            if (!nbt.isEmpty()) {
                try (Writer writer = Files.newBufferedWriter(cache, StandardCharsets.UTF_8)) {
                    NbtSchemaCodec.write(nbt, writer);
                }
            }
            return nbt;
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot read the entity NBT of {}: it is not completed or checked", versionDir.getFileName(), e);
            return NbtSchemas.EMPTY;
        }
    }

    private static Map<String, GameArgumentInfo> gameArguments(ClassIndex classes, String version) {
        try {
            Map<String, GameArgumentInfo> arguments = GameArguments.read(classes);
            log.info("Read {} argument parsers from the code of {}", arguments.size(), version);
            return arguments;
        } catch (RuntimeException e) {
            log.warn("Cannot read the argument parsers of {}", version, e);
            return Map.of();
        }
    }

    /**
     * What changed in the JSON schema since the newest older version cached next to this one, learned with the same
     * {@link JsonSchemaCodec#FORMAT}; none when there is no such version.
     */
    private static SchemaHistory schemaHistory(Path versionDir, JsonSchema schema) {
        Optional<Path> older = CachedVersions.previous(versionDir, SCHEMA_CACHE);
        if (older.isEmpty() || schema.isEmpty()) {
            return SchemaHistory.NONE;
        }
        try (Reader reader = Files.newBufferedReader(older.get().resolve(SCHEMA_CACHE), StandardCharsets.UTF_8)) {
            Optional<JsonSchema> previous = JsonSchemaCodec.read(reader);
            if (previous.isEmpty()) {
                log.info("The JSON schema of {} was learned by another build: no version history",
                        older.get().getFileName());
                return SchemaHistory.NONE;
            }
            SchemaHistory history = SchemaHistory.compare(schema, versionDir.getFileName().toString(), previous.get(),
                    older.get().getFileName().toString());
            log.info("Compared the JSON schema of {} with {}", versionDir.getFileName(), older.get().getFileName());
            return history;
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot compare the JSON schema with {}", older.get(), e);
            return SchemaHistory.NONE;
        }
    }

    /**
     * The shapes of the version's JSON files, learned from its vanilla data pack once and cached. Failing degrades to
     * JSON support without a schema (syntax, tags and links still work).
     */
    private JsonSchema jsonSchema(Path versionDir, RegistryData registries, DataResources resources, ClassIndex classes,
                                  DataPackContents vanillaAssets, ComponentInfo components) {
        Path cache = versionDir.resolve(SCHEMA_CACHE);
        if (Files.isRegularFile(cache)) {
            try (Reader reader = Files.newBufferedReader(cache, StandardCharsets.UTF_8)) {
                Optional<JsonSchema> cached = JsonSchemaCodec.read(reader);
                // learned before the client jar was there: learn again, with the resource pack files
                boolean missingAssets = !vanillaAssets.isEmpty() && cached.isPresent()
                        && cached.get().roots().keySet().stream().noneMatch(kind -> kind.startsWith(AssetKinds.PREFIX));
                if (cached.isPresent() && !missingAssets) {
                    return cached.get();
                }
            } catch (IOException | RuntimeException e) {
                log.warn("Cannot read {}, learning the JSON schema again", cache, e);
            }
        }
        try {
            progress.accept("Learning data pack JSON from the vanilla data of " + versionDir.getFileName() + "…");
            JsonSchema schema = learnJsonSchema(versionDir, registries, resources, classes, vanillaAssets, components);
            try (Writer writer = Files.newBufferedWriter(cache, StandardCharsets.UTF_8)) {
                JsonSchemaCodec.write(schema, writer);
            }
            return schema;
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot learn the JSON files of {}: JSON completion only knows tags", versionDir.getFileName(), e);
            return JsonSchema.EMPTY;
        }
    }

    /**
     * The variants of each registry the report lists, without types it does not hold: registrations read from a loop
     * whose guard is not followed ({@code if (action.isAllowedFromServer())} keeps {@code open_file} out of dialog
     * actions).
     */
    static Map<String, Map<String, CodecType>> registered(Map<String, Map<String, CodecType>> variants,
                                                          RegistryData registries) {
        Map<String, Map<String, CodecType>> kept = new LinkedHashMap<>();
        variants.forEach((registry, types) -> {
            List<String> entries = registries.entries(registry);
            if (entries.isEmpty()) {
                kept.put(registry, types);
                return;
            }
            Set<String> known = new HashSet<>(entries.stream().map(RegistryData::normalize).toList());
            Map<String, CodecType> filtered = new LinkedHashMap<>();
            types.forEach((id, type) -> {
                if (known.contains(RegistryData.normalize(id))) {
                    filtered.put(id, type);
                }
            });
            kept.put(registry, filtered);
        });
        return kept;
    }

    /**
     * Learns the version's JSON schema: its vanilla data and asset files, the item components report, then the game's
     * codecs laid over them, text components read with the game's text codec ({@code components}).
     */
    static JsonSchema learnJsonSchema(Path versionDir, RegistryData registries, DataResources resources,
                                      ClassIndex classes, DataPackContents vanillaAssets, ComponentInfo components)
            throws IOException {
        long started = System.nanoTime();
        JsonSchemaBuilder builder = new JsonSchemaBuilder(resources.layout());
        // codecs first: the keys their dispatches use split the vanilla objects learned below into types
        GameCodecs.Result codecs = GameCodecs.read(classes);
        Map<String, String> argumentKinds = new HashMap<>();
        builder.addCodecs(codecs.records(), argumentRoots(classes, codecs.roots(), argumentKinds),
                registered(codecs.variants(), registries), codecs.folders());
        builder.addArgumentKinds(argumentKinds);
        VanillaDataPack.readJsonFiles(versionDir, (path, content) -> {
            try {
                builder.add(path, JsonParser.parseReader(new InputStreamReader(content, StandardCharsets.UTF_8)));
            } catch (RuntimeException e) {
                log.debug("Skipping unreadable vanilla file {}", path, e);
            }
        });
        addItemComponents(itemComponentReports(versionDir), builder);
        VanillaDataPack.readAssetJsonFiles(versionDir, (path, content) -> {
            try {
                builder.addAsset(path, JsonParser.parseReader(new InputStreamReader(content, StandardCharsets.UTF_8)));
            } catch (RuntimeException e) {
                log.debug("Skipping unreadable vanilla asset {}", path, e);
            }
        });
        ComponentInfo.JsonCodecs text = components.jsonCodecs();
        if (text != null) {
            builder.addTextComponents(text.text(), text.variants());
        }
        try {
            builder.addItemComponentCodecs(GameComponents.itemComponents(classes));
        } catch (RuntimeException | StackOverflowError e) {
            log.warn("Cannot read the item data components of {}: only their names are known",
                    versionDir.getFileName(), e);
        }
        log.info("Read {} record codecs and {} data pack root codecs from the code of {}", codecs.records().size(),
                codecs.roots().size(), versionDir.getFileName());
        JsonSchema schema = builder.build(registries, resources, vanillaAssets);
        log.info("Learned {} shapes from {} vanilla JSON files of {} in {} ms", schema.size(), builder.files(),
                versionDir.getFileName(), (System.nanoTime() - started) / 1_000_000);
        return schema;
    }

    /**
     * {@code roots} plus, for each argument parser that reads inline values with a codec of its own
     * ({@code LootItemFunctions.DIRECT_CODEC}: one function or a list), that codec under
     * {@link JsonSchema#argumentKind}.
     */
    static Map<String, CodecType> argumentRoots(
            ClassIndex classes, Map<String, CodecType> roots,
            Map<String, String> kinds) {
        Map<String, CodecType> all = new HashMap<>(roots);
        try {
            for (GameArgumentInfo info : GameArguments.read(classes).values()) {
                // a parser with no registry reads no inline value of a kind (component, style: SNBT arguments)
                if (info.codec() == null || info.registry() == null) {
                    continue;
                }
                var codec = GameCodecs.describeField(classes, info.codecOwner(), info.codecField());
                if (codec != null && !(codec instanceof CodecType.Unknown)) {
                    all.put(JsonSchema.argumentKind(info.parser()), codec);
                    kinds.put(info.parser(), info.registry());
                }
            }
        } catch (RuntimeException | StackOverflowError e) {
            log.warn("Cannot read the codecs of inline command arguments", e);
        }
        return all;
    }

    /** The layout and vanilla data of the version in {@code versionDir}. Missing parts degrade, they never fail. */
    static DataResources dataResources(Path versionDir, Path reports) {
        DataPackLayout layout;
        Path report = reports.resolve("datapack.json");
        try {
            layout = Files.isRegularFile(report)
                    ? DataPackLayout.fromReport(readJson(report))
                    : DataPackLayout.legacy(singularDataFolders(versionDir));
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot read the data pack layout of {}, assuming the current one", versionDir.getFileName(), e);
            layout = DataPackLayout.DEFAULT;
        }
        DataPackContents vanilla;
        try {
            List<String> files = VanillaDataPack.files(versionDir);
            vanilla = DataPackContents.of(files);
            log.info("Indexed {} vanilla data files of {}", files.size(), versionDir.getFileName());
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot list the vanilla data pack of {}: only project resources will be suggested",
                    versionDir.getFileName(), e);
            vanilla = DataPackContents.EMPTY;
        }
        return new DataResources(layout, vanilla);
    }

    /**
     * Teaches the builder every data component from the data generator's item components report (one file per item
     * with its default components). Versions without that report learn components from vanilla files only.
     */
    private static void addItemComponents(Path reportDir, JsonSchemaBuilder builder) throws IOException {
        if (!Files.isDirectory(reportDir)) {
            return;
        }
        try (Stream<Path> files = Files.list(reportDir)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                try {
                    JsonObject json = readJson(file);
                    if (json.has("components")) {
                        builder.addItemComponents(json.get("components"));
                    }
                } catch (RuntimeException e) {
                    log.debug("Skipping unreadable component report {}", file, e);
                }
            }
        }
    }

    private static boolean singularDataFolders(Path versionDir) throws IOException {
        Path versionJson = versionDir.resolve("version.json");
        byte[] bytes = null;
        if (Files.isRegularFile(versionJson)) {
            bytes = Files.readAllBytes(versionJson);
        } else if (Files.isRegularFile(versionDir.resolve("server.jar"))) {
            try (InputStream in = Files.newInputStream(versionDir.resolve("server.jar"))) {
                bytes = VersionManifestClient.versionJsonFromJar(in).orElse(null);
            }
        }
        if (bytes == null) {
            return true;
        }
        return PackFormats.fromVersionJson(JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8))
                .getAsJsonObject()).singularDataFolders();
    }

    /** Where the data generator writes the default components of each item, one {@code <item>.json} per item. */
    public static Path itemComponentReports(Path versionDir) {
        return versionDir.resolve("generated/reports/minecraft/components/item");
    }

    static JsonObject readJson(Path file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static JsonObject readResource(String path) {
        try (InputStream in = VersionLoader.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing bundled resource " + path);
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
