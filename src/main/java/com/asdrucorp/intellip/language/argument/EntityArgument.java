package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.ParseSource;
import com.asdrucorp.intellip.language.TokenKind;
import com.asdrucorp.intellip.language.TokenSink;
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
    static final List<String> OPTIONS = List.of(
            "advancements=", "distance=", "dx=", "dy=", "dz=", "gamemode=", "level=", "limit=", "name=",
            "nbt=", "predicate=", "scores=", "sort=", "tag=", "team=", "type=", "x=", "x_rotation=", "y=",
            "y_rotation=", "z=");
    private static final List<String> SORTS = List.of("arbitrary", "furthest", "nearest", "random");
    private static final List<String> GAMEMODES = List.of("adventure", "creative", "spectator", "survival");

    private final boolean allowWildcard;
    private final boolean single;
    private final boolean playersOnly;
    private final boolean strictNames;
    private final Collection<String> entityTypes;

    /**
     * @param single      a selector that may pick more than one is an error, as in game ({@code teleport <destination>}
     *                    takes {@code @s}, not {@code @a}); this is also what lets Brigadier pick {@code <targets>}
     *                    for {@code teleport @a }
     * @param playersOnly a selector that may pick other entities is an error
     * @param strictNames a name is what the game's selector parser reads: an unquoted or quoted string of at most 16
     *                    characters, or a UUID ({@code ~} is no name, so {@code teleport @a ~ ~ ~} is a location)
     */
    private EntityArgument(boolean allowWildcard, boolean single, boolean playersOnly, boolean strictNames,
                           Collection<String> entityTypes) {
        this.allowWildcard = allowWildcard;
        this.single = single;
        this.playersOnly = playersOnly;
        this.strictNames = strictNames;
        this.entityTypes = entityTypes;
    }

    /** {@code minecraft:entity}: its {@code amount} ({@code single}) and {@code type} ({@code players}) properties. */
    public static EntityArgument entity(boolean single, boolean playersOnly, Collection<String> entityTypes) {
        return new EntityArgument(false, single, playersOnly, true, entityTypes);
    }

    /** {@code minecraft:game_profile}: players only; names are any word. */
    public static EntityArgument gameProfile(Collection<String> entityTypes) {
        return new EntityArgument(false, false, true, false, entityTypes);
    }

    /** {@code minecraft:score_holder}: {@code *} or any word ({@code #fake}, {@code $x}) besides selectors. */
    public static EntityArgument scoreHolder(boolean single, Collection<String> entityTypes) {
        return new EntityArgument(true, single, false, false, entityTypes);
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
     * The value of the last {@code key=} option between {@code from} and {@code to} (inside the brackets), or null.
     * Negated values ({@code type=!player}) count as absent: they never narrow the selection.
     */
    private static String option(String s, int from, int to, String key) {
        String found = null;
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
            } else if (c == ',' && depth == 0) {
                String part = s.substring(segment, i);
                int eq = part.indexOf('=');
                if (eq > 0 && part.substring(0, eq).trim().equals(key)) {
                    String value = part.substring(eq + 1).trim();
                    found = value.startsWith("!") ? null : value;
                }
                segment = i + 1;
            }
        }
        return found;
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
            ProjectSymbols symbols = context.getSource() instanceof ParseSource source ? source.symbols() : ProjectSymbols.EMPTY;
            return suggestOption(builder, typed, symbols);
        }
        List<String> candidates = new ArrayList<>(SELECTORS);
        if (allowWildcard) {
            candidates.add("*");
        }
        return Readers.suggest(candidates, builder);
    }

    /**
     * Suggests an option key, or a value for {@code type=}, {@code sort=}, {@code gamemode=}, {@code tag=} (the project's
     * tags) and the objectives inside {@code scores={…}}.
     */
    private CompletableFuture<Suggestions> suggestOption(SuggestionsBuilder builder, String typed, ProjectSymbols symbols) {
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
        int separator = Math.max(typed.lastIndexOf('['), typed.lastIndexOf(','));
        String segment = typed.substring(separator + 1);
        int eq = segment.indexOf('=');
        if (eq < 0) {
            SuggestionsBuilder keys = builder.createOffset(builder.getStart() + separator + 1 + leadingSpaces(segment));
            return Readers.suggest(OPTIONS, keys);
        }
        String key = segment.substring(0, eq).trim();
        int valueStart = separator + 1 + eq + 1;
        if (valueStart < typed.length() && typed.charAt(valueStart) == '!') {
            valueStart++;
        }
        SuggestionsBuilder values = builder.createOffset(builder.getStart() + valueStart);
        return switch (key) {
            case "type" -> Readers.suggest(entityTypes, values);
            case "sort" -> Readers.suggest(SORTS, values);
            case "gamemode" -> Readers.suggest(GAMEMODES, values);
            case "tag" -> Readers.suggest(symbols.names(SymbolKind.TAG), values);
            default -> values.buildFuture();
        };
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
