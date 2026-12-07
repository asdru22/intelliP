package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.ParseSource;
import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.TokenKind;
import com.asdrucorp.intellip.language.TokenSink;
import com.asdrucorp.intellip.language.component.ComponentChecker;
import com.asdrucorp.intellip.language.component.ComponentCompletion;
import com.asdrucorp.intellip.language.component.ComponentReferences;
import com.asdrucorp.intellip.language.nbt.NbtChecker;
import com.asdrucorp.intellip.language.nbt.NbtCompletion;
import com.asdrucorp.intellip.language.nbt.NbtSchemas;
import com.asdrucorp.intellip.language.nbt.NbtType;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.snbt.SnbtDocument;
import com.asdrucorp.intellip.language.snbt.SnbtNode;
import com.asdrucorp.intellip.language.symbol.SymbolUse;
import com.mojang.brigadier.LiteralMessage;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * SNBT-like values: {@code nbt_compound_tag}, {@code nbt_tag}, {@code nbt_path}, {@code component},
 * {@code style}. Parsed with {@link SnbtDocument}, so syntax errors are reported where they are; paths
 * ({@code nbt_path}) only get balanced brackets. A {@code component} or {@code style} is also checked against the game's text
 * component codec ({@link ComponentChecker}): what the game would reject is an error, what it silently ignores (an unknown
 * key) a {@linkplain #warnings warning}. Plain NBT and paths are checked against what the entity or block entity they
 * belong to reads ({@link NbtChecker}, {@link NbtTargets}), as warnings, and their keys are completed.
 */
public final class SnbtArgument extends TextArgument {

    /** What the value is: plain SNBT, a text component or a text style. */
    public enum Role {
        NBT, COMPONENT, STYLE
    }

    private final boolean requireCompound;
    private final boolean pathMode;
    private final Role role;
    private final ComponentChecker checker;
    private final NbtChecker nbt;
    private final Function<String, List<String>> registries;

    public SnbtArgument(boolean requireCompound, boolean pathMode) {
        this(requireCompound, pathMode, Role.NBT, null);
    }

    /** @param checker what components are checked against; null or empty: not checked */
    public SnbtArgument(boolean requireCompound, boolean pathMode, Role role, ComponentChecker checker) {
        this(requireCompound, pathMode, role, checker, null);
    }

    /**
     * @param nbt what plain NBT and paths are checked against and completed from; null or empty: neither
     */
    public SnbtArgument(boolean requireCompound, boolean pathMode, Role role, ComponentChecker checker, NbtChecker nbt) {
        this(requireCompound, pathMode, role, checker, nbt, registry -> List.of());
    }

    /**
     * @param registries the entries of a registry ({@code minecraft:item}), completed where a component reads an id of one
     */
    public SnbtArgument(boolean requireCompound, boolean pathMode, Role role, ComponentChecker checker, NbtChecker nbt,
                        Function<String, List<String>> registries) {
        this.registries = registries;
        this.requireCompound = requireCompound;
        this.pathMode = pathMode;
        this.role = role;
        this.checker = checker == null || checker.isEmpty() ? null : checker;
        this.nbt = nbt == null || nbt.schemas().isEmpty() || role != Role.NBT ? null : nbt;
    }

    /** Whether this is an NBT path ({@code nbt_path}). */
    public boolean isPath() {
        return pathMode;
    }

    @Override
    public TokenKind kind() {
        return TokenKind.STRING;
    }

    @Override
    protected void read(StringReader reader) throws CommandSyntaxException {
        if (requireCompound && (!reader.canRead() || reader.peek() != '{')) {
            throw Readers.error(reader, "Expected '{'");
        }
        int start = reader.getCursor();
        Readers.readBalancedToken(reader);
        if (pathMode) {
            return;
        }
        String s = reader.getString();
        SnbtDocument document = SnbtDocument.parse(s, start, reader.getCursor());
        SnbtDocument.Problem problem = document.firstProblem();
        if (problem != null) {
            throw new TokenSpanException(problem.message(), s, problem.start(), problem.end());
        }
        ComponentChecker.Problem wrong = checks(document.root()).stream().filter(ComponentChecker.Problem::error)
                .min(Comparator.comparingInt(ComponentChecker.Problem::start)).orElse(null);
        if (wrong != null) {
            throw new TokenSpanException(wrong.message(), s, wrong.start(), wrong.end());
        }
    }

    private List<ComponentChecker.Problem> checks(SnbtNode root) {
        if (checker == null || pathMode || root == null) {
            return List.of();
        }
        return switch (role) {
            case COMPONENT -> checker.component(root);
            case STYLE -> checker.style(root);
            case NBT -> List.of();
        };
    }

    /**
     * Problems with the value at {@code [start, end)}, knowing what came before on the line: plain NBT is checked against the
     * entity or block entity it belongs to, and so are the keys of a path.
     */
    public List<ComponentChecker.Problem> warnings(String line, int start, int end, ArgumentContext context) {
        if (nbt != null) {
            NbtTargets.Target target = NbtTargets.find(context, nbt.schemas(), pathMode);
            if (target == null) {
                return List.of();
            }
            if (pathMode) {
                return NbtCompletion.checkPath(line.substring(start, end), start, target.type(), target.owner(),
                        nbt.schemas());
            }
            SnbtDocument document = SnbtDocument.parse(line, start, end);
            return document.firstProblem() != null ? List.of()
                    : nbt.check(document.root(), target.type(), target.owner());
        }
        if (checker == null || pathMode) {
            return List.of();
        }
        SnbtDocument document = SnbtDocument.parse(line, start, end);
        if (document.firstProblem() != null) {
            return List.of();
        }
        return checks(document.root()).stream().filter(problem -> !problem.error()).toList();
    }

    /**
     * The ids this argument names where the game reads an id of a registry or data pack kind ({@code DeathLootTable}),
     * in {@code line[start, end)}; empty for anything but plain NBT of a known target.
     */
    public List<NbtChecker.Found> references(String line, int start, int end, ArgumentContext context) {
        if (checker != null && !pathMode && role != Role.NBT) {
            return components(line, start, end).ids().stream()
                    .map(found -> new NbtChecker.Found(found.start(), found.end(), found.value(), found.kind())).toList();
        }
        if (nbt == null || pathMode) {
            return List.of();
        }
        NbtTargets.Target target = NbtTargets.find(context, nbt.schemas(), false);
        if (target == null) {
            return List.of();
        }
        SnbtDocument document = SnbtDocument.parse(line, start, end);
        return document.firstProblem() != null ? List.of()
                : nbt.references(document.root(), target.type(), target.owner());
    }

    /**
     * The objectives and storages a text component or style in {@code line[start, end)} names ({@code score}'s
     * {@code objective}, {@code nbt}'s {@code storage}); empty for plain NBT.
     */
    public List<SymbolUse> symbols(String line, int start, int end) {
        return checker == null || pathMode || role == Role.NBT ? List.of() : components(line, start, end).symbols();
    }

    private ComponentReferences.Result components(String line, int start, int end) {
        SnbtDocument document = SnbtDocument.parse(line, start, end);
        return document.firstProblem() != null ? ComponentReferences.Result.NONE
                : new ComponentReferences(checker.info()).find(document.root(), role == Role.STYLE);
    }

    @Override
    public void highlight(String line, int start, int end, TokenSink sink) {
        StructureLexer.lexSnbt(line, start, end, sink, pathMode);
    }

    /**
     * A compound offers its opening brace, so the inline form shows next to the literals of the same node
     * ({@code function my_pack:macro {id: 1}} next to {@code with}).
     */
    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        String typed = builder.getRemaining();
        ProjectSymbols symbols = context.getSource() instanceof ParseSource source ? source.symbols() : ProjectSymbols.EMPTY;
        NbtType own = symbols.indexed() && role == Role.NBT
                ? projectTarget(ArgumentContext.of(context, builder.getStart()), symbols) : null;
        if (own != null && (pathMode || typed.startsWith("{"))) {
            return suggest(pathMode ? NbtCompletion.path(typed, own, NbtSchemas.EMPTY)
                    : NbtCompletion.snbt(typed, own, NbtSchemas.EMPTY), builder);
        }
        if (nbt != null && (pathMode || typed.startsWith("{") || typed.startsWith("["))) {
            NbtTargets.Target target = NbtTargets.find(ArgumentContext.of(context, builder.getStart()), nbt.schemas(), pathMode);
            if (target != null) {
                NbtCompletion.Suggestions found = pathMode
                        ? NbtCompletion.path(typed, target.type(), nbt.schemas())
                        : NbtCompletion.snbt(typed, target.type(), nbt.schemas(),
                        TextCompletions.of(nbt.components(), registries, context.getSource()),
                        TextCompletions.lookup(registries, context.getSource()).ids());
                return suggest(found, builder);
            }
        }
        if (checker != null && !pathMode && role != Role.NBT) {
            return suggest(new ComponentCompletion(checker.info()).complete(typed, role == Role.STYLE,
                    TextCompletions.lookup(registries, context.getSource())), builder);
        }
        if (requireCompound && typed.isEmpty()) {
            return Readers.suggest(List.of("{"), builder);
        }
        return Suggestions.empty();
    }

    /**
     * What the project's own functions say this value holds: the parameters of a macro function called with
     * {@code function <id> {…}}, or what is written to the storage of {@code … storage <id>} (its path, the compound merged
     * into it, the value set at a path). Null when it is neither.
     */
    private NbtType projectTarget(ArgumentContext context, ProjectSymbols symbols) {
        List<ArgumentContext.Parsed> before = context.before();
        if (before.isEmpty()) {
            return null;
        }
        ArgumentContext.Parsed last = before.getLast();
        if (!pathMode && last.type() instanceof ResourceArgument resource
                && DataPackLayout.FUNCTION.equals(resource.resourceKind()) && !last.text().startsWith("#")) {
            var parameters = symbols.macroParameters(RegistryData.normalize(last.text()));
            if (parameters.isEmpty()) {
                return null;
            }
            NbtType.Compound compound = new NbtType.Compound(false, false);
            parameters.forEach(name -> compound.put(name, NbtType.ANY));
            return compound;
        }
        for (int i = before.size() - 2; i >= 0; i--) {
            if (!before.get(i).isLiteral("storage") || before.get(i + 1).type() == null) {
                continue;
            }
            NbtType.Compound storage = symbols.storageType(RegistryData.normalize(before.get(i + 1).text()));
            if (i + 1 == before.size() - 1) {
                return storage;
            }
            if (pathMode) {
                return null;
            }
            String path = null;
            for (ArgumentContext.Parsed parsed : before.subList(i + 2, before.size())) {
                if (parsed.type() instanceof SnbtArgument snbt && snbt.isPath()) {
                    path = parsed.text();
                }
            }
            if (path == null || !last.isLiteral("value")) {
                return null;
            }
            NbtType at = NbtCompletion.typeAt(path, storage, NbtSchemas.EMPTY);
            return at instanceof NbtType.Compound ? at : null;
        }
        return null;
    }

    /** Suggests {@code found} (offsets into the builder's remaining text), each with its type as the tooltip. */
    static CompletableFuture<Suggestions> suggest(NbtCompletion.Suggestions found, SuggestionsBuilder builder) {
        SuggestionsBuilder at = builder.createOffset(builder.getStart() + found.start());
        String typed = at.getRemaining().toLowerCase(Locale.ROOT);
        String bare = typed.startsWith("\"") || typed.startsWith("'") ? typed.substring(1) : typed;
        String quote = bare.length() < typed.length() ? typed.substring(0, 1) : "";
        for (NbtCompletion.Item item : found.items()) {
            String text = item.text().toLowerCase(Locale.ROOT);
            String unquoted = text.startsWith("\"") || text.startsWith("'") ? text.substring(1) : text;
            boolean matches = text.startsWith(typed) || unquoted.startsWith(bare)
                    || unquoted.startsWith("minecraft:") && unquoted.substring("minecraft:".length()).startsWith(bare);
            String insert = item.text();
            if (!quote.isEmpty()) {
                // after a typed quote the item keeps that quote and leaves the closing one to the editor
                if (insert.startsWith("{") || insert.startsWith("[")) {
                    continue;
                }
                if (insert.startsWith("\"") || insert.startsWith("'")) {
                    boolean closed = insert.length() >= 2 && insert.endsWith(insert.substring(0, 1));
                    insert = insert.substring(1, closed ? insert.length() - 1 : insert.length());
                }
                insert = quote + insert;
            }
            if (matches && !insert.equals(at.getRemaining())) {
                at.suggest(insert, new LiteralMessage(item.detail()));
            }
        }
        return at.buildFuture();
    }
}
