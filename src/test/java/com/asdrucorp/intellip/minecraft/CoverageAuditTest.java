package com.asdrucorp.intellip.minecraft;

import com.asdrucorp.intellip.language.GameKnowledge;

import com.asdrucorp.intellip.language.BlockStates;
import com.asdrucorp.intellip.language.CommandGrammar;
import com.asdrucorp.intellip.language.CommandTreeLoader;
import com.asdrucorp.intellip.language.CompletionItem;
import com.asdrucorp.intellip.language.CompletionResult;
import com.asdrucorp.intellip.language.DataPackContents;
import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.Languages;
import com.asdrucorp.intellip.language.McFunctionLanguageSupport;
import com.asdrucorp.intellip.language.ParseSource;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.asdrucorp.intellip.language.argument.GameArgumentInfo;
import com.asdrucorp.intellip.language.argument.GreedyTokenArgument;
import com.asdrucorp.intellip.language.argument.ResourceArgument;
import com.asdrucorp.intellip.language.argument.SelectorOptions;
import com.asdrucorp.intellip.language.bytecode.ClassIndex;
import com.asdrucorp.intellip.language.bytecode.GameArguments;
import com.asdrucorp.intellip.language.bytecode.GameCodecs;
import com.asdrucorp.intellip.language.bytecode.GameComponents;
import com.asdrucorp.intellip.language.bytecode.GameNbt;
import com.asdrucorp.intellip.language.component.ComponentInfo;
import com.asdrucorp.intellip.language.json.AssetKinds;
import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.JsonDocument;
import com.asdrucorp.intellip.language.json.JsonNode;
import com.asdrucorp.intellip.language.json.JsonResources;
import com.asdrucorp.intellip.language.json.JsonSchema;
import com.asdrucorp.intellip.language.json.SchemaHistory;
import com.asdrucorp.intellip.language.json.Shape;
import com.asdrucorp.intellip.language.nbt.NbtSchemas;
import com.asdrucorp.intellip.language.nbt.NbtType;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolKey;
import com.asdrucorp.intellip.language.symbol.SymbolKind;
import com.asdrucorp.intellip.language.symbol.SymbolUse;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Measures, against the real game ({@code ~/.intellip/minecraft/<version>/}), how much of what a pack can contain the IDE
 * completes and links, instead of claiming it. Six areas:
 * <ol>
 *     <li>JSON rebuilt by completion: at every key and string value of every vanilla data file and client jar asset, the
 *     caret is put at the start of the token; what vanilla wrote must be among the suggestions.</li>
 *     <li>JSON links: with vanilla's own files as the project's, every string naming an existing vanilla file must link
 *     to it.</li>
 *     <li>Commands: every argument node of {@code commands.json}: its parser, the argument type the IDE made of it, whether
 *     completion offers anything there and whether data pack kinds link.</li>
 *     <li>Codec fields nobody writes: every field of every record codec reachable from a pack file, every text component
 *     field and action, every item component and every entity and block entity NBT key must be reachable in
 *     completion.</li>
 *     <li>File kinds: every folder and extension of the vanilla data pack and resource pack, and which language the IDE
 *     opens it with.</li>
 *     <li>Unknowns: what the readers gave up on (incomplete NBT compounds, codec positions read as unknown, dispatch types
 *     without a variant, parsers without a description), counted.</li>
 * </ol>
 * Writes {@code target/coverage-report.md}. Every gap must be listed, with a reason, in
 * {@code src/test/resources/coverage-allowlist.txt}; a new gap fails the test. Skipped where no version with its server
 * jar and reports is cached (CI, a fresh checkout); tests stay offline.
 */
class CoverageAuditTest {

    static final Path REPORT = Path.of("target", "coverage-report.md");
    private static final String ALLOW_LIST = "/coverage-allowlist.txt";
    /** At most this many distinct tokens are completed per JSON position (kind + path); the rest are counted, not run. */
    static final int SAMPLE = 40;
    /** Distinct ids a position needs before ids that are registry entries and files at once are judged as files. */
    static final int MIN_AMBIGUOUS = 25;

    @Test
    void everyGapIsKnown() throws IOException {
        List<Path> versions = cachedVersions();
        List<Allowed> allowed = allowList();
        StringBuilder report = new StringBuilder();
        report.append("""
                # intelliP coverage audit

                Written by `CoverageAuditTest` from the real game jars cached in `~/.intellip/minecraft/`. \
                Each gap is triaged in `src/test/resources/coverage-allowlist.txt`: **bug** (the IDE should \
                do it and does not), **unreadable** (the game's code or reports do not say it in a way the \
                readers follow), **free-form** (any value goes: names, texts, numbers), **by-design** \
                (deliberately left out). A gap without an entry fails the test.

                """);
        Set<String> unlisted = new TreeSet<>();
        Set<Allowed> used = new HashSet<>();
        for (Path version : versions) {
            Audit audit = new Audit(version);
            long started = System.nanoTime();
            audit.run();
            audit.write(report, allowed, (System.nanoTime() - started) / 1_000_000_000);
            for (Gap gap : audit.gaps.values()) {
                Allowed entry = match(allowed, gap.id());
                if (entry == null) {
                    unlisted.add(gap.id());
                } else {
                    used.add(entry);
                }
            }
        }
        List<Allowed> stale = allowed.stream().filter(entry -> !used.contains(entry)).toList();
        if (!stale.isEmpty()) {
            report.append("""
                    ## Allow-list lines no gap matched (fixed? delete them)

                    """);
            stale.forEach(entry -> report.append("- `").append(entry.glob()).append("`\n"));
        }
        Files.createDirectories(REPORT.getParent());
        Files.writeString(REPORT, report, StandardCharsets.UTF_8);
        assertThat(unlisted).as("gaps not in coverage-allowlist.txt (see " + REPORT.toAbsolutePath() + ")").isEmpty();
    }

    // ---------------------------------------------------------------------------------------------------------------

    /** One gap: what is missing, how often, and a few examples. {@code id} is {@code area: key}. */
    static final class Gap {
        final String area;
        final String key;
        int count;
        final Set<String> examples = new LinkedHashSet<>();

        Gap(String area, String key) {
            this.area = area;
            this.key = key;
        }

        String id() {
            return area + ": " + key;
        }
    }

    /** A measured area: how many things were checked and how many passed. */
    static final class Score {
        long checked;
        long passed;
        long skipped;
        String note = "";

        String percent() {
            return checked == 0 ? "n/a" : String.format(Locale.ROOT, "%.1f%%", 100.0 * passed / checked);
        }
    }

    record Allowed(Pattern pattern, String glob, String triage, String reason) {
    }

    static final class Audit {
        final Path version;
        final String name;
        final Map<String, Gap> gaps = new LinkedHashMap<>();
        final Map<String, Score> scores = new LinkedHashMap<>();
        final List<String> notes = new ArrayList<>();
        final List<String[]> parserRows = new ArrayList<>();
        final List<String[]> fileRows = new ArrayList<>();
        final Map<String, Long> unknowns = new LinkedHashMap<>();

        RegistryData registries;
        DataResources resources;
        DataPackLayout layout;
        List<String> dataFiles;
        List<String> assetFiles;
        Set<String> dataFileSet;
        ClassIndex classes;
        ComponentInfo components;
        NbtSchemas nbt;
        GameCodecs.Result codecs;
        SelectorOptions selectors;
        /** Kind, tag kind ({@code #kind}), asset folder ({@code assets/x}) or registry, with the entry points offering its ids. */
        final List<String[]> kindRows = new ArrayList<>();
        Map<String, GameArgumentInfo> arguments;
        JsonSchema schema;
        CommandGrammar grammar;
        /** The version's languages knowing every vanilla file as the project's. */
        Languages audited;
        LanguageSupport support;
        /** File id ({@code minecraft:stone}, {@code #minecraft:logs}, {@code minecraft:font/x.png}) → where it is. */
        final Map<String, Set<String>> fileIds = new HashMap<>();
        final Set<String> registryEntries = new HashSet<>();
        /** File id → the kinds of the files it names ({@code minecraft:recipe}, {@code assets/items}). */
        final Map<String, Set<String>> idKinds = new HashMap<>();
        /**
         * Kinds whose files mirror a registry, one per entry ({@code assets/items}, {@code assets/blockstates}): an id of
         * such a file is first of all the registry entry.
         */
        final Set<String> mirrorKinds = new HashSet<>();

        Audit(Path version) {
            this.version = version;
            this.name = version.getFileName().toString();
        }

        void run() throws IOException {
            load();
            jsonCompletionAndLinks();
            commands();
            rebuildEverywhere();
            for (Rebuild rebuild : List.of(jsonFiles, inlineValues, itemValues, texts)) {
                finishLinks(rebuild);
            }
            codecFields();
            textComponents();
            itemComponents();
            nbtKeys();
            fileKinds();
            selectorOptions();
            crossReferences();
            unknowns();
        }

        Score score(String area) {
            return scores.computeIfAbsent(area, a -> new Score());
        }

        void gap(String area, String key, String example) {
            Gap gap = gaps.computeIfAbsent(area + ": " + key, k -> new Gap(area, key));
            gap.count++;
            if (example != null && gap.examples.size() < 6) {
                gap.examples.add(example);
            }
        }

        // -------------------------------------------------------------------------------------------------- loading

        void load() throws IOException {
            Path reports = version.resolve("generated/reports");
            registries = RegistryData.fromReport(json(reports.resolve("registries.json")));
            resources = VersionLoader.dataResources(version, reports);
            layout = resources.layout();
            DataPackContents assets = VersionLoader.vanillaAssets(version);
            classes = VersionLoader.gameClasses(version);
            components = GameComponents.read(classes);
            arguments = GameArguments.read(classes);
            nbt = GameNbt.read(classes);
            codecs = GameCodecs.read(classes);
            schema = VersionLoader.learnJsonSchema(version, registries, resources, classes, assets, components);
            BlockStates blocks = VersionLoader.blockStates(reports);
            selectors = GameArguments.selectorOptions(classes);
            GameKnowledge game = GameKnowledge.EMPTY.withRegistries(registries).withResources(resources)
                    .withArguments(arguments).withBlocks(blocks).withComponents(components).withNbt(nbt)
                    .withSelectorOptions(selectors);
            grammar = new CommandTreeLoader(new ArgumentTypeFactory(game))
                    .load(json(reports.resolve("commands.json")), "audit " + name);
            dataFiles = VanillaDataPack.files(version);
            assetFiles = VanillaDataPack.assetFiles(version);
            dataFileSet = new HashSet<>(dataFiles);
            audited = new Languages(grammar, game.withSchema(schema).withVanillaAssets(assets)
                    .withTranslations(VersionLoader.translationKeys(version)))
                    .withDataPackFiles(dataFiles).withResourcePackFiles(assetFiles).withSymbols(probeSymbols());
            support = audited.functions();
            registries.registries().values().forEach(entries -> entries.forEach(
                    entry -> registryEntries.add(RegistryData.normalize(entry))));
            for (String file : dataFiles) {
                layout.locate(file).ifPresent(found -> {
                    String id = (found.tag() ? "#" : "") + found.id();
                    fileIds.computeIfAbsent(id, k -> new TreeSet<>()).add("data/" + file);
                    idKinds.computeIfAbsent(id, k -> new HashSet<>())
                            .add((found.tag() ? "tags/" : "") + found.kind().id());
                });
            }
            for (String file : assetFiles) {
                String[] parts = file.split("/", 3);
                if (parts.length < 3) {
                    continue;
                }
                String rest = parts[2];
                fileIds.computeIfAbsent(parts[0] + ":" + rest, k -> new TreeSet<>()).add("assets/" + file);
                int dot = rest.lastIndexOf('.');
                if (dot <= rest.lastIndexOf('/')) {
                    idKinds.computeIfAbsent(parts[0] + ":" + rest, k -> new HashSet<>()).add("assets/" + parts[1]);
                } else {
                    fileIds.computeIfAbsent(parts[0] + ":" + rest.substring(0, dot), k -> new TreeSet<>())
                            .add("assets/" + file);
                    idKinds.computeIfAbsent(parts[0] + ":" + rest.substring(0, dot), k -> new HashSet<>())
                            .add("assets/" + parts[1]);
                }
            }
            Map<String, long[]> perKind = new HashMap<>();
            idKinds.forEach((id, kinds) -> kinds.forEach(kind -> {
                long[] counts = perKind.computeIfAbsent(kind, k -> new long[2]);
                counts[0]++;
                counts[1] += registryEntries.contains(id) ? 1 : 0;
            }));
            perKind.forEach((kind, counts) -> {
                if (counts[1] >= 0.85 * counts[0]) {
                    mirrorKinds.add(kind);
                }
            });
        }

        // ---------------------------------------------------------------------------------------- 1 + 2: JSON

        /**
         * One way of writing what vanilla writes (a JSON file, a value inline in a command …): every key and string value
         * of vanilla content written that way must be offered by completion where it stands, and every id of a vanilla
         * file must link. The scores and gap areas it counts under; the results so far, per position.
         */
        static final class Rebuild {

            final String keys;
            final String values;
            final String links;
            final String gapPrefix;
            final Map<String, Boolean> keyResults = new HashMap<>();
            final Map<String, Boolean> valueResults = new HashMap<>();
            final Map<String, Integer> sampled = new HashMap<>();
            final Set<String> noKeys = new HashSet<>();
            final Set<String> noValues = new HashSet<>();
            final Set<String> literalOnly = new HashSet<>();
            final Map<String, Boolean> linkResults = new HashMap<>();
            /**
             * Per position: the ids that name a vanilla file but are registry entries too (a recipe is named like its
             * item), judged once every value is seen (see {@link Audit#finishLinks}).
             */
            final Map<String, Ambiguous> ambiguous = new LinkedHashMap<>();
            /** Positions where some id is a registry entry and names no file: they name registry entries, not files. */
            final Set<String> registryPositions = new HashSet<>();

            Rebuild(String keys, String values, String links, String gapPrefix) {
                this.keys = keys;
                this.values = values;
                this.links = links;
                this.gapPrefix = gapPrefix;
            }
        }

        /** The links of one position whose ids are files and registry entries at once: occurrences, links, misses. */
        static final class Ambiguous {
            long checked;
            long passed;
            /** The kinds every id seen here names a file of; null before the first. */
            Set<String> kinds;
            final Set<String> distinct = new HashSet<>();
            final Map<String, String> missed = new LinkedHashMap<>();
        }

        /** Completion and links of the text the walk rebuilds, at offsets of that text. */
        interface Target {

            CompletionResult complete(String text, int caret);

            Optional<DocumentLink> linkAt(String text, int offset);
        }

        final Rebuild jsonFiles = new Rebuild("1. JSON keys rebuilt by completion",
                "1. JSON string values rebuilt by completion", "2. JSON links to vanilla files", "json");

        void jsonCompletionAndLinks() throws IOException {
            VanillaDataPack.readJsonFiles(version, (path, content) -> jsonFile("data", path, read(content)));
            VanillaDataPack.readAssetJsonFiles(version, (path, content) -> jsonFile("assets", path, read(content)));
            score("1. JSON keys rebuilt by completion").note = "distinct tokens per position completed (ids of files and registry entries must come from a reference, not a learned string): at most "
                    + SAMPLE + " (rest counted as skipped)";
            score("1. JSON string values rebuilt by completion").note = score("1. JSON keys rebuilt by completion").note;
            score("2. JSON links to vanilla files").note = "strings naming a vanilla file (`#ns:tag`, or an id with `:` or `/`"
                    + " that only files have); ids that are also registry entries count only where every id of the position names a file";
        }

        void jsonFile(String root, String path, String text) {
            String kind = root.equals("data")
                    ? layout.locate(path).map(f -> f.tag() ? "tags/" + f.kind().id() : f.kind().id()).orElse("data")
                    : AssetKinds.ofAssetPath(path).orElse("assets");
            JsonDocument document = JsonDocument.parse(text);
            if (document.root() == null) {
                return;
            }
            if (root.equals("data") && textSamples.size() < TEXT_SAMPLES) {
                collectTexts(JsonParser.parseString(text));
            }
            List<String> inlined = inlineSamples.computeIfAbsent(kind, k -> new ArrayList<>());
            if (root.equals("data") && inlined.size() < INLINE_SAMPLES) {
                inlined.add(JsonParser.parseString(text).toString());
            }
            LanguageSupport file = audited.forFile("/audit/" + root + "/" + path);
            visit(jsonFiles, new Target() {
                public CompletionResult complete(String t, int caret) {
                    return file.complete(t, caret);
                }

                public Optional<DocumentLink> linkAt(String t, int offset) {
                    return file.linkAt(t, offset);
                }
            }, text, document.root(), kind, "");
        }

        void visit(Rebuild r, Target file, String text, JsonNode node, String kind, String at) {
            switch (node) {
                case JsonNode.ObjectNode object -> {
                    for (JsonNode.Member member : object.members()) {
                        String segment = checkKey(r, file, text, member.key(), kind, at);
                        String child = at.isEmpty() ? segment : at + "." + segment;
                        if (member.value() instanceof JsonNode.StringNode string) {
                            checkValue(r, file, text, string, kind, child);
                        }
                        if (member.value() != null) {
                            visit(r, file, text, member.value(), kind, child);
                        }
                    }
                }
                case JsonNode.ArrayNode array -> {
                    for (JsonNode item : array.items()) {
                        if (item instanceof JsonNode.StringNode string) {
                            checkValue(r, file, text, string, kind, at + "[]");
                        }
                        visit(r, file, text, item, kind, at + "[]");
                    }
                }
                default -> {
                }
            }
        }

        /** Completes at the key; the path segment below it: the key, or {@code *} where no key is offered (free names). */
        String checkKey(Rebuild r, Target file, String text, JsonNode.StringNode key, String kind, String at) {
            Score score = score(r.keys);
            String position = kind + " " + (at.isEmpty() ? "(root)" : at);
            String cacheKey = position + "\u0000" + key.value();
            Boolean known = r.keyResults.get(cacheKey);
            if (known == null) {
                if (r.sampled.merge("K" + position, 1, Integer::sum) > SAMPLE) {
                    score.skipped++;
                    return r.noKeys.contains(position) ? "*" : key.value();
                }
                CompletionResult result = file.complete(text, key.contentStart());
                if (result.items().isEmpty()) {
                    r.noKeys.add(position);
                }
                known = offers(result, key.value());
                r.keyResults.put(cacheKey, known);
            }
            score.checked++;
            if (known) {
                score.passed++;
                return key.value();
            }
            if (r.noKeys.contains(position)) {
                gap(r.gapPrefix + "-key", position + ".* [no keys offered]", key.value());
                return "*";
            }
            gap(r.gapPrefix + "-key", position + "." + key.value() + " [not offered]", null);
            return key.value();
        }

        void checkValue(Rebuild r, Target file, String text, JsonNode.StringNode value, String kind, String at) {
            checkLink(r, file, text, value, kind, at);
            Score score = score(r.values);
            String position = kind + " " + at;
            String cacheKey = position + "\u0000" + value.value();
            Boolean known = r.valueResults.get(cacheKey);
            if (known == null) {
                if (r.sampled.merge("V" + position, 1, Integer::sum) > SAMPLE) {
                    score.skipped++;
                    return;
                }
                CompletionResult result = file.complete(text, value.contentStart());
                // An id of a file or registry entry offered only as a string vanilla wrote here proves nothing: the
                // schema learned that string from this very file. It must come from what the position names.
                known = namesSomething(value.value()) ? offersNamed(result, value.value()) : offers(result, value.value());
                r.valueResults.put(cacheKey, known);
                if (result.items().isEmpty()) {
                    r.noValues.add(cacheKey);
                } else if (!known && offers(result, value.value())) {
                    r.literalOnly.add(cacheKey);
                }
            }
            score.checked++;
            if (known) {
                score.passed++;
            } else {
                gap(r.gapPrefix + "-value", position + (r.noValues.contains(cacheKey) ? " [no suggestions]"
                        : r.literalOnly.contains(cacheKey) ? " [only as a learned string, no reference]"
                        : " [not among suggestions]"), abbreviate(value.value()));
            }
        }

        void checkLink(Rebuild r, Target file, String text, JsonNode.StringNode value, String kind, String at) {
            String written = value.value();
            if (written.isEmpty() || written.length() > 200) {
                return;
            }
            boolean tag = written.startsWith("#");
            // a bare word ("y", "gui", "black") or "#name" without a namespace (a model's texture variable) is too
            // likely something else to count as naming a file
            if (tag ? !written.contains(":") : !written.contains(":") && !written.contains("/")) {
                return;
            }
            String id = (tag ? "#" : "") + RegistryData.normalize(tag ? written.substring(1) : written);
            Set<String> files = fileIds.get(id);
            Score score = score(r.links);
            String position = kind + " " + at;
            if (files == null) {
                if (!tag && registryEntries.contains(id)) {
                    r.registryPositions.add(position);
                }
                return;
            }
            String cacheKey = position + "\u0000" + written;
            Boolean linked = r.linkResults.get(cacheKey);
            if (linked == null) {
                Optional<DocumentLink> link = file.linkAt(text, value.contentStart() + 1);
                linked = link.isPresent() && files.contains(target(link.get()));
                r.linkResults.put(cacheKey, linked);
            }
            if (!tag && registryEntries.contains(id)) {
                Ambiguous pending = r.ambiguous.computeIfAbsent(position, k -> new Ambiguous());
                Set<String> kinds = idKinds.getOrDefault(id, Set.of());
                if (pending.kinds == null) {
                    pending.kinds = new HashSet<>(kinds);
                } else {
                    pending.kinds.retainAll(kinds);
                }
                pending.checked++;
                pending.distinct.add(id);
                if (linked) {
                    pending.passed++;
                } else {
                    pending.missed.putIfAbsent(written, files.iterator().next());
                }
                return;
            }
            score.checked++;
            if (linked) {
                score.passed++;
            } else {
                gap(r.gapPrefix + "-link", position, written + " -> " + files.iterator().next());
            }
        }

        /**
         * Ids that are registry entries and files at once ({@code minecraft:oak_planks}: an item and a recipe), judged by
         * their position: where some other id names a registry entry but no file, or the only kind of file every id
         * names mirrors a registry (an item's {@code items/} file), the position names registry entries and is skipped;
         * where every id (at least {@value #MIN_AMBIGUOUS} distinct) names a file of one kind (advancement
         * {@code rewards.recipes}), each must link.
         */
        void finishLinks(Rebuild r) {
            Score score = score(r.links);
            r.ambiguous.forEach((position, pending) -> {
                Set<String> kinds = new HashSet<>(pending.kinds);
                kinds.removeAll(mirrorKinds);
                // a few ids tell nothing: blocks of a feature all have recipes, a type is named like a font (uniform)
                if (r.registryPositions.contains(position) || kinds.isEmpty()
                        || pending.distinct.size() < MIN_AMBIGUOUS) {
                    score.skipped += pending.checked;
                    return;
                }
                score.checked += pending.checked;
                score.passed += pending.passed;
                pending.missed.forEach((written, file) -> gap(r.gapPrefix + "-link", position, written + " -> " + file));
            });
            r.ambiguous.clear();
        }

        /** A value written as a full id ({@code ns:path}, {@code #ns:tag}) of a vanilla file or registry entry. */
        boolean namesSomething(String written) {
            boolean tag = written.startsWith("#");
            String bare = tag ? written.substring(1) : written;
            if (!bare.contains(":") || bare.contains(" ") || bare.length() > 200) {
                return false;
            }
            String id = RegistryData.normalize(bare);
            return fileIds.containsKey((tag ? "#" : "") + id) || !tag && registryEntries.contains(id);
        }

        static String target(DocumentLink link) {
            return switch (link.root()) {
                case DATA -> "data/" + link.path();
                case ASSETS -> "assets/" + link.path();
                default -> "";
            };
        }

        // ------------------------------------------------------------------------------------------- 3: commands

        /** Per parser id: nodes, nodes completing, nodes checked for links, nodes linking, the type. */
        final Map<String, int[]> parserStats = new TreeMap<>();
        final Map<String, String> parserTypes = new TreeMap<>();

        void commands() {
            CommandNode<ParseSource> root = grammar.dispatcher().getRoot();
            for (CommandNode<ParseSource> command : root.getChildren()) {
                walk(command, command.getName(), command.getName(), 0);
            }
            Score nodes = score("3. Command argument nodes with completion");
            Score links = score("3. Command data pack arguments that link");
            nodes.note = "an argument node completes when the line reaching it offers a value of that node";
            links.note = "a value naming a vanilla file of the argument's kind, with vanilla data as the project's";
            for (Map.Entry<String, int[]> entry : parserStats.entrySet()) {
                int[] stats = entry.getValue();
                String parser = entry.getKey();
                String type = parserTypes.get(parser);
                parserRows.add(new String[]{parser, type, String.valueOf(stats[0]), stats[1] + "/" + stats[0],
                        stats[2] == 0 ? "–" : stats[3] + "/" + stats[2]});
                if (type.startsWith("GreedyTokenArgument")) {
                    gap("command-parser", parser + " [greedy fallback]", null);
                } else if (type.contains("lenient")) {
                    gap("command-parser", parser + " [lenient: any token]", null);
                }
            }
        }

        void walk(CommandNode<ParseSource> node, String line, String path, int depth) {
            if (depth > 40) {
                return;
            }
            long argumentChildren = node.getChildren().stream()
                    .filter(c -> c instanceof ArgumentCommandNode<ParseSource, ?>).count();
            for (CommandNode<ParseSource> child : node.getChildren()) {
                if (child instanceof LiteralCommandNode<ParseSource> literal) {
                    walk(literal, line + " " + literal.getLiteral(), path + " " + literal.getLiteral(), depth + 1);
                    continue;
                }
                ArgumentCommandNode<ParseSource, ?> argument = (ArgumentCommandNode<ParseSource, ?>) child;
                String parser = grammar.parserId(argument.getType());
                parserTypes.putIfAbsent(parser, describe(argument.getType()));
                int[] stats = parserStats.computeIfAbsent(parser, p -> new int[4]);
                stats[0]++;
                String prefix = line + " ";
                CompletionResult result = support.complete(prefix, prefix.length());
                List<CompletionItem> mine = result.items().stream()
                        .filter(item -> item.kind() == CompletionItem.Kind.VALUE
                                && (item.detail().startsWith("<" + argument.getName() + ">")
                                || argumentChildren == 1
                                // a sibling of the same parser offered it first ('teleport ' offers '@a' once, as
                                // <destination>'s): the item is listed once, but this node takes it as well
                                || sameParserSibling(node, item.detail(), parser) && reads(argument.getType(), item.insertText())
                                // a suggestion's tooltip replaces the detail: then the type must read it
                                || !item.detail().startsWith("<") && reads(argument.getType(), item.insertText())))
                        .toList();
                Score score = score("3. Command argument nodes with completion");
                score.checked++;
                String here = path + " <" + argument.getName() + ">";
                if (!mine.isEmpty()) {
                    score.passed++;
                    stats[1]++;
                } else {
                    // resource locations name many things: which one is told by the node's name
                    gap("command-completion", parser.equals("minecraft:resource_location")
                            ? parser + " <" + argument.getName() + ">" : parser, here);
                }
                links(argument, prefix, mine, stats, here);
                inline(argument, prefix, here);
                String sample = sample(argument.getType(), mine);
                if (sample == null) {
                    if (!argument.getChildren().isEmpty()) {
                        gap("command-unreached", here, "no value to continue with");
                    }
                    continue;
                }
                walk(argument, prefix + sample, here, depth + 1);
            }
        }

        /**
         * An argument that takes a data pack file's value inline ({@code item modify … {function:…}}): its keys complete
         * after {@code {}, and one level down after the first key that holds an object or list.
         */
        void inline(ArgumentCommandNode<ParseSource, ?> argument, String prefix, String here) {
            if (!(argument.getType() instanceof ResourceArgument resource) || !resource.inline()
                    || resource.resourceKind() == null) {
                return;
            }
            String parser = grammar.parserId(argument.getType());
            Score score = score("3. Inline values ({…}) with key completion");
            score.note = "`ResourceOrIdArgument` parsers: keys of the kind's schema after `{`";
            score.checked++;
            List<CompletionItem> keys = support.complete(prefix + "{", prefix.length() + 1).items();
            if (keys.isEmpty()) {
                gap("inline-value", parser + " " + resource.resourceKind(), here);
            } else {
                score.passed++;
            }
            rebuildInline(argument, prefix, resource.resourceKind());
            // vanilla files of the kind, written inline (JSON is SNBT too), must give no problem
            Score valid = score("3. Vanilla files written inline without a problem");
            valid.note = "up to " + INLINE_SAMPLES + " vanilla files of the argument's kind per argument node, compact";
            for (String sample : inlineSamples.getOrDefault(resource.resourceKind(), List.of())) {
                valid.checked++;
                String line = prefix + sample;
                List<Diagnostic> problems = support.diagnose(line).stream()
                        .filter(problem -> problem.end() > prefix.length())
                        // the line stops at this argument: arguments after it are missing, not wrong
                        .filter(problem -> !problem.message().startsWith("Incomplete command")).toList();
                if (problems.isEmpty()) {
                    valid.passed++;
                } else {
                    Diagnostic first = problems.getFirst();
                    gap("inline-problem", parser + " " + first.message().replaceAll("'[^']*'", "'…'"),
                            here + " " + line.substring(first.start(), Math.min(line.length(), first.end() + 20)));
                }
            }
        }

        final Rebuild inlineValues = new Rebuild("6. Inline values: keys rebuilt by completion",
                "6. Inline values: string values rebuilt by completion", "6. Inline values: links to vanilla files",
                "inline");

        /**
         * Vanilla files of the argument's kind written inline after {@code prefix}, rebuilt token by token like JSON files:
         * what a file of the kind holds, the command takes too.
         */
        void rebuildInline(ArgumentCommandNode<ParseSource, ?> argument, String prefix, String kind) {
            String parser = grammar.parserId(argument.getType());
            Target command = new Target() {
                public CompletionResult complete(String text, int caret) {
                    CompletionResult result = support.complete(prefix + text, prefix.length() + caret);
                    return new CompletionResult(result.replaceStart() - prefix.length(), result.items());
                }

                public Optional<DocumentLink> linkAt(String text, int offset) {
                    return support.linkAt(prefix + text, prefix.length() + offset);
                }
            };
            for (String sample : inlineSamples.getOrDefault(kind, List.of())) {
                JsonDocument document = JsonDocument.parse(sample);
                if (document.root() != null) {
                    visit(inlineValues, command, sample, document.root(), parser, "");
                }
            }
        }

        // ------------------------------------------------------- 7: vanilla content rebuilt where commands take it

        /**
         * Whatever vanilla writes, written the way commands take it, rebuilt by completion token by token and checked for
         * problems: default item components ({@code give @s <item>[…]}), text components of vanilla files
         * ({@code tellraw @s …}), block states ({@code setblock ~ ~ ~ <block>[…]}). The totals come from the game's own
         * data, so a place the IDE does not serve shows as a gap instead of not being counted.
         */
        void rebuildEverywhere() throws IOException {
            itemComponentsRebuilt();
            textComponentsRebuilt();
            blockStatesRebuilt();
        }

        final Rebuild itemValues = new Rebuild("7. Item component values: keys rebuilt by completion",
                "7. Item component values: string values rebuilt by completion",
                "7. Item component values: links to vanilla files", "item-component");
        final Rebuild texts = new Rebuild("7. Text components in tellraw: keys rebuilt by completion",
                "7. Text components in tellraw: string values rebuilt by completion",
                "7. Text components in tellraw: links to vanilla files", "text-component");
        final Set<String> textSamples = new LinkedHashSet<>();
        static final int TEXT_SAMPLES = 600;

        /** Every object of vanilla JSON naming text content ({@code translate}, {@code text}): a text component. */
        void collectTexts(JsonElement element) {
            if (element.isJsonArray()) {
                element.getAsJsonArray().forEach(this::collectTexts);
            } else if (element.isJsonObject()) {
                JsonObject object = element.getAsJsonObject();
                if ((object.has("translate") || object.has("text")) && textSamples.size() < TEXT_SAMPLES) {
                    String compact = object.toString();
                    if (compact.length() < 400) {
                        textSamples.add(compact);
                    }
                    return;
                }
                object.entrySet().forEach(entry -> collectTexts(entry.getValue()));
            }
        }

        /** {@code text} written after {@code prefix}: completion and links at offsets of {@code text}. */
        Target after(String prefix) {
            return after(prefix, "");
        }

        /** The same, links asked in the finished line: {@code suffix} closes what {@code prefix} opened. */
        Target after(String prefix, String suffix) {
            return new Target() {
                public CompletionResult complete(String text, int caret) {
                    CompletionResult result = support.complete(prefix + text, prefix.length() + caret);
                    return new CompletionResult(result.replaceStart() - prefix.length(), result.items());
                }

                public Optional<DocumentLink> linkAt(String text, int offset) {
                    return support.linkAt(prefix + text + suffix, prefix.length() + offset);
                }
            };
        }

        /** {@code line} gives no problem past {@code from}; else a gap of {@code area}, keyed by the message. */
        boolean clean(String score, String area, String line, int from, String what) {
            Score counted = score(score);
            counted.checked++;
            List<Diagnostic> problems = support.diagnose(line).stream().filter(p -> p.end() > from).toList();
            if (problems.isEmpty()) {
                counted.passed++;
                return true;
            }
            Diagnostic first = problems.getFirst();
            gap(area, what + " " + first.message().replaceAll("'[^']*'", "'…'"),
                    abbreviate(line.substring(Math.max(0, first.start() - 30), Math.min(line.length(), first.end() + 30))));
            return false;
        }

        void itemComponentsRebuilt() throws IOException {
            Path folder = version.resolve("generated/reports/minecraft/components/item");
            if (!Files.isDirectory(folder)) {
                return;
            }
            Score names = score("7. Item component names rebuilt by completion");
            names.note = "every item's default components (data generator report) written as `give @s <item>[name=value,…]`";
            Map<String, Boolean> nameResults = new HashMap<>();
            List<Path> files;
            try (var listed = Files.list(folder)) {
                files = listed.sorted().toList();
            }
            for (Path file : files) {
                String item = "minecraft:" + file.getFileName().toString().replace(".json", "");
                JsonObject report = json(file);
                JsonObject components = report.has("components") ? report.getAsJsonObject("components") : report;
                StringBuilder line = new StringBuilder("give @s " + item + "[");
                boolean first = true;
                for (Map.Entry<String, JsonElement> component : components.entrySet()) {
                    if (!first) {
                        line.append(',');
                    }
                    first = false;
                    String name = component.getKey();
                    String before = line.toString();
                    Boolean offered = nameResults.get(name);
                    if (offered == null) {
                        offered = offers(support.complete(before, before.length()), name)
                                || offers(support.complete(before, before.length()), name.replaceFirst("^minecraft:", ""));
                        nameResults.put(name, offered);
                        names.checked++;
                        if (offered) {
                            names.passed++;
                        } else {
                            gap("item-component-name", name, item);
                        }
                    }
                    line.append(name).append('=');
                    String value = component.getValue().toString();
                    JsonDocument document = JsonDocument.parse(value);
                    if (document.root() != null) {
                        visit(itemValues, after(line.toString(), "]"), value, document.root(), name, "");
                    }
                    line.append(value);
                }
                line.append(']');
                clean("7. Vanilla item components in give without a problem", "item-component-problem",
                        line.toString(), ("give @s " + item).length(), "");
            }
        }

        void textComponentsRebuilt() {
            String prefix = "tellraw @s ";
            for (String sample : textSamples) {
                JsonDocument document = JsonDocument.parse(sample);
                if (document.root() != null) {
                    visit(texts, after(prefix), sample, document.root(), "tellraw", "");
                }
                clean("7. Vanilla text components in tellraw without a problem", "text-component-problem",
                        prefix + sample, prefix.length(), "");
            }
            score("7. Vanilla text components in tellraw without a problem").note =
                    "objects of vanilla data files that name `translate` or `text`, up to " + TEXT_SAMPLES;
        }

        void blockStatesRebuilt() throws IOException {
            Path report = version.resolve("generated/reports/blocks.json");
            if (!Files.exists(report)) {
                return;
            }
            Score names = score("7. Block state names and values rebuilt by completion");
            names.note = "each block's default state (blocks.json) written as `setblock ~ ~ ~ <block>[name=value,…]`";
            for (Map.Entry<String, JsonElement> block : json(report).entrySet()) {
                JsonObject described = block.getValue().getAsJsonObject();
                if (!described.has("properties")) {
                    continue;
                }
                JsonObject state = null;
                for (JsonElement candidate : described.getAsJsonArray("states")) {
                    if (candidate.getAsJsonObject().has("default")
                            && candidate.getAsJsonObject().get("default").getAsBoolean()) {
                        state = candidate.getAsJsonObject().getAsJsonObject("properties");
                    }
                }
                if (state == null) {
                    continue;
                }
                StringBuilder line = new StringBuilder("setblock ~ ~ ~ " + block.getKey() + "[");
                boolean first = true;
                for (Map.Entry<String, JsonElement> property : state.entrySet()) {
                    if (!first) {
                        line.append(',');
                    }
                    first = false;
                    String before = line.toString();
                    names.checked++;
                    if (offers(support.complete(before, before.length()), property.getKey())) {
                        names.passed++;
                    } else {
                        gap("block-state", "name", block.getKey() + " " + property.getKey());
                    }
                    line.append(property.getKey()).append('=');
                    String atValue = line.toString();
                    String value = property.getValue().getAsString();
                    names.checked++;
                    if (offers(support.complete(atValue, atValue.length()), value)) {
                        names.passed++;
                    } else {
                        gap("block-state", "value", block.getKey() + " " + property.getKey() + "=" + value);
                    }
                    line.append(value);
                }
                line.append(']');
                clean("7. Block default states in setblock without a problem", "block-state-problem",
                        line.toString(), "setblock ~ ~ ~ ".length(), "");
            }
        }

        /** Vanilla data files by kind, compact, for {@link #inline}. */
        final Map<String, List<String>> inlineSamples = new HashMap<>();
        static final int INLINE_SAMPLES = 10;

        void links(ArgumentCommandNode<ParseSource, ?> argument, String prefix, List<CompletionItem> items, int[] stats,
                   String here) {
            if (!(argument.getType() instanceof ResourceArgument resource) || resource.resourceKind() == null) {
                return;
            }
            String kind = resource.resourceKind();
            String assetFolder = AssetKinds.folder(kind);
            if (assetFolder != null) {
                assetLinks(argument, prefix, items, stats, here, assetFolder);
                return;
            }
            boolean dataKind = kind.equals(DataPackLayout.FUNCTION)
                    || layout.kinds().stream().anyMatch(k -> k.id().equals(kind));
            if (!dataKind) {
                return;
            }
            String parser = grammar.parserId(argument.getType());
            Score score = score("3. Command data pack arguments that link");
            Optional<String> file = items.stream().map(CompletionItem::insertText)
                    .filter(insert -> layout.path(insert, kind).filter(dataFileSet::contains).isPresent())
                    .findFirst();
            if (file.isEmpty()) {
                gap("command-link", parser + " [no vanilla file offered]", here);
                return;
            }
            stats[2]++;
            score.checked++;
            String line = prefix + file.get();
            Optional<DocumentLink> link = support.linkAt(line, prefix.length() + 1);
            String expected = "data/" + layout.path(file.get(), kind).orElseThrow();
            if (link.isPresent() && expected.equals(target(link.get()))) {
                stats[3]++;
                score.passed++;
            } else {
                gap("command-link", parser, here + " " + file.get());
            }
        }

        /** Like {@link #links} for an argument naming a resource pack file ({@code posteffect add … <posteffect>}). */
        void assetLinks(ArgumentCommandNode<ParseSource, ?> argument, String prefix, List<CompletionItem> items,
                        int[] stats, String here, String folder) {
            String parser = grammar.parserId(argument.getType());
            Score score = score("3. Command data pack arguments that link");
            Optional<String> id = items.stream().map(CompletionItem::insertText)
                    .filter(insert -> insert.indexOf(':') > 0).findFirst();
            if (id.isEmpty()) {
                gap("command-link", parser + " [no vanilla file offered]", here);
                return;
            }
            stats[2]++;
            score.checked++;
            int colon = id.get().indexOf(':');
            String expected = "assets/" + id.get().substring(0, colon) + "/" + folder + "/"
                    + id.get().substring(colon + 1) + ".json";
            Optional<DocumentLink> link = support.linkAt(prefix + id.get(), prefix.length() + 1);
            if (link.isPresent() && expected.equals(target(link.get()))) {
                stats[3]++;
                score.passed++;
            } else {
                gap("command-link", parser, here + " " + id.get());
            }
        }

        /**
         * Values the audit tries, after what is offered and the type's examples, to reach the nodes below an argument that
         * offers nothing (an objective, a storage path): only to walk further, never to judge the IDE.
         */
        static final List<String> PROBES = List.of("x", "a.b", "0", "1", "0..1", "1t", "{}", "minecraft:x",
                "00000000-0000-0000-0000-000000000000");

        /** Whether {@code detail} ({@code <name> …}) names an argument child of {@code node} with parser {@code parser}. */
        boolean sameParserSibling(CommandNode<ParseSource> node, String detail, String parser) {
            if (!detail.startsWith("<") || detail.indexOf('>') < 0) {
                return false;
            }
            CommandNode<ParseSource> sibling = node.getChild(detail.substring(1, detail.indexOf('>')));
            return sibling instanceof ArgumentCommandNode<ParseSource, ?> argument
                    && parser.equals(grammar.parserId(argument.getType()));
        }

        static String sample(ArgumentType<?> type, List<CompletionItem> items) {
            List<String> candidates = new ArrayList<>();
            items.stream().map(CompletionItem::insertText).filter(s -> !s.isBlank()).limit(20).forEach(candidates::add);
            try {
                candidates.addAll(type.getExamples());
            } catch (RuntimeException e) {
                // no examples
            }
            candidates.addAll(PROBES);
            return candidates.stream().filter(candidate -> reads(type, candidate)).findFirst().orElse(null);
        }

        /** Whether {@code type} reads all of {@code text}. */
        static boolean reads(ArgumentType<?> type, String text) {
            try {
                StringReader reader = new StringReader(text);
                type.parse(reader);
                return !reader.canRead();
            } catch (Exception e) {
                return false;
            }
        }

        static String describe(ArgumentType<?> type) {
            String simple = type.getClass().getSimpleName();
            if (type instanceof GreedyTokenArgument) {
                return "GreedyTokenArgument (unknown parser)";
            }
            if (type instanceof ResourceArgument resource) {
                String kind = resource.resourceKind() == null ? "" : " " + resource.resourceKind();
                return simple + (isLenient(resource) ? " lenient" : "") + kind;
            }
            return simple.isEmpty() ? type.getClass().getName() : simple;
        }

        static boolean isLenient(ResourceArgument resource) {
            try {
                Field open = ResourceArgument.class.getDeclaredField("open");
                open.setAccessible(true);
                return (boolean) open.get(resource);
            } catch (ReflectiveOperationException e) {
                return false;
            }
        }

        // ------------------------------------------------------------------------------------ 4: codec fields

        /** Every record reachable from a pack file's codec (roots, dispatch variants, folders, components, text). */
        final Set<CodecType.Record> packRecords = Collections.newSetFromMap(new IdentityHashMap<>());

        void codecFields() {
            Deque<CodecType> pending = new ArrayDeque<>(codecs.roots().values());
            codecs.variants().values().forEach(types -> pending.addAll(types.values()));
            pending.addAll(codecs.folders().values());
            pending.addAll(components.items().values());
            Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            while (!pending.isEmpty()) {
                CodecType type = pending.pop();
                if (!seen.add(type)) {
                    continue;
                }
                switch (type) {
                    case CodecType.Record record -> {
                        packRecords.add(record);
                        pending.addAll(record.fields().values());
                    }
                    case CodecType.ListOf list -> pending.push(list.element());
                    case CodecType.MapOf map -> pending.push(map.value());
                    case CodecType.Union union -> pending.addAll(union.members());
                    case CodecType.Dispatch dispatch -> pending.push(dispatch.type());
                    case CodecType.Variants variants -> pending.addAll(variants.variants().values());
                    default -> {
                    }
                }
            }
            Map<String, List<Shape>> byKey = new HashMap<>();
            for (Shape shape : shapes(schema)) {
                for (String key : shape.fields().keySet()) {
                    byKey.computeIfAbsent(key, k -> new ArrayList<>()).add(shape);
                }
            }
            Score fields = score("4. Codec fields reachable in JSON completion");
            fields.note = "records reachable from a pack file's codec; a field is reachable when the schema shape that"
                    + " holds most of its record's fields holds it too. " + codecs.records().size() + " shared record codecs read;"
                    + " " + packRecords.size() + " records (shared and per use) reachable from pack files";
            for (CodecType.Record record : packRecords) {
                if (record.fields().isEmpty()) {
                    continue;
                }
                Map<Shape, Integer> overlap = new IdentityHashMap<>();
                for (String field : record.fields().keySet()) {
                    for (Shape shape : byKey.getOrDefault(field, List.of())) {
                        overlap.merge(shape, 1, Integer::sum);
                    }
                }
                // most fields in common, then fewest keys the record does not have (tightest fit)
                Shape best = overlap.entrySet().stream()
                        .max(Comparator.<Map.Entry<Shape, Integer>>comparingInt(Map.Entry::getValue)
                                .thenComparingInt(entry -> -entry.getKey().fields().size()))
                        .map(Map.Entry::getKey).orElse(null);
                for (String field : record.fields().keySet()) {
                    fields.checked++;
                    if (best != null && best.fields().containsKey(field)) {
                        fields.passed++;
                    } else if (best == null) {
                        gap("codec-record", recordName(record) + " [never placed]", field);
                    } else {
                        gap("codec-field", recordName(record) + "." + field,
                                "paired with {" + String.join(", ", best.fields().keySet().stream().limit(10).toList()) + "}");
                    }
                }
            }
        }

        static String recordName(CodecType.Record record) {
            String name = record.name();
            int descriptor = name.indexOf('(');
            name = descriptor < 0 ? name : name.substring(0, descriptor);
            return name.replace("net/minecraft/", "").replace('/', '.');
        }

        // ------------------------------------------------------------------------------ 4: text components

        void textComponents() {
            Score score = score("4. Text component fields and actions in command completion");
            score.note = "`tellraw @s {` keys, `type` values, each event's actions and each action's fields";
            if (components.isEmpty()) {
                notes.add("Text components could not be read: nothing measured.");
                return;
            }
            Set<String> all = new LinkedHashSet<>();
            components.contents().values().forEach(record -> all.addAll(record.fields().keySet()));
            all.addAll(components.shared().fields().keySet());
            all.addAll(components.style().fields().keySet());
            expect(score, "tellraw @s {", all, "text-field", "any component");
            expect(score, "tellraw @s {" + components.typeKey() + ":\"", components.contents().keySet(), "text-type",
                    components.typeKey());
            components.contents().forEach((type, record) -> {
                Set<String> fields = new LinkedHashSet<>(record.fields().keySet());
                fields.addAll(components.shared().fields().keySet());
                fields.addAll(components.style().fields().keySet());
                fields.remove(components.typeKey());
                expect(score, "tellraw @s {" + components.typeKey() + ":\"" + type + "\",", fields, "text-field",
                        "type " + type);
            });
            components.tagged().forEach((field, tagged) -> {
                String open = "tellraw @s {text:\"\"," + field + ":{";
                expect(score, open, Set.of(tagged.key()), "text-event", field);
                expect(score, open + tagged.key() + ":\"", new LinkedHashSet<>(tagged.types()), "text-event", field);
                tagged.variants().forEach((action, record) -> {
                    Set<String> fields = new LinkedHashSet<>(record.fields().keySet());
                    fields.remove(tagged.key());
                    expect(score, open + tagged.key() + ":\"" + action + "\",", fields, "text-event",
                            field + " " + action);
                });
            });
        }

        /** Completes at the end of {@code line}; each of {@code expected} must be offered. */
        void expect(Score score, String line, Collection<String> expected, String area, String where) {
            CompletionResult result = support.complete(line, line.length());
            for (String name : expected) {
                score.checked++;
                if (offers(result, name)) {
                    score.passed++;
                } else {
                    gap(area, where + " " + name, line);
                }
            }
        }

        // ------------------------------------------------------------------------------ 4: item components

        void itemComponents() {
            Score score = score("4. Item components in command completion");
            score.note = "`give @s stone[`: every component whose codec the game's `DataComponents` describes";
            expect(score, "give @s stone[", components.items().keySet(), "item-component", "give");
            Score json = score("4. Item components in JSON `components` positions");
            json.note = "some schema shape holds the component as a key (with or without `minecraft:`)";
            Set<String> keys = new HashSet<>();
            for (Shape shape : shapes(schema)) {
                shape.fields().keySet().forEach(key -> keys.add(key.replaceFirst("^!?(minecraft:)?", "")));
            }
            for (String component : components.items().keySet()) {
                json.checked++;
                if (keys.contains(component)) {
                    json.passed++;
                } else {
                    gap("item-component", "json " + component, null);
                }
            }
        }

        // ---------------------------------------------------------------------------------------- 4: NBT

        void nbtKeys() {
            Score score = score("4. Entity and block entity NBT keys in command completion");
            score.note = "`summon <entity> ~ ~ ~ {` and `setblock ~ ~ ~ <block>{`, and one level into each nested"
                    + " compound; keys only saved (write-only) are not expected";
            if (nbt.isEmpty()) {
                notes.add("Entity NBT could not be read: nothing measured.");
                return;
            }
            nbt.entities().forEach((id, compound) ->
                    nbtCompound(score, "summon " + id + " ~ ~ ~ {", compound, "entity", id));
            Map<String, String> blockOf = new HashMap<>();
            nbt.blocks().forEach((block, type) -> blockOf.putIfAbsent(type, block));
            nbt.blockEntities().forEach((id, compound) -> {
                String block = blockOf.getOrDefault(id, registries.entries("minecraft:block").contains(id) ? id : null);
                if (block == null) {
                    gap("nbt-key", "block_entity " + id + " [no block to write it on]", null);
                    return;
                }
                nbtCompound(score, "setblock ~ ~ ~ " + block + "{", compound, "block_entity", id);
            });
        }

        void nbtCompound(Score score, String open, NbtType.Compound compound, String what, String id) {
            Set<String> expected = new LinkedHashSet<>(compound.fields().keySet());
            expected.removeAll(compound.writeOnly());
            CompletionResult top = support.complete(open, open.length());
            for (String key : expected) {
                score.checked++;
                if (offers(top, key)) {
                    score.passed++;
                } else {
                    gap("nbt-key", what + " " + key, id);
                }
                if (compound.field(key) instanceof NbtType.Compound nested && !nested.fields().isEmpty()) {
                    String inner = open + snbtKey(key) + ":{";
                    CompletionResult result = support.complete(inner, inner.length());
                    for (String child : nested.fields().keySet()) {
                        if (nested.isWriteOnly(child)) {
                            continue;
                        }
                        score.checked++;
                        if (offers(result, child)) {
                            score.passed++;
                        } else {
                            gap("nbt-key", what + " " + key + "." + child, id);
                        }
                    }
                }
            }
        }

        static String snbtKey(String key) {
            return key.matches("[A-Za-z0-9_\\-.+]+") ? key : "\"" + key.replace("\"", "\\\"") + "\"";
        }

        // -------------------------------------------------------------------------------------- 5: file kinds

        /**
         * One name of every kind a project defines in its functions or {@code sounds.json} (vanilla, the audit's project,
         * defines none): an argument that reads such names must offer it, so a node the IDE does not connect to the
         * project's names is a gap, not something "free-form" hides.
         */
        static ProjectSymbols probeSymbols() {
            List<SymbolUse> uses = new ArrayList<>();
            for (SymbolKind kind : SymbolKind.values()) {
                String name = switch (kind) {
                    case OBJECTIVE, TAG, TEAM, MACRO -> "audit_probe";
                    case STORAGE_PATH -> "probe";
                    default -> "audit:probe";
                };
                String scope = switch (kind) {
                    case STORAGE_PATH -> "audit:probe";
                    case MACRO -> "audit:probe";
                    default -> "";
                };
                uses.add(new SymbolUse(new SymbolKey(kind, scope, name), 0, 0, true));
            }
            return ProjectSymbols.of(uses);
        }

        // ------------------------------------------------------------------------------------------- 8: selectors

        /**
         * Entity selector options: every option the game registers completes after {@code @e[}; an option whose value
         * names a kind ({@code predicate}, {@code type}, {@code advancements}) completes ids of it and links its files.
         */
        void selectorOptions() {
            Score names = score("8. Selector options in completion");
            Score values = score("8. Selector option values in completion");
            Score links = score("8. Selector option values that link");
            names.note = selectors.read() ? "options the game's `EntitySelectorOptions.register` calls name"
                    : "not read from the game: the IDE's defaults";
            values.note = "ids of the option's kind (vanilla files, else registry entries) and its tags, at most "
                    + SAMPLE + " each";
            if (!selectors.read()) {
                gap("selector-option", "[not read from the game's code]", null);
            }
            CompletionResult keys = support.complete("kill @e[", "kill @e[".length());
            for (String name : selectors.names()) {
                names.checked++;
                if (offers(keys, name + "=")) {
                    names.passed++;
                } else {
                    gap("selector-option", name + " [not offered]", null);
                }
                String kind = selectors.kind(name);
                if (kind == null) {
                    continue;
                }
                boolean advancements = name.equals("advancements");
                String prefix = advancements ? "kill @a[advancements={" : "kill @e[" + name + "=";
                CompletionResult result = support.complete(prefix, prefix.length());
                List<String> ids = new ArrayList<>(resources.elements(kind));
                boolean files = !ids.isEmpty();
                if (ids.isEmpty()) {
                    ids.addAll(registries.entries(kind));
                }
                if (ids.isEmpty()) {
                    gap("selector-value", name + " [no vanilla ids of " + kind + "]", null);
                }
                resources.tags(kind).stream().limit(SAMPLE).forEach(tag -> selectorValue(name, prefix, result,
                        "#" + tag, true, advancements, values, links));
                for (String id : ids.stream().limit(SAMPLE).toList()) {
                    selectorValue(name, prefix, result, id, files, advancements, values, links);
                }
            }
        }

        void selectorValue(String name, String prefix, CompletionResult result, String id, boolean file,
                           boolean advancements, Score values, Score links) {
            values.checked++;
            if (offers(result, id)) {
                values.passed++;
            } else {
                gap("selector-value", name + " [not offered]", id);
            }
            if (!file) {
                return;
            }
            String line = prefix + id + (advancements ? "=true}]" : "]");
            links.checked++;
            Optional<DocumentLink> link = support.linkAt(line, prefix.length() + (id.startsWith("#") ? 2 : 1));
            String key = id.startsWith("#") ? "#" + RegistryData.normalize(id.substring(1)) : RegistryData.normalize(id);
            if (link.isPresent() && fileIds.getOrDefault(key, Set.of()).contains(target(link.get()))) {
                links.passed++;
            } else {
                gap("selector-link", name, id);
            }
        }

        // -------------------------------------------------------------------------- 9: where each kind is offered

        /**
         * Every data pack kind, tag kind, resource pack folder and registry of the version, with the places the IDE
         * offers its ids: JSON positions (by file kind), command arguments (by parser) and selector options. One the IDE
         * offers nowhere is a gap: a part of packs the IDE does not connect to anything.
         */
        void crossReferences() {
            Map<String, Set<String>> json = new HashMap<>();
            Map<String, Set<String>> commands = new HashMap<>();
            Map<String, Set<String>> selectorKinds = new HashMap<>();
            Set<Shape> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            schema.roots().forEach((kind, root) -> references(root, kind, json, seen));
            schema.tables().forEach((table, types) -> types.forEach((id, shape) ->
                    references(shape, table, json, seen)));
            argumentKinds(grammar.dispatcher().getRoot(), commands, Collections.newSetFromMap(new IdentityHashMap<>()));
            for (String name : selectors.names()) {
                String kind = selectors.kind(name);
                if (kind != null) {
                    selectorKinds.computeIfAbsent(kind, k -> new TreeSet<>()).add(name + "=");
                    selectorKinds.computeIfAbsent("#" + kind, k -> new TreeSet<>()).add(name + "=");
                }
            }
            Map<String, String> expected = new TreeMap<>();
            Map<String, Long> fileCounts = new HashMap<>();
            for (DataPackLayout.Kind kind : layout.kinds()) {
                if (kind.folder() != null) {
                    expected.put(kind.id(), "data kind");
                    fileCounts.put(kind.id(), (long) resources.elements(kind.id()).size());
                }
                if (kind.tagFolder() != null) {
                    expected.put("#" + kind.id(), "tags");
                    fileCounts.put("#" + kind.id(), (long) resources.tags(kind.id()).size());
                }
            }
            for (String registry : registries.registries().keySet()) {
                expected.putIfAbsent(registry, "registry");
                fileCounts.putIfAbsent(registry, (long) registries.entries(registry).size());
            }
            Map<String, Long> assetCounts = new TreeMap<>();
            for (String file : assetFiles) {
                String[] parts = file.split("/", 3);
                if (parts.length == 3) {
                    assetCounts.merge(AssetKinds.PREFIX + parts[1], 1L, Long::sum);
                }
            }
            assetCounts.forEach((folder, count) -> {
                expected.put(folder, "resource pack folder");
                fileCounts.put(folder, count);
            });
            Score score = score("9. Kinds, tags, folders and registries whose ids are offered somewhere");
            score.note = "data pack kinds and their tags, resource pack folders, registries.json registries: some JSON"
                    + " position, command argument or selector option offers their ids";
            expected.forEach((target, what) -> {
                Set<String> inJson = json.getOrDefault(target, Set.of());
                Set<String> inCommands = commands.getOrDefault(target, Set.of());
                Set<String> inSelectors = selectorKinds.getOrDefault(target, Set.of());
                long count = fileCounts.getOrDefault(target, 0L);
                kindRows.add(new String[]{target, what, String.valueOf(count), listed(inJson), listed(inCommands),
                        listed(inSelectors)});
                score.checked++;
                if (!inJson.isEmpty() || !inCommands.isEmpty() || !inSelectors.isEmpty()) {
                    score.passed++;
                } else {
                    gap("unconnected", target + " [" + what + (count == 0 ? ", none in vanilla" : "") + "]", null);
                }
            });
        }

        static String listed(Set<String> places) {
            if (places.isEmpty()) {
                return "–";
            }
            String shown = places.stream().limit(3).map(p -> "`" + p + "`").collect(Collectors.joining(", "));
            return places.size() + ": " + shown + (places.size() > 3 ? " …" : "");
        }

        /** The kinds the references of {@code shape} and below name, by the file kind or table they are found in. */
        static void references(Shape shape, String where, Map<String, Set<String>> found, Set<Shape> seen) {
            if (!seen.add(shape)) {
                return;
            }
            var reference = shape.reference();
            if (reference != null) {
                String id = reference.id();
                String folder = AssetKinds.folder(id);
                if (folder != null) {
                    String bare = AssetKinds.bare(folder);
                    id = AssetKinds.PREFIX + bare.split("/")[0];
                }
                if (reference.tagIds()) {
                    found.computeIfAbsent("#" + id, k -> new TreeSet<>()).add(where);
                } else {
                    found.computeIfAbsent(id, k -> new TreeSet<>()).add(where);
                    if (reference.tags()) {
                        found.computeIfAbsent("#" + id, k -> new TreeSet<>()).add(where);
                    }
                }
            }
            if (shape.dispatchRegistry() != null) {
                found.computeIfAbsent(shape.dispatchRegistry(), k -> new TreeSet<>()).add(where);
            }
            shape.fields().values().forEach(field -> references(field, where, found, seen));
            shape.variants().values().forEach(variant -> references(variant, where, found, seen));
            if (shape.items() != null) {
                references(shape.items(), where, found, seen);
            }
            if (shape.any() != null) {
                references(shape.any(), where, found, seen);
            }
        }

        /** The kinds resource arguments of the command tree take, by parser. */
        void argumentKinds(CommandNode<ParseSource> node, Map<String, Set<String>> found, Set<CommandNode<ParseSource>> seen) {
            if (!seen.add(node)) {
                return;
            }
            if (node instanceof ArgumentCommandNode<ParseSource, ?> argument
                    && argument.getType() instanceof ResourceArgument resource && resource.resourceKind() != null) {
                String parser = grammar.parserId(argument.getType());
                found.computeIfAbsent(resource.resourceKind(), k -> new TreeSet<>()).add(parser);
                if (resource.allowsTags()) {
                    found.computeIfAbsent("#" + resource.resourceKind(), k -> new TreeSet<>()).add(parser);
                }
            }
            for (CommandNode<ParseSource> child : node.getChildren()) {
                argumentKinds(child, found, seen);
            }
            if (node.getRedirect() != null) {
                argumentKinds(node.getRedirect(), found, seen);
            }
        }

        void fileKinds() {
            Map<String, long[]> counts = new TreeMap<>();
            Map<String, String> languages = new HashMap<>();
            for (String file : dataFiles) {
                fileKind("data", file, counts, languages);
            }
            for (String file : assetFiles) {
                fileKind("assets", file, counts, languages);
            }
            Score score = score("5. Vanilla file kinds the IDE opens with a language");
            score.note = "folder + extension; JSON kinds also need a learned schema";
            counts.forEach((kind, count) -> {
                String language = languages.get(kind);
                fileRows.add(new String[]{kind, String.valueOf(count[0]), language});
                score.checked++;
                if (language.startsWith("Plain")) {
                    gap("file-kind", kind + " [no language]", null);
                } else if (language.contains("no schema")) {
                    gap("file-kind", kind + " [JSON without schema]", null);
                } else {
                    score.passed++;
                }
            });
        }

        void fileKind(String root, String file, Map<String, long[]> counts, Map<String, String> languages) {
            String[] parts = file.split("/");
            String name = parts[parts.length - 1];
            int dot = name.lastIndexOf('.');
            String extension = dot < 0 ? "(none)" : name.substring(dot);
            String folder;
            if (parts.length < 3) {
                folder = "(namespace root)";
            } else if (root.equals("data")) {
                boolean tag = parts[1].equals("tags");
                int first = tag ? 2 : 1;
                folder = (tag ? "tags/" : "") + (parts[first].equals("worldgen") && parts.length > first + 2
                        ? parts[first] + "/" + parts[first + 1] : parts[first]);
                if (parts.length <= first + 1) {
                    folder = "tags";
                }
            } else {
                folder = parts[1];
            }
            String where = folder;
            String kind = root + "/" + folder + " " + extension;
            counts.computeIfAbsent(kind, k -> new long[1])[0]++;
            languages.computeIfAbsent(kind, k -> {
                LanguageSupport language = audited.forFile("/audit/" + root + "/" + file);
                String simple = language.getClass().getSimpleName().replace("LanguageSupport", "");
                if (simple.equals("Json") && !where.startsWith("tags")) {
                    String schemaKind = root.equals("data")
                            ? layout.locate(file).map(f -> f.kind().id()).orElse(null)
                            : AssetKinds.ofAssetPath(file).orElse(null);
                    if (schemaKind == null || schema.root(schemaKind) == null) {
                        return "Json, no schema";
                    }
                }
                return simple;
            });
        }

        // ------------------------------------------------------------------------------------------ 6: unknowns

        void unknowns() {
            // NBT compounds the walk could not finish, and positions read as anything
            Set<NbtType.Compound> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            long[] nbtCounts = new long[4];
            nbt.entities().forEach((id, compound) -> nbtWalk(compound, "entity", id, "", seen, nbtCounts));
            nbt.blockEntities().forEach((id, compound) -> nbtWalk(compound, "block_entity", id, "", seen, nbtCounts));
            unknowns.put("NBT compounds (distinct)", nbtCounts[0]);
            unknowns.put("NBT compounds not completely read (unknown key not warned)", nbtCounts[1]);
            unknowns.put("NBT compounds whose save side is not completely read", nbtCounts[2]);
            unknowns.put("NBT positions read as `any`", nbtCounts[3]);
            unknowns.put("Entities not completely read", nbt.entities().values().stream()
                    .filter(c -> !c.complete()).count());
            unknowns.put("Block entities not completely read", nbt.blockEntities().values().stream()
                    .filter(c -> !c.complete()).count());

            // codec positions read as unknown
            long unknownFields = 0;
            for (CodecType.Record record : packRecords) {
                for (Map.Entry<String, CodecType> field : record.fields().entrySet()) {
                    if (field.getValue() instanceof CodecType.Unknown) {
                        unknownFields++;
                        gap("codec-unknown", recordName(record) + "." + field.getKey(), null);
                    }
                }
            }
            unknowns.put("Codec fields read as unknown (in records reachable from pack files)", unknownFields);
            long recordsWithoutFields = packRecords.stream().filter(r -> r.fields().isEmpty()).count();
            unknowns.put("Records reachable from pack files with no field read", recordsWithoutFields);

            // dispatch types the game registers but whose codec was not read
            long missingTypes = 0;
            for (Map.Entry<String, Map<String, CodecType>> table : codecs.variants().entrySet()) {
                List<String> entries = registries.entries(table.getKey());
                for (String entry : entries) {
                    String id = RegistryData.normalize(entry);
                    if (!table.getValue().containsKey(id) && !table.getValue().containsKey(entry)) {
                        missingTypes++;
                        gap("dispatch-missing", table.getKey() + " " + id, null);
                    }
                }
            }
            unknowns.put("Dispatch types registered without a variant read (registered in loops …)", missingTypes);
            Set<String> dispatchKinds = new TreeSet<>();
            for (CodecType.Record record : packRecords) {
                record.fields().values().forEach(type -> dispatchKinds(type, dispatchKinds, 0));
            }
            codecs.roots().values().forEach(type -> dispatchKinds(type, dispatchKinds, 0));
            long noTable = 0;
            for (String kind : dispatchKinds) {
                if (!codecs.variants().containsKey(kind) && schema.tables().get(kind) == null) {
                    noTable++;
                    gap("dispatch-table", kind + " [no variant table]", null);
                }
            }
            unknowns.put("Dispatching codecs whose type registry has no variant table", noTable);
            unknowns.put("Variant tables read from the game (registries + id mappers)", (long) codecs.variants().size());

            // argument parsers
            Set<String> parsers = new TreeSet<>(grammar.parserIds().values());
            List<String> undescribed = parsers.stream()
                    .filter(p -> p.startsWith("minecraft:") && !arguments.containsKey(p)).toList();
            undescribed.forEach(p -> gap("argument-info", p + " [not described by the game's code]", null));
            unknowns.put("Parsers in commands.json", (long) parsers.size());
            unknowns.put("Parsers that fell back to GreedyTokenArgument", (long) grammar.unknownParsers().size());
            unknowns.put("minecraft: parsers without a GameArguments description (IDE defaults used)",
                    (long) undescribed.size());
        }

        void nbtWalk(NbtType type, String what, String id, String path, Set<NbtType.Compound> seen, long[] counts) {
            switch (type) {
                case NbtType.Compound compound -> {
                    if (!seen.add(compound)) {
                        return;
                    }
                    counts[0]++;
                    if (!compound.complete()) {
                        counts[1]++;
                        gap("nbt-incomplete", what + " " + (path.isEmpty() ? "(root)" : path), id);
                    }
                    if (!compound.writeComplete()) {
                        counts[2]++;
                    }
                    compound.fields().forEach((key, field) ->
                            nbtWalk(field, what, id, path.isEmpty() ? key : path + "." + key, seen, counts));
                }
                case NbtType.ListOf list -> nbtWalk(list.element(), what, id, path + "[]", seen, counts);
                case NbtType.MapOf map -> nbtWalk(map.value(), what, id, path + ".*", seen, counts);
                case NbtType.Any _ -> {
                    counts[3]++;
                    gap("nbt-any", what + " " + path, id);
                }
                default -> {
                }
            }
        }

        static void dispatchKinds(CodecType type, Set<String> found, int depth) {
            if (depth > 6) {
                return;
            }
            switch (type) {
                case CodecType.Dispatch dispatch -> {
                    if (dispatch.type() instanceof CodecType.Ref ref) {
                        found.add(ref.kind());
                    }
                }
                case CodecType.ListOf list -> dispatchKinds(list.element(), found, depth + 1);
                case CodecType.MapOf map -> dispatchKinds(map.value(), found, depth + 1);
                case CodecType.Union union -> union.members().forEach(m -> dispatchKinds(m, found, depth + 1));
                default -> {
                }
            }
        }

        // ------------------------------------------------------------------------------------------- report

        void write(StringBuilder out, List<Allowed> allowed, long seconds) {
            out.append("""
                    ## Minecraft %s

                    Audit took %d s. %d vanilla data files, %d client jar assets.

                    | Area | Checked | Covered | %% | Skipped | How |
                    |---|---:|---:|---:|---:|---|
                    """.formatted(name, seconds, dataFiles.size(), assetFiles.size()));
            scores.forEach((area, score) -> out.append("| ").append(area).append(" | ").append(score.checked)
                    .append(" | ").append(score.passed).append(" | ").append(score.percent()).append(" | ")
                    .append(score.skipped).append(" | ").append(score.note).append(" |\n"));
            out.append('\n');
            notes.forEach(note -> out.append("- ").append(note).append('\n'));

            out.append("""

                    ### Gaps by area and triage

                    | Area | Gaps | Occurrences | bug | unreadable | free-form | by-design | unlisted |
                    |---|---:|---:|---:|---:|---:|---:|---:|
                    """);
            Map<String, List<Gap>> byArea = gaps.values().stream()
                    .collect(Collectors.groupingBy(g -> g.area, TreeMap::new, Collectors.toList()));
            byArea.forEach((area, list) -> {
                Map<String, Integer> triage = new HashMap<>();
                list.forEach(g -> triage.merge(triageOf(allowed, g), 1, Integer::sum));
                out.append("| ").append(area).append(" | ").append(list.size()).append(" | ")
                        .append(list.stream().mapToInt(g -> g.count).sum());
                for (String t : List.of("bug", "unreadable", "free-form", "by-design", "UNLISTED")) {
                    out.append(" | ").append(triage.getOrDefault(t, 0));
                }
                out.append(" |\n");
            });

            out.append("""

                    ### Unknowns (what the readers gave up on)

                    | What | Count |
                    |---|---:|
                    """);
            unknowns.forEach((what, count) -> out.append("| ").append(what).append(" | ").append(count).append(" |\n"));

            out.append("""

                    ### Command parsers

                    | Parser | IDE argument type | Nodes | Nodes completing | Links (checked) |
                    |---|---|---:|---:|---:|
                    """);
            parserRows.forEach(row -> out.append("| `").append(row[0]).append("` | ").append(row[1]).append(" | ")
                    .append(row[2]).append(" | ").append(row[3]).append(" | ").append(row[4]).append(" |\n"));

            out.append("""

                    ### File kinds

                    | Folder + extension | Files | Opened as |
                    |---|---:|---|
                    """);
            fileRows.forEach(row -> out.append("| `").append(row[0]).append("` | ").append(row[1]).append(" | ")
                    .append(row[2]).append(" |\n"));
            out.append("""

                    ### Where the ids of each kind are offered

                    Data pack kinds, their tags (`#kind`), resource pack folders and registries, with the JSON file \
                    kinds (or variant tables) whose positions offer their ids, the command parsers that take them and \
                    the selector options. A row with nothing is a part of packs the IDE connects to nothing.

                    | Kind | What | Vanilla files / entries | JSON | Commands | Selectors |
                    |---|---|---:|---|---|---|
                    """);
            kindRows.forEach(row -> out.append("| `").append(row[0]).append("` | ").append(row[1]).append(" | ")
                    .append(row[2]).append(" | ").append(row[3]).append(" | ").append(row[4]).append(" | ")
                    .append(row[5]).append(" |\n"));

            out.append("""

                    ### Every gap

                    Sorted by area, then occurrences. `triage` comes from the allow-list.
                    """);
            byArea.forEach((area, list) -> {
                out.append("""

                        #### %s (%d)

                        | Gap | Count | Triage | Reason | Examples |
                        |---|---:|---|---|---|
                        """.formatted(area, list.size()));
                list.stream().sorted(Comparator.comparingInt((Gap g) -> -g.count).thenComparing(g -> g.key))
                        .forEach(g -> out.append("| `").append(g.key.replace("|", "\\|")).append("` | ")
                                .append(g.count).append(" | ").append(triageOf(allowed, g)).append(" | ")
                                .append(reasonOf(allowed, g).replace("|", "\\|")).append(" | ")
                                .append(g.examples.stream().map(e -> "`" + e.replace("|", "\\|")
                                        .replace("`", "'") + "`").collect(Collectors.joining(", ")))
                                .append(" |\n"));
            });
            out.append('\n');
        }

        static String reasonOf(List<Allowed> allowed, Gap gap) {
            Allowed entry = match(allowed, gap.id());
            return entry == null ? "" : entry.reason();
        }

        static String triageOf(List<Allowed> allowed, Gap gap) {
            Allowed entry = match(allowed, gap.id());
            return entry == null ? "UNLISTED" : entry.triage();
        }
    }

    // ------------------------------------------------------------------------------------------------ helpers

    /** Whether {@code value} is among the proposals, with or without {@code minecraft:} and quotes. */
    /** Like {@link #offers}, by an item that is no learned string ({@code value}): a registry, a kind, a folder … */
    static boolean offersNamed(CompletionResult result, String value) {
        String wanted = plain(value);
        for (CompletionItem item : result.items()) {
            if (!"value".equals(item.detail())
                    && (plain(item.label()).equals(wanted) || plain(item.insertText()).equals(wanted))) {
                return true;
            }
        }
        return false;
    }

    static boolean offers(CompletionResult result, String value) {
        String wanted = plain(value);
        for (CompletionItem item : result.items()) {
            if (plain(item.label()).equals(wanted) || plain(item.insertText()).equals(wanted)) {
                return true;
            }
        }
        return false;
    }

    static String plain(String text) {
        String s = text.strip();
        if (s.endsWith(":") || s.endsWith("=")) {
            s = s.substring(0, s.length() - 1).strip();
        }
        if (s.length() >= 2 && (s.startsWith("\"") || s.startsWith("'"))) {
            s = s.substring(1);
            int end = s.indexOf(text.strip().charAt(0));
            if (end >= 0) {
                s = s.substring(0, end);
            }
        } else if (s.endsWith("\"")) {
            s = s.substring(0, s.length() - 1);
        }
        boolean tag = s.startsWith("#");
        if (tag) {
            s = s.substring(1);
        }
        if (s.startsWith("minecraft:")) {
            s = s.substring("minecraft:".length());
        }
        return (tag ? "#" : "") + s;
    }

    static String abbreviate(String value) {
        String flat = value.replace("\n", "\\n");
        return flat.length() > 60 ? flat.substring(0, 57) + "…" : flat;
    }

    static List<Shape> shapes(JsonSchema schema) {
        Set<Shape> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Shape> pending = new ArrayDeque<>(schema.roots().values());
        schema.tables().values().forEach(types -> pending.addAll(types.values()));
        List<Shape> all = new ArrayList<>();
        while (!pending.isEmpty()) {
            Shape shape = pending.pop();
            if (!seen.add(shape)) {
                continue;
            }
            all.add(shape);
            pending.addAll(shape.fields().values());
            pending.addAll(shape.variants().values());
            if (shape.items() != null) {
                pending.push(shape.items());
            }
            if (shape.any() != null) {
                pending.push(shape.any());
            }
        }
        return all;
    }

    static Allowed match(List<Allowed> allowed, String id) {
        for (Allowed entry : allowed) {
            if (entry.pattern().matcher(id).matches()) {
                return entry;
            }
        }
        return null;
    }

    /** {@code glob | triage | reason} per line; {@code *} matches anything, {@code #} starts a comment line. */
    static List<Allowed> allowList() throws IOException {
        List<Allowed> entries = new ArrayList<>();
        try (InputStream in = CoverageAuditTest.class.getResourceAsStream(ALLOW_LIST)) {
            if (in == null) {
                return entries;
            }
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split("\\s\\|\\s", 3);
                assertThat(parts).as("allow-list line needs 'glob | triage | reason': " + line).hasSize(3);
                String triage = parts[1].strip();
                assertThat(triage).as(line).isIn("bug", "unreadable", "free-form", "by-design");
                String glob = parts[0].strip();
                entries.add(new Allowed(Pattern.compile(globRegex(glob)), glob, triage, parts[2].strip()));
            }
        }
        return entries;
    }

    static String globRegex(String glob) {
        return Stream.of(glob.split("\\*", -1)).map(Pattern::quote).collect(Collectors.joining(".*"));
    }

    static String read(InputStream content) throws IOException {
        return new String(content.readAllBytes(), StandardCharsets.UTF_8);
    }

    private static JsonObject json(Path file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    /** Cached versions with a server jar, a client jar and the reports this needs. */
    private static List<Path> cachedVersions() throws IOException {
        Path cache = Path.of(System.getProperty("user.home"), ".intellip", "minecraft");
        assumeTrue(Files.isDirectory(cache), "no cached versions");
        List<Path> found = new ArrayList<>();
        try (Stream<Path> versions = Files.list(cache)) {
            for (Path version : versions.sorted().toList()) {
                Path reports = version.resolve("generated/reports");
                if (Files.isRegularFile(version.resolve("server.jar"))
                        && Files.isRegularFile(reports.resolve("commands.json"))
                        && Files.isRegularFile(reports.resolve("registries.json"))
                        && Files.isRegularFile(reports.resolve("blocks.json"))
                        && Files.isRegularFile(reports.resolve("datapack.json"))) {
                    found.add(version);
                }
            }
        }
        assumeTrue(!found.isEmpty(), "no cached version with its server jar and reports");
        return found;
    }
}
