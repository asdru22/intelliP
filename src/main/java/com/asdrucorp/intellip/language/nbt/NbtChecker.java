package com.asdrucorp.intellip.language.nbt;

import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.Typos;
import com.asdrucorp.intellip.language.component.ComponentChecker;
import com.asdrucorp.intellip.language.snbt.SnbtNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Checks a parsed SNBT value against what the game's code reads ({@link NbtType}). Everything here is a warning: the
 * game ignores a key it does not read and a value of the wrong kind (it falls back to the default), so the command
 * still runs. An unknown key is only reported where the compound was read completely, a wrong kind only where the game
 * reads exactly one kind ({@code getIntOr}, {@code child}); text components are checked like {@code tellraw}'s.
 */
public final class NbtChecker {

    private static final int MAX_DEPTH = 32;

    private final NbtSchemas schemas;
    private final ComponentChecker components;

    /** @param components checks text component values; null for none */
    public NbtChecker(NbtSchemas schemas, ComponentChecker components) {
        this.schemas = schemas;
        this.components = components == null || components.isEmpty() ? null : components;
    }

    public NbtSchemas schemas() {
        return schemas;
    }

    /** What text component values are checked against; null for none. */
    public ComponentChecker components() {
        return components;
    }

    /**
     * The problems of {@code node} read as {@code type}; {@code owner} names what is read ({@code minecraft:zombie}) in
     * messages.
     */
    public List<ComponentChecker.Problem> check(SnbtNode node, NbtType type, String owner) {
        List<ComponentChecker.Problem> problems = new ArrayList<>();
        if (node != null && type != null) {
            check(node, type, owner, problems, new ArrayList<>(), 0);
        }
        return problems;
    }

    /** A string the game reads as an id of {@code kind} (a registry or data pack kind): {@code DeathLootTable}. */
    public record Found(int start, int end, String value, String kind) {
    }

    /** The ids {@code node} names where the game reads one ({@code minecraft:loot_table}), with where they are written. */
    public List<Found> references(SnbtNode node, NbtType type, String owner) {
        List<Found> refs = new ArrayList<>();
        if (node != null && type != null) {
            check(node, type, owner, new ArrayList<>(), refs, 0);
        }
        return refs;
    }

    private void check(SnbtNode node, NbtType type, String owner, List<ComponentChecker.Problem> problems,
                       List<Found> refs, int depth) {
        if (depth > MAX_DEPTH || node == null) {
            return;
        }
        switch (type) {
            case NbtType.Compound declared -> {
                if (!(node instanceof SnbtNode.Compound compound)) {
                    if (declared.strict()) {
                        warn(problems, node, "Expected a compound, the game ignores " + describe(node));
                    }
                    return;
                }
                NbtType.Compound resolved = schemas.resolve(declared, compound);
                String name = resolved != declared && declared.dispatch() != null ? idOf(compound, owner) : owner;
                for (SnbtNode.Entry entry : compound.entries()) {
                    NbtType field = resolved.field(entry.key());
                    if (field == null) {
                        if (resolved.complete()) {
                            problems.add(new ComponentChecker.Problem(entry.keyStart(), entry.keyEnd(),
                                    unknownKey(entry.key(), name, resolved), false));
                        }
                    } else if (resolved.isWriteOnly(entry.key()) && resolved.complete()) {
                        problems.add(new ComponentChecker.Problem(entry.keyStart(), entry.keyEnd(), "'" + entry.key()
                                + "'" + (name == null ? "" : " of " + name)
                                + " is saved by the game but never read: setting it does nothing", false));
                    } else {
                        check(entry.value(), field, name, problems, refs, depth + 1);
                    }
                }
            }
            case NbtType.ListOf(NbtType element, boolean strict) -> {
                switch (node) {
                    case SnbtNode.ListNode list -> list.elements().forEach(e -> check(e, element, owner, problems, refs, depth + 1));
                    case SnbtNode.ArrayNode _ -> {
                    }
                    default -> {
                        if (strict) {
                            warn(problems, node, "Expected a list, the game ignores " + describe(node));
                        }
                    }
                }
            }
            case NbtType.MapOf(NbtType value) -> {
                if (node instanceof SnbtNode.Compound compound) {
                    compound.entries().forEach(entry -> check(entry.value(), value, owner, problems, refs, depth + 1));
                }
            }
            case NbtType.Scalar(NbtType.Kind kind, boolean strict) -> {
                if (strict && !fits(node, kind)) {
                    warn(problems, node, "Expected " + article(kind.label()) + ", the game ignores " + describe(node));
                }
            }
            case NbtType.Text _ -> {
                if (components != null) {
                    for (ComponentChecker.Problem problem : components.component(node)) {
                        problems.add(new ComponentChecker.Problem(problem.start(), problem.end(), problem.message(), false));
                    }
                }
            }
            case NbtType.Ref(String registry) -> {
                if (node instanceof SnbtNode.Text(int start, int end, String value, boolean quoted) && quoted && !value.isBlank()) {
                    refs.add(new Found(start, end, value, registry));
                }
            }
            case NbtType.Any _ -> {
            }
            case NbtType.OneOf(List<NbtType> forms) -> {
                NbtType form = formFor(node, forms);
                if (form != null) {
                    check(node, form, owner, problems, refs, depth + 1);
                }
            }
        }
    }

    /** The form of a {@link NbtType.OneOf} a value is written as; null when none fits (nothing is checked then). */
    private static NbtType formFor(SnbtNode node, List<NbtType> forms) {
        for (NbtType form : forms) {
            boolean fits = switch (form) {
                case NbtType.Compound _, NbtType.MapOf _ -> node instanceof SnbtNode.Compound;
                case NbtType.ListOf _ -> node instanceof SnbtNode.ListNode || node instanceof SnbtNode.ArrayNode;
                case NbtType.Ref _ -> node instanceof SnbtNode.Text;
                case NbtType.Scalar(NbtType.Kind kind, boolean _) -> fits(node, kind);
                default -> false;
            };
            if (fits) {
                return form;
            }
        }
        for (NbtType form : forms) {
            if (form instanceof NbtType.Text) {
                return form;
            }
        }
        return null;
    }

    /** "Unknown key 'NoAi' of minecraft:zombie, did you mean 'NoAI'?" */
    static String unknownKey(String key, String owner, NbtType.Compound compound) {
        StringBuilder message = new StringBuilder("Unknown key '").append(key).append('\'');
        if (owner != null) {
            message.append(" of ").append(owner);
        }
        Typos.closest(key, List.copyOf(compound.fields().keySet()))
                .ifPresent(best -> message.append(", did you mean '").append(best).append("'?"));
        return message.toString();
    }

    private static String idOf(SnbtNode.Compound compound, String fallback) {
        SnbtNode.Entry id = compound.entry("id");
        return id != null && id.value() instanceof SnbtNode.Text text
                ? RegistryData.normalize(text.value()) : fallback;
    }

    private static boolean fits(SnbtNode node, NbtType.Kind kind) {
        if (kind.numeric()) {
            return node instanceof SnbtNode.Number || node instanceof SnbtNode.Bool
                    || node instanceof SnbtNode.Call call && call.name().equals("bool");
        }
        if (kind == NbtType.Kind.STRING) {
            return node instanceof SnbtNode.Text;
        }
        // typed arrays: [I; …], uuid(…); a plain list is converted by some readers, so it is accepted too
        return node instanceof SnbtNode.ArrayNode || node instanceof SnbtNode.ListNode
                || node instanceof SnbtNode.Call call && call.name().equals("uuid");
    }

    private static String describe(SnbtNode node) {
        return switch (node) {
            case SnbtNode.Compound _ -> "a compound";
            case SnbtNode.ListNode _ -> "a list";
            case SnbtNode.ArrayNode _ -> "an array";
            case SnbtNode.Text _ -> "a string";
            case SnbtNode.Number _ -> "a number";
            case SnbtNode.Bool _ -> "a boolean";
            case SnbtNode.Call call -> call.name() + "(…)";
        };
    }

    private static String article(String noun) {
        return ("aeiou".indexOf(noun.charAt(0)) >= 0 ? "an " : "a ") + noun;
    }

    private static void warn(List<ComponentChecker.Problem> problems, SnbtNode node, String message) {
        problems.add(new ComponentChecker.Problem(node.start(), node.end(), message, false));
    }
}
