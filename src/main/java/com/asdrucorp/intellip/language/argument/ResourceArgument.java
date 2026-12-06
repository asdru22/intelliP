package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.BlockStates;
import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.ParseSource;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.TokenKind;
import com.asdrucorp.intellip.language.TokenSink;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * A namespaced id ({@code minecraft:stone}, {@code #minecraft:logs}, {@code my_pack:tick}), optionally
 * followed by {@code [states/components]} and/or {@code {nbt}}. Covers {@code resource_location},
 * {@code resource*}, {@code function}, {@code dimension}, {@code item_stack}, {@code block_state},
 * {@code item_predicate}, {@code block_predicate}, {@code particle} …
 *
 * <p>Suggestions are the fixed candidates (static registry entries from {@code registries.json}) plus, when the
 * argument names a data pack resource kind ({@link com.asdrucorp.intellip.language.DataPackLayout}), the elements
 * and tags of that kind in the {@link DataResources} of the {@link ParseSource}: the vanilla data pack and the
 * project's packs.
 */
public final class ResourceArgument extends TextArgument {

    private final boolean allowTag;
    private final boolean allowWildcard;
    private final boolean allowStates;
    private final boolean allowNbt;
    private final Collection<String> candidates;
    private final String resourceKind;
    /** Also takes the value itself instead of an id: {@code {…}}, {@code […]} or a quoted string. */
    private final boolean inline;
    /** Words that are not ids ({@code container.*}): read as a whole token, highlighted as identifiers. */
    private final Set<String> words;
    /** Whether any token is read (a parser known only by its suggestions): never a false error. */
    private boolean open;
    /** The properties of the blocks whose {@code [states]} are completed and checked; null for items and others. */
    private final BlockStates blocks;
    /** The {@code [components]} of an item; null for everything else and when the game's components are unknown. */
    private final ItemComponents items;
    /** What a block's {@code {nbt}} (its block entity) is checked against and completed from; null for none. */
    private com.asdrucorp.intellip.language.nbt.NbtChecker nbt;
    /** The parser id ({@code minecraft:loot_modifier}) whose own codec may take inline forms the kind's files do not. */
    private String parser;
    /** The entries of a registry, for ids inside text components ({@code show_item}'s {@code id}). */
    private java.util.function.Function<String, List<String>> registries = kind -> List.of();

    private ResourceArgument(boolean allowTag, boolean allowWildcard, boolean allowStates, boolean allowNbt,
                             Collection<String> candidates, String resourceKind, boolean inline, Set<String> words,
                             BlockStates blocks, ItemComponents items) {
        this.items = items == null || items.names().isEmpty() ? null : items;
        this.blocks = blocks == null || blocks.isEmpty() ? null : blocks;
        this.allowTag = allowTag;
        this.allowWildcard = allowWildcard;
        this.allowStates = allowStates;
        this.allowNbt = allowNbt;
        this.candidates = candidates;
        this.resourceKind = resourceKind;
        this.inline = inline;
        this.words = words;
    }

    /** A plain id, e.g. {@code minecraft:resource} or {@code minecraft:dimension}. */
    public static ResourceArgument id(boolean allowTag, Collection<String> candidates) {
        return id(allowTag, candidates, null);
    }

    /**
     * A plain id that also suggests the data pack resources of {@code resourceKind} ({@code function},
     * {@code minecraft:advancement} …; null for none).
     */
    public static ResourceArgument id(boolean allowTag, Collection<String> candidates, String resourceKind) {
        return new ResourceArgument(allowTag, false, false, false, candidates, resourceKind, false, null, null, null);
    }

    /**
     * An id of {@code resourceKind} or the value itself, written inline: the game's {@code ResourceOrIdArgument}
     * ({@code loot_table}, {@code loot_predicate}, {@code feature} …) reads {@code my_pack:table} as well as
     * {@code {pools: […]}}.
     */
    public static ResourceArgument idOrInline(Collection<String> candidates, String resourceKind) {
        return new ResourceArgument(false, false, false, false, candidates, resourceKind, true, null, null, null);
    }

    /**
     * A parser the IDE knows only from the game's code: any token is accepted (never a false error), {@code words}
     * and the ids of {@code resourceKind} (null for none) are suggested, and values may be written inline.
     */
    public static ResourceArgument lenient(Collection<String> words, Collection<String> candidates, String resourceKind) {
        Set<String> all = new LinkedHashSet<>(words);
        all.addAll(candidates);
        ResourceArgument argument = new ResourceArgument(resourceKind != null, false, false, false, List.copyOf(all),
                resourceKind, true, Set.copyOf(words), null, null);
        argument.open = true;
        return argument;
    }

    /**
     * One of {@code words}, else an id of {@code resourceKind} or the value written inline: the game's
     * {@code SlotSourceArgument} tries a slot name ({@code container.*}) first, then its {@code ResourceOrIdArgument}.
     */
    public static ResourceArgument wordsOrIdOrInline(Collection<String> words, Collection<String> candidates,
                                                     String resourceKind) {
        Set<String> all = new LinkedHashSet<>(words);
        all.addAll(candidates);
        return new ResourceArgument(false, false, false, false, List.copyOf(all), resourceKind, true,
                Set.copyOf(words), null, null);
    }

    /** An id with optional {@code [...]} and {@code {...}}, e.g. {@code item_stack}, {@code block_state}. */
    public static ResourceArgument withData(boolean allowTag, boolean allowWildcard, boolean allowStates,
                                            boolean allowNbt, Collection<String> candidates) {
        return withData(allowTag, allowWildcard, allowStates, allowNbt, candidates, null);
    }

    /** Like {@link #withData(boolean, boolean, boolean, boolean, Collection)}, with tags of {@code resourceKind}. */
    public static ResourceArgument withData(boolean allowTag, boolean allowWildcard, boolean allowStates,
                                            boolean allowNbt, Collection<String> candidates, String resourceKind) {
        return withData(allowTag, allowWildcard, allowStates, allowNbt, candidates, resourceKind, null);
    }

    /**
     * Like {@link #withData(boolean, boolean, boolean, boolean, Collection, String)} for blocks: the {@code [states]}
     * are completed and checked against {@code blocks}.
     */
    public static ResourceArgument withData(boolean allowTag, boolean allowWildcard, boolean allowStates,
                                            boolean allowNbt, Collection<String> candidates, String resourceKind,
                                            BlockStates blocks) {
        return new ResourceArgument(allowTag, allowWildcard, allowStates, allowNbt, candidates, resourceKind, false,
                null, blocks, null);
    }

    /**
     * Like {@link #withData(boolean, boolean, boolean, boolean, Collection, String, BlockStates)}, with the block's
     * {@code {nbt}} checked and completed against what its block entity reads.
     */
    public static ResourceArgument withData(boolean allowTag, boolean allowWildcard, boolean allowStates,
                                            boolean allowNbt, Collection<String> candidates, String resourceKind,
                                            BlockStates blocks, com.asdrucorp.intellip.language.nbt.NbtChecker nbt) {
        ResourceArgument argument = withData(allowTag, allowWildcard, allowStates, allowNbt, candidates, resourceKind,
                blocks);
        argument.nbt = nbt == null || nbt.schemas().isEmpty() ? null : nbt;
        return argument;
    }

    /**
     * An item ({@code item_stack}, {@code item_predicate}) whose {@code [components]} are completed and checked.
     *
     * @param components the names of the data component registry, without namespace
     * @param types      what each component reads, by name without namespace
     * @param checker    checks text-valued components; null for none
     * @param predicate  whether this is an {@code item_predicate}
     */
    public static ResourceArgument item(boolean predicate, Collection<String> candidates, String resourceKind,
                                        Collection<String> components, java.util.Map<String, com.asdrucorp.intellip.language.json.CodecType> types,
                                        com.asdrucorp.intellip.language.component.ComponentChecker checker) {
        return new ResourceArgument(predicate, predicate, true, true, candidates, resourceKind, false, null, null,
                new ItemComponents(List.copyOf(components), types, checker, predicate));
    }

    /** The same, completing ids inside text components ({@code custom_name}, {@code CustomName}) from {@code registries}. */
    public ResourceArgument withRegistries(java.util.function.Function<String, List<String>> registries) {
        this.registries = registries;
        return this;
    }

    /**
     * What is only worth a warning in {@code line[start, end)}, the text this argument parsed: unknown item components and
     * mistakes in their text values. Offsets are those of {@code line}.
     */
    public List<com.asdrucorp.intellip.language.component.ComponentChecker.Problem> warnings(String line, int start, int end) {
        int open = start;
        while (open < end && line.charAt(open) != '[' && line.charAt(open) != '{') {
            open++;
        }
        if (open >= end) {
            return List.of();
        }
        if (line.charAt(open) == '{') {
            return blockNbt(line, start, open, end);
        }
        int groupEnd = Readers.findGroupEnd(line, open, end);
        if (groupEnd < 0) {
            return List.of();
        }
        if (items == null) {
            return groupEnd < end && line.charAt(groupEnd) == '{' ? blockNbt(line, start, groupEnd, end) : List.of();
        }
        return items.check(line, open, groupEnd - 1);
    }

    /** The ids the {@code {nbt}} of a block names ({@code DeathLootTable} of a spawner's entity, …); see {@link #warnings}. */
    public List<com.asdrucorp.intellip.language.nbt.NbtChecker.Found> references(String line, int start, int end) {
        int brace = start;
        while (brace < end && line.charAt(brace) != '{' && line.charAt(brace) != '[') {
            brace++;
        }
        if (brace < end && line.charAt(brace) == '[') {
            brace = Readers.findGroupEnd(line, brace, end);
        }
        if (brace < 0 || brace >= end || line.charAt(brace) != '{') {
            return List.of();
        }
        com.asdrucorp.intellip.language.nbt.NbtType.Compound blockEntity = blockEntity(line, start);
        if (blockEntity == null) {
            return List.of();
        }
        com.asdrucorp.intellip.language.snbt.SnbtDocument document =
                com.asdrucorp.intellip.language.snbt.SnbtDocument.parse(line, brace, end);
        return document.firstProblem() != null ? List.of()
                : nbt.references(document.root(), blockEntity, RegistryData.normalize(
                line.substring(start, idEnd(line, start, line.length()))));
    }

    /** The {@code {nbt}} of a block, from {@code brace} to {@code end}, checked against its block entity. */
    private List<com.asdrucorp.intellip.language.component.ComponentChecker.Problem> blockNbt(String line, int start,
                                                                                            int brace, int end) {
        com.asdrucorp.intellip.language.nbt.NbtType.Compound blockEntity = blockEntity(line, start);
        if (blockEntity == null) {
            return List.of();
        }
        com.asdrucorp.intellip.language.snbt.SnbtDocument document =
                com.asdrucorp.intellip.language.snbt.SnbtDocument.parse(line, brace, end);
        if (document.firstProblem() != null) {
            return List.of();
        }
        String id = line.substring(start, idEnd(line, start, line.length()));
        return nbt.check(document.root(), blockEntity, RegistryData.normalize(id));
    }

    /** The block entity of the block id written from {@code start}; null without one or without block entities. */
    private com.asdrucorp.intellip.language.nbt.NbtType.Compound blockEntity(String text, int start) {
        if (nbt == null) {
            return null;
        }
        String id = text.substring(start, idEnd(text, start, text.length()));
        if (id.isEmpty() || id.startsWith("#")) {
            return id.startsWith("#") ? nbt.schemas().anyBlockEntity() : null;
        }
        com.asdrucorp.intellip.language.nbt.NbtType.Compound found = nbt.schemas().blockEntityOf(id);
        return found != null ? found : nbt.schemas().anyBlockEntity();
    }

    private static int idEnd(String text, int start, int end) {
        int i = start;
        while (i < end && text.charAt(i) != '[' && text.charAt(i) != '{') {
            i++;
        }
        return i;
    }

    /** Whether the value may also be written inline ({@code {…}}) instead of an id. */
    public boolean inline() {
        return inline;
    }

    /** The same, naming the parser that reads it, for the shape of its inline values ({@code JsonSchema.argumentKind}). */
    public ResourceArgument withParser(String parser) {
        this.parser = parser;
        return this;
    }

    /** The parser id given by {@link #withParser}, or null. */
    public String parser() {
        return parser;
    }

    /**
     * Where the {@code [name=value, …]} section of an item starts and ends (past its {@code ]}) in {@code line[start, end)},
     * this argument's text; null when it has none or this argument takes no item components.
     */
    public int[] componentSection(String line, int start, int end) {
        if (items == null) {
            return null;
        }
        int open = start;
        while (open < end && line.charAt(open) != '[' && line.charAt(open) != '{') {
            open++;
        }
        if (open >= end || line.charAt(open) != '[') {
            return null;
        }
        int groupEnd = Readers.findGroupEnd(line, open, end);
        return groupEnd < 0 ? null : new int[] {open, groupEnd};
    }

    /** Whether items' component sections are predicates ({@code |} and {@code ~}). */
    public boolean componentPredicate() {
        return items != null && items.predicate();
    }

    /** Whether {@code line[start, end)}, this argument's text, is a value written inline rather than an id. */
    public boolean isInlineValue(String line, int start, int end) {
        return inline && start < end && isInlineStart(line.charAt(start));
    }

    /** The data pack resource kind this argument refers to, or null. */
    public String resourceKind() {
        return resourceKind;
    }

    @Override
    public TokenKind kind() {
        return TokenKind.RESOURCE_LOCATION;
    }

    @Override
    protected void read(StringReader reader) throws CommandSyntaxException {
        if (!reader.canRead()) {
            throw Readers.error(reader, "Expected a resource location");
        }
        if (words != null && !open && words.contains(wordAt(reader))) {
            // a slot name: the game reads up to the next space
            reader.setCursor(reader.getCursor() + wordAt(reader).length());
            return;
        }
        if (open || (inline && isInlineStart(reader.peek()))) {
            int start = reader.getCursor();
            Readers.readBalancedToken(reader);
            if (inline && isInlineStart(reader.getString().charAt(start))) {
                // the game reads the value as SNBT first: a syntax error fails the command
                com.asdrucorp.intellip.language.snbt.SnbtDocument document =
                        com.asdrucorp.intellip.language.snbt.SnbtDocument.parse(reader.getString(), start, reader.getCursor());
                com.asdrucorp.intellip.language.snbt.SnbtDocument.Problem problem = document.firstProblem();
                if (problem != null) {
                    throw new TokenSpanException(problem.message(), reader.getString(), problem.start(), problem.end());
                }
            }
            return;
        }
        String id = "";
        if (allowWildcard && reader.peek() == '*') {
            reader.skip();
        } else {
            id = readId(reader);
        }
        if (allowStates && reader.canRead() && reader.peek() == '[') {
            int open = reader.getCursor();
            skipGroup(reader);
            if (blocks != null) {
                checkStates(reader.getString(), open, reader.getCursor() - 1, id);
            }
        }
        if (allowNbt && reader.canRead() && reader.peek() == '{') {
            skipGroup(reader);
        }
    }

    /** The text from the cursor up to the next space. */
    private static String wordAt(StringReader reader) {
        String s = reader.getString();
        int end = s.indexOf(' ', reader.getCursor());
        return s.substring(reader.getCursor(), end < 0 ? s.length() : end);
    }

    private String readId(StringReader reader) throws CommandSyntaxException {
        int start = reader.getCursor();
        if (allowTag && reader.peek() == '#') {
            reader.skip();
        }
        int idStart = reader.getCursor();
        while (reader.canRead() && Readers.isResourceChar(reader.peek())) {
            reader.skip();
        }
        String id = reader.getString().substring(idStart, reader.getCursor());
        if (id.isEmpty()) {
            reader.setCursor(start);
            throw Readers.error(reader, reader.canRead() && reader.peek() == '#'
                    ? "Tags are not allowed here"
                    : "Expected a resource location");
        }
        int colon = id.indexOf(':');
        if (id.indexOf(':', colon + 1) >= 0 || (colon >= 0 && id.substring(0, colon).indexOf('/') >= 0)) {
            reader.setCursor(start);
            throw Readers.error(reader, "Invalid resource location: " + id);
        }
        return (allowTag && reader.getString().charAt(start) == '#' ? "#" : "") + id;
    }

    /**
     * Checks the {@code name=value} pairs between {@code open} (the {@code [}) and {@code close} (the {@code ]}) against
     * the block's properties; tags accept any property some block has. An id the report does not know is not checked.
     */
    private void checkStates(String s, int open, int close, String written) throws CommandSyntaxException {
        boolean tag = written.startsWith("#");
        String block = tag ? null : RegistryData.normalize(written);
        if (!tag && !blocks.knows(block)) {
            return;
        }
        Map<String, List<String>> allowed = tag ? blocks.anyBlock() : blocks.properties(block);
        Set<String> seen = new HashSet<>();
        int i = open + 1;
        while (i < close) {
            int entryEnd = s.indexOf(',', i);
            if (entryEnd < 0 || entryEnd > close) {
                entryEnd = close;
            }
            int equals = s.indexOf('=', i);
            int nameEnd = equals < 0 || equals > entryEnd ? entryEnd : equals;
            int nameStart = skipSpaces(s, i, nameEnd);
            String name = s.substring(nameStart, trimEnd(s, nameStart, nameEnd));
            int nameStop = nameStart + name.length();
            if (name.isEmpty()) {
                throw new TokenSpanException("Expected a property name", s, i, Math.max(i + 1, entryEnd));
            }
            List<String> values = allowed.get(name);
            if (values == null) {
                throw new TokenSpanException(BlockStates.unknownProperty(block, allowed, name), s, nameStart, nameStop);
            }
            if (!seen.add(name)) {
                throw new TokenSpanException("Property '" + name + "' can only be set once", s, nameStart, nameStop);
            }
            if (equals < 0 || equals > entryEnd) {
                throw new TokenSpanException("Expected '=' and a value for property '" + name + "'", s, nameStart, nameStop);
            }
            int valueStart = skipSpaces(s, equals + 1, entryEnd);
            String value = s.substring(valueStart, trimEnd(s, valueStart, entryEnd));
            if (value.isEmpty()) {
                throw new TokenSpanException("Expected a value for property '" + name + "'", s, nameStart, equals + 1);
            }
            if (!values.contains(value)) {
                throw new TokenSpanException(BlockStates.unknownValue(name, values, value), s, valueStart,
                        valueStart + value.length());
            }
            i = entryEnd + 1;
        }
    }

    private static int skipSpaces(String s, int from, int limit) {
        int i = from;
        while (i < limit && Character.isWhitespace(s.charAt(i))) {
            i++;
        }
        return i;
    }

    private static int trimEnd(String s, int from, int limit) {
        int i = limit;
        while (i > from && Character.isWhitespace(s.charAt(i - 1))) {
            i--;
        }
        return i;
    }

    private static void skipGroup(StringReader reader) throws CommandSyntaxException {
        int end = Readers.findGroupEnd(reader.getString(), reader.getCursor(), reader.getTotalLength());
        if (end < 0) {
            throw Readers.error(reader, "Unclosed '" + reader.peek() + "'");
        }
        reader.setCursor(end);
    }

    private static boolean isInlineStart(char c) {
        return c == '{' || c == '[' || c == '"' || c == '\'';
    }

    @Override
    public void highlight(String line, int start, int end, TokenSink sink) {
        if (start < end && inline && isInlineStart(line.charAt(start))) {
            StructureLexer.lexSnbt(line, start, end, sink, false);
            return;
        }
        if (words != null && words.contains(line.substring(start, end))) {
            sink.token(start, end, TokenKind.IDENTIFIER);
            return;
        }
        int i = start;
        while (i < end && line.charAt(i) != '[' && line.charAt(i) != '{') {
            i++;
        }
        sink.token(start, i, TokenKind.RESOURCE_LOCATION);
        if (i < end && line.charAt(i) == '[') {
            int groupEnd = Readers.findGroupEnd(line, i, end);
            int stop = groupEnd < 0 ? end : groupEnd;
            StructureLexer.lexOptions(line, i, stop, sink);
            i = stop;
        }
        if (i < end && line.charAt(i) == '{') {
            StructureLexer.lexSnbt(line, i, end, sink, false);
        }
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        String typed = builder.getRemaining();
        if (inline && (resourceKind != null || parser != null) && context.getSource() instanceof ParseSource source) {
            if (!typed.isEmpty() && (typed.charAt(0) == '{' || typed.charAt(0) == '[')) {
                com.asdrucorp.intellip.language.CompletionResult found =
                        source.inline().complete(resourceKind, parser, typed, typed.length());
                if (found == null) {
                    return builder.buildFuture();
                }
                SuggestionsBuilder at = builder.createOffset(builder.getStart() + found.replaceStart());
                for (com.asdrucorp.intellip.language.CompletionItem item : found.items()) {
                    at.suggest(item.insertText(), new com.mojang.brigadier.LiteralMessage(item.detail()));
                }
                return at.buildFuture();
            }
            if (typed.isEmpty() && source.inline().complete(resourceKind, parser, "{", 1) != null) {
                // the inline form shows next to the ids, like a compound argument's brace
                builder.suggest("{", new com.mojang.brigadier.LiteralMessage("inline " + resourceKind));
            }
        }
        if (blocks != null && allowStates) {
            int bracket = typed.indexOf('[');
            if (bracket > 0 && typed.indexOf('{') < 0 && typed.indexOf(']') < 0) {
                return suggestStates(typed, bracket, builder);
            }
        }
        if (items != null && allowStates) {
            int bracket = typed.indexOf('[');
            if (bracket > 0 && typed.indexOf('{') != 0) {
                int firstBrace = typed.indexOf('{');
                if (firstBrace < 0 || firstBrace > bracket) {
                    int value = items.textValueStart(typed, bracket);
                    var text = value < 0 ? null : TextCompletions.of(items.checker(), registries, context.getSource());
                    if (text != null) {
                        com.asdrucorp.intellip.language.nbt.NbtCompletion.Suggestions found =
                                text.apply(typed.substring(value));
                        return SnbtArgument.suggest(new com.asdrucorp.intellip.language.nbt.NbtCompletion.Suggestions(
                                value + found.start(), found.items()), builder);
                    }
                    int name = ItemComponents.nameStart(typed, bracket);
                    int equals = typed.indexOf('=', name);
                    if (equals >= 0 && typed.substring(name, equals).indexOf('~') < 0
                            && context.getSource() instanceof ParseSource source) {
                        // the value of a component, completed by the JSON schema of item components
                        ComponentSection section = ComponentSection.of(typed.substring(bracket), items.predicate());
                        com.asdrucorp.intellip.language.CompletionResult found = source.inline().complete(
                                com.asdrucorp.intellip.language.json.JsonSchema.ITEM_COMPONENTS, null,
                                section.text(), section.text().length());
                        if (found == null) {
                            return builder.buildFuture();
                        }
                        SuggestionsBuilder at = builder.createOffset(
                                builder.getStart() + bracket + section.back()[found.replaceStart()]);
                        for (com.asdrucorp.intellip.language.CompletionItem item : found.items()) {
                            at.suggest(item.insertText(), new com.mojang.brigadier.LiteralMessage(item.detail()));
                        }
                        return at.buildFuture();
                    }
                    return Readers.suggest(items.suggestNames(typed, bracket),
                            builder.createOffset(builder.getStart() + ItemComponents.nameStart(typed, bracket)));
                }
            }
        }
        int brace = nbtStart(typed);
        if (brace > 0 && nbt != null && blockEntity(typed, 0) != null) {
            com.asdrucorp.intellip.language.nbt.NbtCompletion.Suggestions found =
                    com.asdrucorp.intellip.language.nbt.NbtCompletion.snbt(typed.substring(brace),
                            blockEntity(typed, 0), nbt.schemas(),
                            TextCompletions.of(nbt.components(), registries, context.getSource()),
                            TextCompletions.lookup(registries, context.getSource()).ids());
            return SnbtArgument.suggest(new com.asdrucorp.intellip.language.nbt.NbtCompletion.Suggestions(
                    brace + found.start(), found.items()), builder);
        }
        if (typed.indexOf('[') >= 0 || typed.indexOf('{') >= 0) {
            return builder.buildFuture();
        }
        return Readers.suggest(suggestionCandidates(context.getSource()), builder);
    }

    /** Property names (inserted with their {@code =}) or the values of the property being written, inside {@code [ ]}. */
    private CompletableFuture<Suggestions> suggestStates(String typed, int bracket, SuggestionsBuilder builder) {
        String written = typed.substring(0, bracket);
        boolean tag = written.startsWith("#");
        String block = RegistryData.normalize(tag ? written.substring(1) : written);
        if (!tag && !blocks.knows(block)) {
            return builder.buildFuture();
        }
        Map<String, List<String>> allowed = tag ? blocks.anyBlock() : blocks.properties(block);
        int segment = Math.max(typed.lastIndexOf(',') + 1, bracket + 1);
        int equals = typed.indexOf('=', segment);
        if (equals >= 0) {
            String property = typed.substring(segment, equals).trim();
            int valueStart = skipSpaces(typed, equals + 1, typed.length());
            return Readers.suggest(allowed.getOrDefault(property, List.of()),
                    builder.createOffset(builder.getStart() + valueStart));
        }
        Set<String> present = new HashSet<>();
        for (String entry : typed.substring(bracket + 1, segment).split(",")) {
            present.add(entry.split("=", 2)[0].trim());
        }
        List<String> names = allowed.keySet().stream().filter(name -> !present.contains(name))
                .map(name -> name + "=").toList();
        int nameStart = skipSpaces(typed, segment, typed.length());
        return Readers.suggest(names, builder.createOffset(builder.getStart() + nameStart));
    }

    /** Where the {@code {nbt}} part of {@code typed} starts (after the id and any {@code [states]}), or -1. */
    private static int nbtStart(String typed) {
        int i = idEnd(typed, 0, typed.length());
        if (i < typed.length() && typed.charAt(i) == '[') {
            int close = Readers.findGroupEnd(typed, i, typed.length());
            if (close < 0) {
                return -1;
            }
            i = close;
        }
        return i < typed.length() && typed.charAt(i) == '{' ? i : -1;
    }

    private Collection<String> suggestionCandidates(Object source) {
        if (resourceKind == null || !(source instanceof ParseSource parseSource)) {
            return candidates;
        }
        DataResources resources = parseSource.resources();
        Set<String> all = new LinkedHashSet<>(candidates);
        all.addAll(resources.elements(resourceKind));
        if (allowTag) {
            for (String tag : resources.tags(resourceKind)) {
                all.add("#" + tag);
            }
        }
        return all;
    }

    @Override
    public Collection<String> getExamples() {
        return List.of("minecraft:stone", "foo:bar");
    }
}
