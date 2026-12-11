package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.ParseSource;
import com.asdrucorp.intellip.language.TokenKind;
import com.asdrucorp.intellip.language.TokenSink;
import com.asdrucorp.intellip.language.Typos;
import com.asdrucorp.intellip.language.nbt.NbtChecker;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolKind;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * {@code minecraft:entity}, {@code minecraft:score_holder} and {@code minecraft:game_profile}: a
 * selector ({@code @e[type=zombie,limit=1]}), a player name or UUID, or {@code *} for score holders.
 */
public final class EntityArgument extends TextArgument {

    static final List<String> SELECTORS = List.of("@a", "@e", "@n", "@p", "@r", "@s");
    private static final String ADVANCEMENTS = "advancements";
    private static final List<String> SORTS = List.of("arbitrary", "furthest", "nearest", "random");
    private static final List<String> GAMEMODES = List.of("adventure", "creative", "spectator", "survival");

    private final boolean allowWildcard;
    private final boolean single;
    private final boolean playersOnly;
    private final boolean strictNames;
    private final Collection<String> entityTypes;
    private final SelectorOptions options;

    /**
     * @param single      a selector that may pick more than one is an error, as in game ({@code teleport <destination>}
     *                    takes {@code @s}, not {@code @a}); this is also what lets Brigadier pick {@code <targets>}
     *                    for {@code teleport @a }
     * @param playersOnly a selector that may pick other entities is an error
     * @param strictNames a name is what the game's selector parser reads: an unquoted or quoted string of at most 16
     *                    characters, or a UUID ({@code ~} is no name, so {@code teleport @a ~ ~ ~} is a location)
     */
    private EntityArgument(boolean allowWildcard, boolean single, boolean playersOnly, boolean strictNames,
                           Collection<String> entityTypes, SelectorOptions options) {
        this.allowWildcard = allowWildcard;
        this.single = single;
        this.playersOnly = playersOnly;
        this.strictNames = strictNames;
        this.entityTypes = entityTypes;
        this.options = options;
    }

    /** {@code minecraft:entity}: its {@code amount} ({@code single}) and {@code type} ({@code players}) properties. */
    public static EntityArgument entity(boolean single, boolean playersOnly, Collection<String> entityTypes) {
        return entity(single, playersOnly, entityTypes, SelectorOptions.EMPTY);
    }

    public static EntityArgument entity(boolean single, boolean playersOnly, Collection<String> entityTypes,
                                        SelectorOptions options) {
        return new EntityArgument(false, single, playersOnly, true, entityTypes, options);
    }

    /** {@code minecraft:game_profile}: players only; names are any word. */
    public static EntityArgument gameProfile(Collection<String> entityTypes) {
        return gameProfile(entityTypes, SelectorOptions.EMPTY);
    }

    public static EntityArgument gameProfile(Collection<String> entityTypes, SelectorOptions options) {
        return new EntityArgument(false, false, true, false, entityTypes, options);
    }

    /** {@code minecraft:score_holder}: {@code *} or any word ({@code #fake}, {@code $x}) besides selectors. */
    public static EntityArgument scoreHolder(boolean single, Collection<String> entityTypes) {
        return scoreHolder(single, entityTypes, SelectorOptions.EMPTY);
    }

    public static EntityArgument scoreHolder(boolean single, Collection<String> entityTypes, SelectorOptions options) {
        return new EntityArgument(true, single, false, false, entityTypes, options);
    }

    @Override
    public TokenKind kind() {
        return TokenKind.SELECTOR;
    }

    @Override
    protected void read(StringReader reader) throws CommandSyntaxException {
        if (!reader.canRead()) {
            throw Readers.error(reader, "Expected an entity");
        }
        int start = reader.getCursor();
        boolean many;
        boolean entities;
        boolean self = false;
        if (reader.peek() == '@') {
            reader.skip();
            if (!reader.canRead() || "aenprs".indexOf(reader.peek()) < 0) {
                throw Readers.error(reader, "Unknown selector type, expected one of @a @e @n @p @r @s");
            }
            char type = reader.read();
            many = type == 'a' || type == 'e';
            entities = type == 'e' || type == 'n' || type == 's';
            self = type == 's';
            if (reader.canRead() && reader.peek() == '[') {
                int open = reader.getCursor();
                int end = Readers.findGroupEnd(reader.getString(), open, reader.getTotalLength());
                if (end < 0) {
                    throw Readers.error(reader, "Expected ']' to close selector options");
                }
                checkOptions(reader.getString(), open + 1, end - 1);
                reader.setCursor(end);
                String limit = option(reader.getString(), open + 1, end - 1, "limit");
                if (limit != null) {
                    try {
                        many = Integer.parseInt(limit) > 1;
                    } catch (NumberFormatException e) {
                        // macro placeholder or typo: the game reports the number, not the amount
                    }
                }
                String entityType = option(reader.getString(), open + 1, end - 1, "type");
                if (entityType != null && (entityType.equals("player") || entityType.equals("minecraft:player"))) {
                    entities = false;
                }
            }
        } else if (allowWildcard && reader.peek() == '*') {
            reader.skip();
            return;
        } else {
            String word = strictNames ? readName(reader) : Readers.readWord(reader, "a player name, UUID or selector");
            many = false;
            entities = isUuid(word);
        }
        // EntityArgument.parse: the same checks, in the same order, with the game's messages
        if (single && many) {
            throw new TokenSpanException(playersOnly
                    ? "Only one player is allowed, but the provided selector allows more than one"
                    : "Only one entity is allowed, but the provided selector allows more than one",
                    reader.getString(), start, reader.getCursor());
        }
        if (playersOnly && entities && !self) {
            throw new TokenSpanException("Only players may be affected by this command, but the provided selector includes entities",
                    reader.getString(), start, reader.getCursor());
        }
    }

    /**
     * One {@code key=value} of a selector: offsets in the line, the value without a leading {@code !} ({@code negated}).
     * {@code valueStart} is -1 when there is no {@code =}.
     */
    record Option(String key, int keyStart, int keyEnd, int valueStart, int valueEnd, boolean negated) {

        String value(String line) {
            return valueStart < 0 ? "" : line.substring(valueStart, valueEnd);
        }
    }

    /** The options between {@code from} and {@code to} (inside the brackets), split at top-level commas. */
    static List<Option> options(String s, int from, int to) {
        List<Option> found = new ArrayList<>();
        for (int[] part : split(s, from, to)) {
            int keyStart = skipSpaces(s, part[0], part[1]);
            if (keyStart >= part[1]) {
                continue;
            }
            int eq = s.indexOf('=', keyStart);
            if (eq < 0 || eq >= part[1]) {
                found.add(new Option(s.substring(keyStart, trimEnd(s, keyStart, part[1])), keyStart,
                        trimEnd(s, keyStart, part[1]), -1, -1, false));
                continue;
            }
            int keyEnd = trimEnd(s, keyStart, eq);
            int valueStart = skipSpaces(s, eq + 1, part[1]);
            boolean negated = valueStart < part[1] && s.charAt(valueStart) == '!';
            if (negated) {
                valueStart = skipSpaces(s, valueStart + 1, part[1]);
            }
            found.add(new Option(s.substring(keyStart, keyEnd), keyStart, keyEnd, valueStart,
                    Math.max(valueStart, trimEnd(s, valueStart, part[1])), negated));
        }
        return found;
    }

    /** The {@code [from, to)} ranges between top-level commas, quotes and nested brackets respected. */
    private static List<int[]> split(String s, int from, int to) {
        List<int[]> parts = new ArrayList<>();
        int segment = from;
        int depth = 0;
        for (int i = from; i <= to; i++) {
            char c = i < to ? s.charAt(i) : ',';
            if (c == '"' || c == '\'') {
                int close = s.indexOf(c, i + 1);
                i = close < 0 || close >= to ? to - 1 : close;
            } else if (c == '{' || c == '[') {
                depth++;
            } else if (c == '}' || c == ']') {
                depth--;
            } else if (c == ',' && depth <= 0) {
                parts.add(new int[]{segment, i});
                segment = i + 1;
            }
        }
        return parts;
    }

    private static int skipSpaces(String s, int from, int to) {
        while (from < to && Readers.isWhitespace(s.charAt(from))) {
            from++;
        }
        return from;
    }

    private static int trimEnd(String s, int from, int to) {
        while (to > from && Readers.isWhitespace(s.charAt(to - 1))) {
            to--;
        }
        return to;
    }

    /**
     * The value of the last {@code key=} option between {@code from} and {@code to} (inside the brackets), or null.
     * Negated values ({@code type=!player}) count as absent: they never narrow the selection.
     */
    private static String option(String s, int from, int to, String key) {
        String found = null;
        for (Option option : options(s, from, to)) {
            if (option.key().equals(key) && option.valueStart() >= 0) {
                found = option.negated() ? null : option.value(s);
            }
        }
        return found;
    }

    /**
     * {@code EntitySelectorParser.parseOptions}: every key must be an option the game registers ("Unknown option"; a
     * {@code !} goes before the value, never the key) and be followed by {@code =}. Unknown keys are only errors when
     * the options were read from the game.
     */
    private void checkOptions(String s, int from, int to) throws CommandSyntaxException {
        for (Option option : options(s, from, to)) {
            String key = option.key();
            if (key.startsWith("!")) {
                String bare = key.substring(1).trim();
                throw new TokenSpanException("Unknown option '" + key + "': put '!' before the value ("
                        + bare + "=!…)", s, option.keyStart(), option.keyEnd());
            }
            if (options.read() && !options.has(key)) {
                throw new TokenSpanException("Unknown option '" + key + "'" + Typos.hint(key, options.names()), s,
                        option.keyStart(), option.keyEnd());
            }
            if (option.valueStart() < 0) {
                throw new TokenSpanException("Expected value for option '" + key + "'", s, option.keyStart(),
                        option.keyEnd());
            }
        }
    }

    /**
     * The ids written where an option's value names a data pack file ({@code predicate=ns:p}, {@code type=#ns:tag}, the
     * keys of {@code advancements={ns:a=true}}), for links. Offsets are line offsets; {@code start}/{@code end} are the
     * argument's.
     */
    public List<NbtChecker.Found> references(String line, int start, int end) {
        if (end - start < 4 || line.charAt(start) != '@' || line.charAt(start + 2) != '[') {
            return List.of();
        }
        int close = Readers.findGroupEnd(line, start + 2, end);
        if (close < 0) {
            return List.of();
        }
        List<NbtChecker.Found> found = new ArrayList<>();
        for (Option option : options(line, start + 3, close - 1)) {
            String kind = options.kind(option.key());
            if (kind == null || option.valueStart() < 0 || option.valueEnd() <= option.valueStart()) {
                continue;
            }
            if (option.key().equals(ADVANCEMENTS)) {
                advancementIds(line, option, kind, found);
                continue;
            }
            String value = line.substring(option.valueStart(), option.valueEnd());
            // a registry entry (type=zombie) has no file; its tag (type=#minecraft:skeletons) does
            if (kind.equals("minecraft:entity_type") && !value.startsWith("#")) {
                continue;
            }
            found.add(new NbtChecker.Found(option.valueStart(), option.valueEnd(), value, kind));
        }
        return found;
    }

    /** The advancement ids of {@code advancements={ns:a=true,ns:b={criterion=true}}}. */
    private static void advancementIds(String line, Option option, String kind, List<NbtChecker.Found> found) {
        int open = option.valueStart();
        if (line.charAt(open) != '{') {
            return;
        }
        int close = Readers.findGroupEnd(line, open, option.valueEnd());
        int to = close < 0 ? option.valueEnd() : close - 1;
        for (Option entry : options(line, open + 1, to)) {
            if (!entry.key().isEmpty()) {
                found.add(new NbtChecker.Found(entry.keyStart(), entry.keyEnd(), entry.key(), kind));
            }
        }
    }

    /** EntitySelectorParser.parseNameOrUUID: {@code reader.readString()}, then a UUID or a name of 1 to 16 characters. */
    private static String readName(StringReader reader) throws CommandSyntaxException {
        int start = reader.getCursor();
        String name = reader.readString();
        if (!isUuid(name) && (name.isEmpty() || name.length() > 16)) {
            reader.setCursor(start);
            throw Readers.error(reader, "Invalid name or UUID");
        }
        return name;
    }

    private static boolean isUuid(String word) {
        if (word.indexOf('-') < 0) {
            return false;
        }
        try {
            UUID.fromString(word);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    public void highlight(String line, int start, int end, TokenSink sink) {
        highlightSelector(line, start, end, sink);
    }

    /** Also used by the fallback lexer and by message arguments. */
    public static void highlightSelector(String line, int start, int end, TokenSink sink) {
        if (line.charAt(start) == '@' && end - start >= 2) {
            sink.token(start, start + 2, TokenKind.SELECTOR);
            if (start + 2 < end && line.charAt(start + 2) == '[') {
                StructureLexer.lexOptions(line, start + 2, end, sink);
            }
        } else {
            sink.token(start, end, TokenKind.SELECTOR);
        }
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        String typed = builder.getRemaining();
        if (typed.length() >= 3 && typed.charAt(0) == '@' && typed.charAt(2) == '[') {
            if (Readers.findGroupEnd(typed, 2, typed.length()) >= 0) {
                return builder.buildFuture();
            }
            ParseSource source = context.getSource() instanceof ParseSource parse ? parse : ParseSource.INSTANCE;
            return suggestOption(builder, typed, source.symbols(), source.resources());
        }
        List<String> candidates = new ArrayList<>(SELECTORS);
        if (allowWildcard) {
            candidates.add("*");
        }
        return Readers.suggest(candidates, builder);
    }

    /**
     * Suggests an option key (those the game registers), or a value: entity types and their tags for {@code type=},
     * ids of the option's kind ({@code predicate=}), advancement ids and {@code true}/{@code false} inside
     * {@code advancements={…}}, {@code sort=}, {@code gamemode=}, {@code tag=} (the project's tags) and the objectives
     * inside {@code scores={…}}.
     */
    private CompletableFuture<Suggestions> suggestOption(SuggestionsBuilder builder, String typed, ProjectSymbols symbols,
                                                        DataResources resources) {
        int scores = openScores(typed);
        if (scores >= 0) {
            int scoreSeparator = Math.max(typed.lastIndexOf('{'), typed.lastIndexOf(','));
            String score = typed.substring(scoreSeparator + 1);
            if (score.indexOf('=') >= 0) {
                return builder.buildFuture();
            }
            SuggestionsBuilder names = builder.createOffset(builder.getStart() + scoreSeparator + 1 + leadingSpaces(score));
            return Readers.suggest(symbols.names(SymbolKind.OBJECTIVE), names);
        }
        int advancements = openAdvancements(typed);
        if (advancements >= 0) {
            return suggestAdvancement(builder, typed, advancements, resources);
        }
        int separator = Math.max(typed.lastIndexOf('['), typed.lastIndexOf(','));
        String segment = typed.substring(separator + 1);
        int eq = segment.indexOf('=');
        if (eq < 0) {
            SuggestionsBuilder keys = builder.createOffset(builder.getStart() + separator + 1 + leadingSpaces(segment));
            return Readers.suggest(options.names().stream().map(name -> name + "=").toList(), keys);
        }
        String key = segment.substring(0, eq).trim();
        int valueStart = separator + 1 + eq + 1;
        if (valueStart < typed.length() && typed.charAt(valueStart) == '!') {
            valueStart++;
        }
        SuggestionsBuilder values = builder.createOffset(builder.getStart() + valueStart);
        String kind = options.kind(key);
        return switch (key) {
            case "type" -> {
                List<String> types = new ArrayList<>(entityTypes);
                resources.tags(kind == null ? "minecraft:entity_type" : kind).forEach(tag -> types.add("#" + tag));
                yield Readers.suggest(types, values);
            }
            case "sort" -> Readers.suggest(SORTS, values);
            case "gamemode" -> Readers.suggest(GAMEMODES, values);
            case "tag" -> Readers.suggest(symbols.names(SymbolKind.TAG), values);
            case "team" -> Readers.suggest(symbols.names(SymbolKind.TEAM), values);
            case ADVANCEMENTS -> Readers.suggest(List.of("{"), values);
            case "scores" -> Readers.suggest(List.of("{"), values);
            case "nbt" -> Readers.suggest(List.of("{"), values);
            default -> {
                if (kind == null) {
                    yield values.buildFuture();
                }
                List<String> ids = new ArrayList<>(resources.elements(kind));
                resources.tags(kind).forEach(tag -> ids.add("#" + tag));
                yield Readers.suggest(ids, values);
            }
        };
    }

    /** Where the entries of an unclosed {@code advancements={} at the end of {@code typed} start, or -1. */
    private static int openAdvancements(String typed) {
        int at = typed.lastIndexOf(ADVANCEMENTS);
        if (at < 0) {
            return -1;
        }
        int i = at + ADVANCEMENTS.length();
        while (i < typed.length() && (Readers.isWhitespace(typed.charAt(i)) || typed.charAt(i) == '=')) {
            i++;
        }
        if (i >= typed.length() || typed.charAt(i) != '{' || Readers.findGroupEnd(typed, i, typed.length()) >= 0) {
            return -1;
        }
        return i + 1;
    }

    /**
     * Inside {@code advancements={…}}: an advancement id, then {@code true}/{@code false} or {@code {} for its criteria
     * (any name: criteria are the advancement file's own keys).
     */
    private CompletableFuture<Suggestions> suggestAdvancement(SuggestionsBuilder builder, String typed, int open,
                                                              DataResources resources) {
        int nested = typed.indexOf('{', open);
        if (nested >= 0) {
            // criteria of one advancement: name=true|false
            int separator = Math.max(typed.lastIndexOf('{'), typed.lastIndexOf(','));
            String entry = typed.substring(separator + 1);
            int eq = entry.indexOf('=');
            if (eq < 0) {
                return builder.buildFuture();
            }
            return Readers.suggest(List.of("true", "false"),
                    builder.createOffset(builder.getStart() + separator + 1 + eq + 1));
        }
        int separator = Math.max(typed.lastIndexOf('{'), typed.lastIndexOf(','));
        String entry = typed.substring(separator + 1);
        int eq = entry.indexOf('=');
        if (eq < 0) {
            SuggestionsBuilder ids = builder.createOffset(builder.getStart() + separator + 1 + leadingSpaces(entry));
            return Readers.suggest(resources.elements(options.kind(ADVANCEMENTS) == null ? "minecraft:advancement"
                    : options.kind(ADVANCEMENTS)), ids);
        }
        return Readers.suggest(List.of("true", "false", "{"),
                builder.createOffset(builder.getStart() + separator + 1 + eq + 1));
    }

    /** Where the objectives of an unclosed {@code scores={} at the end of {@code typed} start, or -1. */
    private static int openScores(String typed) {
        int scores = typed.lastIndexOf("scores");
        if (scores < 0) {
            return -1;
        }
        int i = scores + "scores".length();
        while (i < typed.length() && (Readers.isWhitespace(typed.charAt(i)) || typed.charAt(i) == '=')) {
            i++;
        }
        if (i >= typed.length() || typed.charAt(i) != '{' || typed.indexOf('}', i) >= 0) {
            return -1;
        }
        return i + 1;
    }

    private static int leadingSpaces(String s) {
        int i = 0;
        while (i < s.length() && Readers.isWhitespace(s.charAt(i))) {
            i++;
        }
        return i;
    }

    @Override
    public Collection<String> getExamples() {
        return List.of("Steve", "@e[type=zombie]", "@s");
    }
}
