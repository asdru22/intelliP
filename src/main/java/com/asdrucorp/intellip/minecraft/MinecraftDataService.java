package com.asdrucorp.intellip.minecraft;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.language.CommandGrammar;
import com.asdrucorp.intellip.language.CommandTreeLoader;
import com.asdrucorp.intellip.language.BlockStates;
import com.asdrucorp.intellip.language.DataPackContents;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.LanguageSupportProvider;
import com.asdrucorp.intellip.language.McFunctionLanguageSupport;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.asdrucorp.intellip.language.argument.GameArgumentInfo;
import com.asdrucorp.intellip.language.bytecode.ClassIndex;
import com.asdrucorp.intellip.language.bytecode.GameArguments;
import com.asdrucorp.intellip.language.bytecode.GameCodecs;
import com.asdrucorp.intellip.language.bytecode.GameComponents;
import com.asdrucorp.intellip.language.bytecode.GameNbt;
import com.asdrucorp.intellip.language.component.ComponentInfo;
import com.asdrucorp.intellip.language.json.AssetKinds;
import com.asdrucorp.intellip.language.json.JsonResources;
import com.asdrucorp.intellip.language.json.JsonSchema;
import com.asdrucorp.intellip.language.json.JsonSchemaBuilder;
import com.asdrucorp.intellip.language.json.JsonSchemaCodec;
import com.asdrucorp.intellip.language.json.SchemaHistory;
import com.asdrucorp.intellip.language.nbt.NbtSchemaCodec;
import com.asdrucorp.intellip.language.nbt.NbtSchemas;
import com.asdrucorp.intellip.project.GameVersionSelector;
import com.asdrucorp.intellip.project.PackFormats;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/**
 * Owns the active command grammar. It starts with the bundled fallback, then (if enabled) replaces it with
 * the grammar generated from the real Minecraft server jar, publishing {@link MinecraftDataChangedEvent}.
 *
 * <p>Besides the command grammar it loads the version's data pack resources ({@link DataResources}): where each kind
 * of resource lives (from {@code reports/datapack.json}, or the pack format for versions without that report) and the
 * vanilla data pack inside the server jar ({@link VanillaDataPack}). The vanilla JSON files also teach JSON support what
 * each kind of data pack file contains ({@link JsonSchema}).
 *
 * <p>Cache layout: {@code <cacheDir>/<version>/server.jar}, {@code <cacheDir>/<version>/generated/reports/*.json},
 * {@code <cacheDir>/<version>/vanilla-data.txt}, {@code <cacheDir>/<version>/vanilla-json-schema.json}.
 */
@Service
public class MinecraftDataService implements LanguageSupportProvider, GameVersionSelector {

    private static final Logger log = LoggerFactory.getLogger(MinecraftDataService.class);
    private static final String FALLBACK = "/minecraft/fallback/";
    private static final String SCHEMA_CACHE = "vanilla-json-schema.json";
    private static final String NBT_CACHE = "entity-nbt.json";

    private final IntelliPProperties.Minecraft config;
    private final VersionManifestClient manifest;
    private final DataGeneratorRunner generator;
    private final ApplicationEventPublisher events;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofPlatform()
            .name("minecraft-data").daemon(true).factory());

    private volatile LanguageSupport current;
    /** The version resolved online for the load in progress; null when offline. */
    private volatile VersionManifestClient.VersionInfo resolved;
    /** The version asked for last ({@code latest-release}, {@code 26.3} …); null until the first {@link #select}. */
    private volatile String requested;
    /** The id of the version whose grammar is loaded; null for the bundled grammar. Touched by the worker only. */
    private String loaded;

    public MinecraftDataService(IntelliPProperties properties, VersionManifestClient manifest,
                                DataGeneratorRunner generator, ApplicationEventPublisher events) {
        this.config = properties.minecraft();
        this.manifest = manifest;
        this.generator = generator;
        this.events = events;
        this.current = loadBundled();
    }

    /** The grammar in use right now. Never null. */
    @Override
    public LanguageSupport languageSupport() {
        return current;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!config.autoGenerate()) {
            status("Using bundled grammar (data generation disabled)", false);
        }
    }

    /**
     * Loads the grammar of {@code versionId} ({@code null}: {@code intellip.minecraft.version}) on the worker. Requests
     * run one after another; one that a newer request replaced before it finished publishes nothing, and a version
     * already loaded is not loaded again.
     */
    @Override
    public void select(String versionId) {
        String version = versionId == null || versionId.isBlank() ? config.version() : versionId;
        requested = version;
        if (config.autoGenerate()) {
            worker.submit(() -> generateAndLoad(version));
        }
    }

    private void generateAndLoad(String requestedVersion) {
        if (!requestedVersion.equals(requested)) {
            return;
        }
        try {
            Path reports = obtainReports(requestedVersion);
            Path versionDir = reports.getParent().getParent();
            String version = versionDir.getFileName().toString();
            if (version.equals(loaded)) {
                status("Using the command grammar for Minecraft " + version, false);
                return;
            }
            RegistryData registries = RegistryData.fromReport(readJson(reports.resolve("registries.json")));
            DataResources resources = dataResources(versionDir, reports);
            downloadClientJar(versionDir);
            DataPackContents vanillaAssets = vanillaAssets(versionDir);
            List<String> translations = translationKeys(versionDir);
            ClassIndex classes = gameClasses(versionDir);
            Map<String, GameArgumentInfo> arguments = gameArguments(classes, version);
            ComponentInfo components = textComponents(classes, version);
            JsonSchema schema = jsonSchema(versionDir, registries, resources, classes, vanillaAssets, components);
            BlockStates blocks = blockStates(reports);
            NbtSchemas nbt = entityNbt(versionDir, classes);
            SchemaHistory history = schemaHistory(versionDir, schema);
            LanguageSupport generated = load(readJson(reports.resolve("commands.json")), registries, resources,
                    schema, arguments, vanillaAssets, blocks, components, nbt, history, translations,
                    "Minecraft " + version);
            if (!requestedVersion.equals(requested)) {
                log.info("Minecraft {} loaded, but another version was asked for meanwhile", version);
                return;
            }
            current = generated;
            loaded = version;
            events.publishEvent(new MinecraftDataChangedEvent(generated, version));
            events.publishEvent(new VanillaFilesChangedEvent(VanillaFiles.of(versionDir, version)));
            status("Loaded command grammar for Minecraft " + version, false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("Could not generate Minecraft data for {}, keeping the current grammar", requestedVersion, e);
            status("Cannot load Minecraft " + requestedVersion + ", using " + current.description() + ": "
                    + e.getMessage(), false);
        }
    }

    /**
     * Downloads the version's official client jar once, cached as {@code <version dir>/client.jar}: its assets and
     * client code describe resource packs. Nothing happens when turned off ({@code intellip.minecraft.client-jar}),
     * offline before the first download, or the download fails; resource pack support then guesses from folder names
     * alone.
     */
    private void downloadClientJar(Path versionDir) {
        Path jar = versionDir.resolve("client.jar");
        if (Files.isRegularFile(jar)) {
            return;
        }
        VersionManifestClient.VersionInfo version = resolved;
        if (!config.clientJar() || version == null || version.clientJar() == null
                || !version.id().equals(versionDir.getFileName().toString())) {
            return;
        }
        try {
            status("Downloading Minecraft " + version.id() + " client.jar (" + version.clientSize() / (1024 * 1024)
                    + " MB) for resource pack support…", true);
            manifest.downloadClientJar(version, jar);
        } catch (IOException e) {
            log.warn("Cannot download the client jar of {}: resource packs are read from folder names only",
                    version.id(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Returns the {@code reports} directory for {@code requestedVersion}, generating it if needed. Offline, the cached
     * reports of that version, else the newest cached ones.
     */
    private Path obtainReports(String requestedVersion) throws IOException, InterruptedException {
        Path cacheDir = config.resolvedCacheDir();
        VersionManifestClient.VersionInfo version;
        resolved = null;
        try {
            status("Resolving Minecraft version '" + requestedVersion + "'…", true);
            version = manifest.resolve(requestedVersion);
            resolved = version;
        } catch (IOException e) {
            Path exact = cacheDir.resolve(requestedVersion).resolve("generated").resolve("reports");
            Optional<Path> cached = Files.isRegularFile(exact.resolve("commands.json")) ? Optional.of(exact)
                    : newestCachedReports(cacheDir);
            if (cached.isPresent()) {
                log.info("Offline ({}), using cached reports {}", e.getMessage(), cached.get());
                return cached.get();
            }
            throw e;
        }

        Path versionDir = cacheDir.resolve(version.id());
        Path reports = versionDir.resolve("generated").resolve("reports");
        if (Files.isRegularFile(reports.resolve("commands.json"))) {
            return reports;
        }
        if (generator.javaFeatureVersion() < version.javaMajorVersion()) {
            throw new IOException("Minecraft " + version.id() + " needs Java " + version.javaMajorVersion()
                    + ", set intellip.minecraft.java-executable");
        }
        Path serverJar = versionDir.resolve("server.jar");
        if (!Files.isRegularFile(serverJar)) {
            status("Downloading Minecraft " + version.id() + " server.jar (" + version.serverSize() / (1024 * 1024) + " MB)…", true);
            manifest.downloadServerJar(version, serverJar);
        }
        status("Running the Minecraft " + version.id() + " data generator…", true);
        generator.generateReports(serverJar, versionDir.resolve("generated"), versionDir.resolve("work"));
        if (!Files.isRegularFile(reports.resolve("commands.json"))) {
            throw new IOException("Data generator produced no commands.json");
        }
        return reports;
    }

    private static Optional<Path> newestCachedReports(Path cacheDir) throws IOException {
        if (!Files.isDirectory(cacheDir)) {
            return Optional.empty();
        }
        try (Stream<Path> versions = Files.list(cacheDir)) {
            return versions.map(dir -> dir.resolve("generated").resolve("reports"))
                    .filter(dir -> Files.isRegularFile(dir.resolve("commands.json")))
                    .max(Comparator.comparing(MinecraftDataService::lastModified));
        }
    }

    private static long lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path.resolve("commands.json")).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    private static LanguageSupport loadBundled() {
        DataResources resources = new DataResources(
                DataPackLayout.fromReport(readResource(FALLBACK + "datapack.json")), DataPackContents.EMPTY);
        return load(readResource(FALLBACK + "commands.json"),
                RegistryData.fromReport(readResource(FALLBACK + "registries.json")), resources, JsonSchema.EMPTY,
                "bundled fallback grammar");
    }

    static LanguageSupport load(JsonObject commands, RegistryData registries, DataResources resources, JsonSchema schema,
                                String description) {
        return load(commands, registries, resources, schema, Map.of(), description);
    }

    static LanguageSupport load(JsonObject commands, RegistryData registries, DataResources resources, JsonSchema schema,
                                Map<String, GameArgumentInfo> arguments, String description) {
        return load(commands, registries, resources, schema, arguments, DataPackContents.EMPTY, description);
    }

    static LanguageSupport load(JsonObject commands, RegistryData registries, DataResources resources, JsonSchema schema,
                                Map<String, GameArgumentInfo> arguments, DataPackContents vanillaAssets,
                                String description) {
        return load(commands, registries, resources, schema, arguments, vanillaAssets, BlockStates.EMPTY, description);
    }

    static LanguageSupport load(JsonObject commands, RegistryData registries, DataResources resources, JsonSchema schema,
                                Map<String, GameArgumentInfo> arguments, DataPackContents vanillaAssets,
                                BlockStates blocks, String description) {
        return load(commands, registries, resources, schema, arguments, vanillaAssets, blocks, ComponentInfo.EMPTY,
                description);
    }

    static LanguageSupport load(JsonObject commands, RegistryData registries, DataResources resources, JsonSchema schema,
                                Map<String, GameArgumentInfo> arguments, DataPackContents vanillaAssets,
                                BlockStates blocks, ComponentInfo components, String description) {
        return load(commands, registries, resources, schema, arguments, vanillaAssets, blocks, components,
                NbtSchemas.EMPTY, description);
    }

    static LanguageSupport load(JsonObject commands, RegistryData registries, DataResources resources, JsonSchema schema,
                                Map<String, GameArgumentInfo> arguments, DataPackContents vanillaAssets,
                                BlockStates blocks, ComponentInfo components, NbtSchemas nbt, String description) {
        return load(commands, registries, resources, schema, arguments, vanillaAssets, blocks, components, nbt,
                SchemaHistory.NONE, description);
    }

    static LanguageSupport load(JsonObject commands, RegistryData registries, DataResources resources, JsonSchema schema,
                                Map<String, GameArgumentInfo> arguments, DataPackContents vanillaAssets,
                                BlockStates blocks, ComponentInfo components, NbtSchemas nbt, SchemaHistory history,
                                String description) {
        return load(commands, registries, resources, schema, arguments, vanillaAssets, blocks, components, nbt, history,
                List.of(), description);
    }

    static LanguageSupport load(JsonObject commands, RegistryData registries, DataResources resources, JsonSchema schema,
                                Map<String, GameArgumentInfo> arguments, DataPackContents vanillaAssets,
                                BlockStates blocks, ComponentInfo components, NbtSchemas nbt, SchemaHistory history,
                                List<String> translations, String description) {
        CommandGrammar grammar = new CommandTreeLoader(
                new ArgumentTypeFactory(registries, arguments, blocks, components, nbt)).load(commands, description);
        return new McFunctionLanguageSupport(grammar, resources,
                new JsonResources(registries, schema, vanillaAssets, blocks, history).withTranslationKeys(translations));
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
            status("Learning data pack JSON from the vanilla data of " + versionDir.getFileName() + "…", true);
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
        Map<String, Map<String, CodecType>> kept = new java.util.LinkedHashMap<>();
        variants.forEach((registry, types) -> {
            List<String> entries = registries.entries(registry);
            if (entries.isEmpty()) {
                kept.put(registry, types);
                return;
            }
            java.util.Set<String> known = new java.util.HashSet<>(entries.stream().map(RegistryData::normalize).toList());
            Map<String, CodecType> filtered = new java.util.LinkedHashMap<>();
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
        Map<String, String> argumentKinds = new java.util.HashMap<>();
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
        addItemComponents(versionDir.resolve("generated/reports/minecraft/components/item"), builder);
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
    static Map<String, com.asdrucorp.intellip.language.json.CodecType> argumentRoots(
            ClassIndex classes, Map<String, com.asdrucorp.intellip.language.json.CodecType> roots,
            Map<String, String> kinds) {
        Map<String, com.asdrucorp.intellip.language.json.CodecType> all = new java.util.HashMap<>(roots);
        try {
            for (GameArgumentInfo info : GameArguments.read(classes).values()) {
                // a parser with no registry reads no inline value of a kind (component, style: SNBT arguments)
                if (info.codec() == null || info.registry() == null) {
                    continue;
                }
                var codec = GameCodecs.describeField(classes, info.codecOwner(), info.codecField());
                if (codec != null && !(codec instanceof com.asdrucorp.intellip.language.json.CodecType.Unknown)) {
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

    private static JsonObject readJson(Path file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static JsonObject readResource(String path) {
        try (InputStream in = MinecraftDataService.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing bundled resource " + path);
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void status(String message, boolean busy) {
        log.info(message);
        events.publishEvent(new MinecraftDataStatusEvent(message, busy));
    }
}
