package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.RegistryData;

import java.lang.classfile.MethodModel;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Reading helpers shared by the analyses of the game's code: which registry a value names
 * ({@code Registries.LOOT_TABLE} is {@code minecraft:loot_table}), which names an enum serializes to, which strings a
 * stream or collection holds. Everything is best effort: unknown code gives null or nothing, never an exception.
 */
final class GameCode {

    static final String RESOURCE_KEY = "net/minecraft/resources/ResourceKey";
    private static final int MAX_DEPTH = 8;

    private final ClassIndex classes;
    /** Set while reading strings when one did not come from an enum's names (a constant, a registered string). */
    private boolean plainSeen;

    GameCode(ClassIndex classes) {
        this.classes = classes;
    }

    ClassIndex classes() {
        return classes;
    }

    /**
     * The registry {@code value} is the key of, or a registry or codec built from that key names: {@code minecraft:item}
     * for {@code Registries.ITEM} and {@code BuiltInRegistries.ITEM}; null when none.
     */
    String registryOf(Value value) {
        return registryOf(value, 0);
    }

    private String registryOf(Value value, int depth) {
        if (depth > MAX_DEPTH) {
            return null;
        }
        return switch (value) {
            case Value.Static(String owner, String name, String descriptor) ->
                    descriptor.equals("L" + RESOURCE_KEY + ";") || descriptor.endsWith("Registry;")
                            ? registryOf(classes.staticValue(owner, name), depth + 1) : null;
            case Value.Call call when call.name().equals("createRegistryKey") -> {
                String id = firstString(call, 0);
                yield id == null ? null : RegistryData.normalize(id);
            }
            case Value.Call call -> {
                for (Value arg : call.args()) {
                    String registry = registryOf(arg, depth + 1);
                    if (registry != null) {
                        yield registry;
                    }
                }
                yield null;
            }
            default -> null;
        };
    }

    /** The first string constant in a call's arguments, looking into nested calls ({@code Identifier.parse("x")}). */
    private static String firstString(Value value, int depth) {
        if (depth > 3) {
            return null;
        }
        if (value instanceof Value.Const(String s)) {
            return s;
        }
        if (value instanceof Value.Call call) {
            for (Value arg : call.args()) {
                String s = firstString(arg, depth + 1);
                if (s != null) {
                    return s;
                }
            }
        }
        return null;
    }

    /**
     * The serialized names of the constants of an enum, in declaration order: the last string its constructor gets
     * ({@code TeamColor("BLACK", 0, 0, "black", …)}), or the constant's own name when there is no other. Names written
     * in upper case are lowered, the way the game's lower-case codecs read them.
     */
    List<String> enumNames(String enumClass) {
        Set<String> names = new LinkedHashSet<>();
        int serialized = serializedNameArgument(enumClass);
        for (Value call : classes.staticInit(enumClass).calls()) {
            if (call instanceof Value.New(String owner, List<Value> args)
                    && (owner.equals(enumClass) || classes.superclass(owner).filter(enumClass::equals).isPresent())) {
                String exact = owner.equals(enumClass) && serialized >= 0 && serialized < args.size()
                        ? Value.string(args.get(serialized)) : null;
                if (exact != null) {
                    // getSerializedName() returns the field this constructor argument is stored in
                    names.add(exact);
                    continue;
                }
                List<String> strings = new ArrayList<>();
                for (Value arg : args) {
                    String s = Value.string(arg);
                    if (s != null) {
                        strings.add(s);
                    }
                }
                if (strings.isEmpty()) {
                    continue;
                }
                String name = strings.getLast();
                if (strings.size() == 1 || name.equals(name.toUpperCase(Locale.ROOT))) {
                    name = name.toLowerCase(Locale.ROOT);
                }
                names.add(name);
            }
        }
        return List.copyOf(names);
    }

    /**
     * Which argument of the enum's constructor (counted without {@code this}, so the constant's name is 0) its
     * {@code getSerializedName()} hands back, when it returns a field the constructor stores an argument in
     * ({@code HumanoidArm("LEFT", 0, 0, "left", "options.mainHand.left")}: 3); -1 when it does something else.
     */
    private int serializedNameArgument(String enumClass) {
        List<Value> returns = facts(enumClass, "getSerializedName", "()Ljava/lang/String;").returns();
        if (returns.size() != 1 || !(returns.getFirst() instanceof Value.Field(Value.Param(int self), String _, String field))
                || self != 0) {
            return -1;
        }
        int found = -1;
        for (var method : classes.methods(enumClass)) {
            if (method.methodName().stringValue().equals("<init>")
                    && classes.facts(enumClass, method).fields().get(field) instanceof Value.Param(int index) && index > 0) {
                if (found >= 0 && found != index - 1) {
                    return -1;
                }
                found = index - 1;
            }
        }
        return found;
    }

    /**
     * The strings a stream, collection or array expression holds: constants, enum constants
     * ({@code Arrays.stream(Mirror.values())}), the results of the game's own methods, and the strings a builder lambda
     * registers ({@code Util.make(new ArrayList(), list -> addSlotRange(list, "hotbar.", 0, 9))}).
     */
    Set<String> strings(Value value) {
        Set<String> found = new LinkedHashSet<>();
        strings(value, found, 0);
        return found;
    }

    /**
     * Whether every string {@code value} holds is an enum constant's name ({@code SwingAnimationType.values()}), so a
     * parser suggesting them takes nothing else; false when it holds none.
     */
    boolean onlyEnumNames(Value value) {
        plainSeen = false;
        Set<String> found = strings(value);
        return !plainSeen && !found.isEmpty();
    }

    private void strings(Value value, Set<String> found, int depth) {
        if (depth > MAX_DEPTH) {
            return;
        }
        switch (value) {
            case Value.Const(String s) -> {
                plainSeen = true;
                found.add(s);
            }
            case Value.Array(List<Value> elements) -> elements.forEach(e -> strings(e, found, depth + 1));
            case Value.New(String _, List<Value> args) -> args.forEach(a -> strings(a, found, depth + 1));
            case Value.Static(String owner, String name, String descriptor) -> {
                String element = descriptor.replaceFirst("^\\[?L", "").replace(";", "");
                if (classes.isEnum(owner) && element.equals(owner)) {
                    found.addAll(enumNames(owner));
                    return;
                }
                Set<String> inner = new LinkedHashSet<>();
                strings(classes.staticValue(owner, name), inner, depth + 1);
                if (inner.isEmpty()) {
                    inner.addAll(registered(owner));
                    plainSeen |= !inner.isEmpty();
                }
                found.addAll(inner);
            }
            case Value.Lambda lambda -> {
                if (lambda.name().equals("values") && classes.isEnum(lambda.owner())) {
                    found.addAll(enumNames(lambda.owner()));
                } else {
                    for (Value returned : facts(lambda.owner(), lambda.name(), lambda.descriptor()).returns()) {
                        strings(returned, found, depth + 1);
                    }
                }
            }
            case Value.Call call -> callStrings(call, found, depth);
            default -> {
            }
        }
    }

    private void callStrings(Value.Call call, Set<String> found, int depth) {
        if (call.name().equals("values") && call.receiver() == null && classes.isEnum(call.owner())) {
            found.addAll(enumNames(call.owner()));
            return;
        }
        Set<String> inner = new LinkedHashSet<>();
        if (call.receiver() != null) {
            strings(call.receiver(), inner, depth + 1);
        }
        boolean builder = false;
        for (Value arg : call.args()) {
            if (arg instanceof Value.Lambda lambda && call.receiver() == null) {
                // Util.make(collection, consumer): what the consumer registers
                builder = true;
                plainSeen = true;
                inner.addAll(registeredBy(lambda));
            } else if (!(arg instanceof Value.Lambda)) {
                strings(arg, inner, depth + 1);
            }
        }
        if (inner.isEmpty() && !builder && call.receiver() == null && classes.model(call.owner()).isPresent()) {
            for (Value returned : facts(call.owner(), call.name(), call.descriptor()).returns()) {
                strings(returned, inner, depth + 1);
            }
        }
        if (call.name().toLowerCase(Locale.ROOT).contains("single")) {
            // singleSlotNames(): the ranges ("container.*") are filtered out
            inner.removeIf(s -> s.contains("*"));
        }
        found.addAll(inner);
    }

    /**
     * Strings a static initializer registers with its own class: {@code registerCustom("dummy")},
     * {@code new ObjectiveCriteria("health", …)}.
     */
    Set<String> registered(String owner) {
        Set<String> found = new LinkedHashSet<>();
        for (Value call : classes.staticInit(owner).calls()) {
            switch (call) {
                case Value.Call c when c.owner().equals(owner) && c.receiver() == null && !c.name().startsWith("lambda$") ->
                        c.args().forEach(arg -> {
                            String s = Value.string(arg);
                            if (s != null) {
                                found.add(s);
                            }
                        });
                case Value.New(String created, List<Value> args) when created.equals(owner) -> args.forEach(arg -> {
                    String s = Value.string(arg);
                    if (s != null) {
                        found.add(s);
                    }
                });
                default -> {
                }
            }
        }
        return found;
    }

    /**
     * Strings a builder lambda passes to static methods: names as they are, and {@code (prefix, start, count)} ranges
     * expanded to {@code prefix0 … prefix<count-1>} plus {@code prefix*}.
     */
    private Set<String> registeredBy(Value.Lambda lambda) {
        Set<String> found = new LinkedHashSet<>();
        for (Value call : facts(lambda.owner(), lambda.name(), lambda.descriptor()).calls()) {
            if (!(call instanceof Value.Call c) || c.receiver() != null) {
                continue;
            }
            List<Value> args = c.args();
            for (int i = 0; i < args.size(); i++) {
                String s = Value.string(args.get(i));
                if (s == null) {
                    continue;
                }
                Integer count = i + 2 < args.size() ? Value.integer(args.get(i + 2)) : null;
                if (s.endsWith(".") && Value.integer(args.get(i + 1)) != null && count != null && count > 0 && count <= 1024) {
                    for (int n = 0; n < count; n++) {
                        found.add(s + n);
                    }
                    found.add(s + "*");
                } else {
                    found.add(s);
                }
            }
        }
        return found;
    }

    Interpreter.Facts facts(String owner, String name, String descriptor) {
        return classes.facts(owner, name, descriptor);
    }

    /** The facts of every method of {@code owner} called {@code name}. */
    List<Interpreter.Facts> factsNamed(String owner, String name) {
        List<Interpreter.Facts> found = new ArrayList<>();
        for (MethodModel method : classes.methods(owner)) {
            if (method.methodName().equalsString(name)) {
                found.add(classes.facts(owner, method));
            }
        }
        return found;
    }
}
