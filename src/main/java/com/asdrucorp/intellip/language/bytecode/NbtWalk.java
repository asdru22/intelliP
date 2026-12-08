package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.nbt.NbtType;

import java.lang.classfile.MethodModel;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * One walk through the code that loads (or saves) the NBT of the class {@code self}, adding every key it reads to the
 * compounds it is given. Calls on {@code this} dispatch on {@code self} (so a subclass' override is read), {@code super}
 * calls go up, and any method, constructor or lambda an input is handed to is followed, with its parameters bound to
 * what the caller passed (a helper that takes the key as a parameter reads that key; a key a constructor stores in a
 * field is read back). {@code input.child("x")} and {@code childrenList("x")} open nested compounds. Each key is typed
 * by the getter ({@code getIntOr} is an int) or by the codec passed to {@code read} ({@link CodecToNbt}).
 */
final class NbtWalk {

    private static final int MAX_DEPTH = 40;

    /** What a parameter or value of a method being walked stands for. */
    sealed interface Bound {
    }

    /** The entity or block entity being read. */
    enum This implements Bound {
        INSTANCE
    }

    /** An input: reading from it adds keys to {@code compound}. */
    record Scope(NbtType.Compound compound) implements Bound {
    }

    /** A string the caller passed (a key handed to a helper). */
    private record Str(String value) implements Bound {
    }

    /**
     * An object built in the code being read, with what its constructor got: its fields can then be read back
     * ({@code new ConversionTracker(this, …, "InWaterTime", …)} keeps the key it later reads in a field).
     */
    private record Obj(String className, List<Bound> args) implements Bound {
    }

    /** A method with code, and the class that declares it. */
    record Found(String owner, MethodModel method) {
    }

    private final ClassIndex classes;
    private final CodecToNbt codecs;
    private final String self;
    /** Whether this walk reads what the game saves (an output) rather than what it loads. */
    private final boolean writing;
    /** The compound an output created during a save walk writes to ({@code TagValueOutput.createWithContext}). */
    private final NbtType.Compound outputRoot;
    private final Deque<String> stack = new ArrayDeque<>();

    private NbtWalk(ClassIndex classes, CodecToNbt codecs, String self, boolean writing, NbtType.Compound outputRoot) {
        this.classes = classes;
        this.codecs = codecs;
        this.self = self;
        this.writing = writing;
        this.outputRoot = outputRoot;
    }

    /** A walk of what {@code self} loads. */
    static NbtWalk loading(ClassIndex classes, CodecToNbt codecs, String self) {
        return new NbtWalk(classes, codecs, self, false, null);
    }

    /** A walk of what {@code self} saves; outputs created on the way write to {@code root}. */
    static NbtWalk saving(ClassIndex classes, CodecToNbt codecs, String self, NbtType.Compound root) {
        return new NbtWalk(classes, codecs, self, true, root);
    }

    /** The method {@code name} with {@code descriptor} that {@code className} runs: its own, a superclass' or a default. */
    static Found lookup(ClassIndex classes, String className, String name, String descriptor) {
        Deque<String> queue = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        queue.add(className);
        boolean abstractFound = false;
        while (!queue.isEmpty()) {
            String current = queue.poll();
            if (!seen.add(current)) {
                continue;
            }
            for (MethodModel method : classes.methods(current)) {
                if (method.methodName().equalsString(name) && method.methodType().equalsString(descriptor)) {
                    if (method.code().isPresent()) {
                        return new Found(current, method);
                    }
                    abstractFound = true;
                }
            }
            if (!abstractFound) {
                classes.superclass(current).ifPresent(queue::add);
            }
            queue.addAll(classes.interfaces(current));
        }
        return null;
    }

    private Found lookup(String className, String name, String descriptor) {
        return lookup(classes, className, name, descriptor);
    }

    /** Walks {@code owner.method} with its parameters bound to {@code params} (the receiver first, if any). */
    void method(String owner, MethodModel method, List<Bound> params, int depth) {
        String key = owner + "." + method.methodName().stringValue() + method.methodType().stringValue()
                + signature(params);
        if (depth > MAX_DEPTH || stack.contains(key)) {
            return;
        }
        stack.push(key);
        try {
            body(classes.facts(owner, method), params, depth);
        } finally {
            stack.pop();
        }
    }

    private void body(Interpreter.Facts facts, List<Bound> params, int depth) {
        Set<Value> lambdas = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Value value : facts.calls()) {
            switch (value) {
                case Value.Call call -> call(call, facts.isSpecial(call), params, lambdas, depth);
                case Value.New created -> created(created, params, lambdas, depth);
                default -> {
                }
            }
        }
    }

    private void call(Value.Call call, boolean special, List<Bound> params, Set<Value> lambdas, int depth) {
        Bound receiver = call.receiver() == null ? null : resolve(call.receiver(), params);
        if (receiver instanceof Scope(NbtType.Compound compound) && isInput(call.owner())) {
            read(compound, call, params);
            return;
        }
        if (receiver instanceof Scope scope && isLibrary(call.owner())) {
            // iterator(), forEach(c -> …), ifPresent(c -> …), stream().map(c -> …): lambdas get the input
            for (Value arg : call.args()) {
                if (arg instanceof Value.Lambda lambda && lambdas.add(lambda)) {
                    lambda(lambda, scope, params, depth);
                }
            }
            return;
        }
        List<Bound> args = new ArrayList<>();
        for (Value arg : call.args()) {
            args.add(resolve(arg, params));
            if (arg instanceof Value.Lambda lambda && !lambdas.contains(lambda) && captures(lambda, params)) {
                lambdas.add(lambda);
                lambda(lambda, null, params, depth);
            }
        }
        if (args.stream().noneMatch(Scope.class::isInstance) || isLibrary(call.owner())) {
            return;
        }
        String name = call.name();
        if (receiver != This.INSTANCE && call.receiver() != null
                && (name.startsWith("load") || name.startsWith("save"))) {
            NbtType.Dispatch dispatch = classes.extendsClass(call.owner(), GameNbt.ENTITY) ? NbtType.Dispatch.ENTITY
                    : classes.extendsClass(call.owner(), GameNbt.BLOCK_ENTITY) ? NbtType.Dispatch.BLOCK_ENTITY : null;
            if (dispatch != null) {
                // another entity's own data: a compound keyed by its id (Passengers)
                scopes(args).forEach(compound -> compound.dispatch(dispatch));
                return;
            }
        }
        Found target = receiver == This.INSTANCE && !special ? lookup(self, name, call.descriptor())
                : receiver instanceof Obj(String className, List<Bound> _) && !special
                ? lookup(className, name, call.descriptor())
                : lookup(call.owner(), name, call.descriptor());
        if (target == null) {
            scopes(args).forEach(this::incomplete);
            return;
        }
        List<Bound> callee = new ArrayList<>();
        if (call.receiver() != null) {
            callee.add(receiver);
        }
        callee.addAll(args);
        method(target.owner(), target.method(), callee, depth + 1);
    }

    private void created(Value.New created, List<Bound> params, Set<Value> lambdas, int depth) {
        List<Bound> args = new ArrayList<>();
        for (Value arg : created.args()) {
            args.add(resolve(arg, params));
            if (arg instanceof Value.Lambda lambda && !lambdas.contains(lambda) && captures(lambda, params)) {
                lambdas.add(lambda);
                lambda(lambda, null, params, depth);
            }
        }
        if (args.stream().noneMatch(Scope.class::isInstance) || isLibrary(created.owner())) {
            return;
        }
        boolean any = false;
        for (MethodModel method : classes.methods(created.owner())) {
            if (method.methodName().equalsString("<init>")
                    && method.methodTypeSymbol().parameterCount() == args.size() && method.code().isPresent()) {
                List<Bound> callee = new ArrayList<>();
                callee.add(null);
                callee.addAll(args);
                method(created.owner(), method, callee, depth + 1);
                any = true;
            }
        }
        if (!any) {
            scopes(args).forEach(this::incomplete);
        }
    }

    /** Walks a lambda's body: its captured values, then {@code functional} (the element it is handed) if known. */
    private void lambda(Value.Lambda lambda, Scope functional, List<Bound> params, int depth) {
        List<Bound> bound = new ArrayList<>();
        for (Value captured : lambda.captured()) {
            bound.add(resolve(captured, params));
        }
        if (functional != null) {
            bound.add(functional);
        }
        boolean onThis = !bound.isEmpty() && bound.getFirst() == This.INSTANCE && !lambda.name().startsWith("lambda$")
                && !lambda.name().equals("<init>");
        Found target = onThis ? lookup(self, lambda.name(), lambda.descriptor())
                : lookup(lambda.owner(), lambda.name(), lambda.descriptor());
        if (target == null) {
            scopes(bound).forEach(this::incomplete);
            return;
        }
        method(target.owner(), target.method(), bound, depth + 1);
    }

    private boolean captures(Value.Lambda lambda, List<Bound> params) {
        for (Value captured : lambda.captured()) {
            if (resolve(captured, params) instanceof Scope) {
                return true;
            }
        }
        return false;
    }

    /** The parameters of a call as a key: compounds by identity (their keys grow while they are read). */
    private static String signature(List<Bound> params) {
        StringBuilder key = new StringBuilder("(");
        for (Bound bound : params) {
            key.append(switch (bound) {
                case Scope(NbtType.Compound compound) -> "@" + System.identityHashCode(compound);
                case Str(String s) -> "'" + s + "'";
                case This _ -> "this";
                case Obj(String className, List<Bound> args) -> className + signature(args);
                case null -> "?";
            }).append(',');
        }
        return key.append(')').toString();
    }

    private static List<NbtType.Compound> scopes(List<Bound> bounds) {
        List<NbtType.Compound> found = new ArrayList<>();
        for (Bound bound : bounds) {
            if (bound instanceof Scope(NbtType.Compound compound)) {
                found.add(compound);
            }
        }
        return found;
    }

    private static boolean isInput(String owner) {
        return owner.equals(GameNbt.VALUE_INPUT) || owner.equals(GameNbt.VALUE_OUTPUT)
                || owner.endsWith("/TagValueInput") || owner.endsWith("/TagValueOutput");
    }

    /** JDK classes and the input's own list types: handing an input to them reads nothing. */
    private static boolean isLibrary(String owner) {
        return owner.startsWith("java/") || owner.startsWith(GameNbt.VALUE_INPUT + "$")
                || owner.startsWith(GameNbt.VALUE_OUTPUT + "$")
                || owner.startsWith("com/google/")
                || owner.startsWith("it/unimi/");
    }

    /** Some key of {@code compound} could not be read in this walk (loading or saving). */
    private void incomplete(NbtType.Compound compound) {
        if (writing) {
            compound.writeIncomplete();
        } else {
            compound.incomplete();
        }
    }

    /** A call on an input: a getter adds its key with the getter's type, {@code read} with the codec's. */
    private void read(NbtType.Compound compound, Value.Call call, List<Bound> params) {
        String name = call.name();
        List<Value> args = call.args();
        String key = args.isEmpty() ? null : key(args.getFirst(), params);
        NbtType.Kind kind = switch (name) {
            case "getBooleanOr", "putBoolean" -> NbtType.Kind.BOOLEAN;
            case "getByteOr", "putByte" -> NbtType.Kind.BYTE;
            case "getShortOr", "putShort" -> NbtType.Kind.SHORT;
            case "getInt", "getIntOr", "putInt" -> NbtType.Kind.INT;
            case "getLong", "getLongOr", "putLong" -> NbtType.Kind.LONG;
            case "getFloatOr", "putFloat" -> NbtType.Kind.FLOAT;
            case "getDoubleOr", "putDouble" -> NbtType.Kind.DOUBLE;
            case "getString", "getStringOr", "putString" -> NbtType.Kind.STRING;
            case "getIntArray", "putIntArray" -> NbtType.Kind.INT_ARRAY;
            default -> null;
        };
        if (kind != null) {
            put(compound, key, new NbtType.Scalar(kind, true));
            return;
        }
        switch (name) {
            case "read", "store", "storeNullable" -> {
                // read(key, codec), store(key, codec, value); read(mapCodec), store(mapCodec, value)
                boolean keyed = name.equals("read") ? args.size() == 2 : args.size() == 3;
                if (keyed) {
                    put(compound, key, codecs.nbt(args.get(1)));
                } else if (!args.isEmpty() && Value.string(args.getFirst()) == null
                        && codecs.codec(args.getFirst()) instanceof CodecType.Record record) {
                    record.fields().forEach((field, type) -> put(compound, field, codecs.convert(type)));
                } else {
                    incomplete(compound);
                }
            }
            case "list", "listOrEmpty" -> put(compound, key, args.size() == 2
                    ? new NbtType.ListOf(codecs.nbt(args.get(1)), true) : NbtType.ANY);
            case "child", "childOrEmpty", "childrenList", "childrenListOrEmpty" -> resolve(call, params);
            case "lookup", "discard", "isEmpty", "buildResult" -> {
            }
            default -> {
                if (key != null) {
                    put(compound, key, NbtType.ANY);
                }
            }
        }
    }

    private void put(NbtType.Compound compound, String key, NbtType type) {
        if (key == null) {
            incomplete(compound);
        } else if (writing) {
            compound.putWritten(key, type);
        } else {
            compound.put(key, type);
        }
    }

    /** The key a value names: a constant, or a string the caller handed in. */
    private String key(Value value, List<Bound> params) {
        return resolve(value, params) instanceof Str(String s) ? s : null;
    }

    /**
     * What {@code value} stands for in the method being walked: an input (a parameter, a child compound, an element of
     * a child list, or what an iterator or optional over one gives), {@code this}, a string, or null.
     */
    private Bound resolve(Value value, List<Bound> params) {
        return resolve(value, params, 0);
    }

    private Bound resolve(Value value, List<Bound> params, int depth) {
        if (depth > 12) {
            return null;
        }
        switch (value) {
            case Value.Param(int index) -> {
                return index < params.size() ? params.get(index) : null;
            }
            case Value.Const(String s) -> {
                return new Str(s);
            }
            case Value.Static(String owner, String name, String descriptor) when descriptor.equals("Ljava/lang/String;") -> {
                String s = Value.string(classes.staticValue(owner, name));
                return s == null ? null : new Str(s);
            }
            case Value.New created -> {
                List<Bound> args = new ArrayList<>();
                for (Value arg : created.args()) {
                    args.add(resolve(arg, params, depth + 1));
                }
                return new Obj(created.owner(), args);
            }
            case Value.Field(Value receiver, String owner, String name) -> {
                return field(resolve(receiver, params, depth + 1), owner, name, depth);
            }
            case Value.Call call when writing && call.receiver() == null && isInput(call.owner())
                    && call.name().startsWith("create") -> {
                // TagValueOutput.createWithContext(…): the output the saved data goes to
                return outputRoot == null ? null : new Scope(outputRoot);
            }
            case Value.Call call when isInput(call.owner()) && call.receiver() != null -> {
                if (!(resolve(call.receiver(), params, depth + 1) instanceof Scope(NbtType.Compound parent))) {
                    return null;
                }
                String key = call.args().isEmpty() ? null : key(call.args().getFirst(), params);
                boolean list = call.name().startsWith("childrenList");
                if (!list && !call.name().startsWith("child")) {
                    return null;
                }
                if (key == null) {
                    incomplete(parent);
                    return null;
                }
                return new Scope(child(parent, key, list));
            }
            case Value.Call call when call.receiver() != null && isLibrary(call.owner()) -> {
                Bound receiver = resolve(call.receiver(), params, depth + 1);
                return receiver instanceof Scope ? receiver : null;
            }
            case Value.Call call when call.receiver() == null && call.owner().equals("java/util/Objects")
                    && !call.args().isEmpty() -> {
                Bound first = resolve(call.args().getFirst(), params, depth + 1);
                return first instanceof Scope ? first : null;
            }
            default -> {
                return null;
            }
        }
    }

    /**
     * What the field {@code owner.name} of {@code receiver} holds: the value a constructor of its class stores there,
     * read with the constructor's arguments when the object was built in the code being read.
     */
    private Bound field(Bound receiver, String owner, String name, int depth) {
        List<Bound> args = receiver instanceof Obj(String _, List<Bound> known) ? known : null;
        if (receiver != This.INSTANCE && args == null) {
            return null;
        }
        String className = owner;
        for (int up = 0; className != null && up < 16; up++) {
            for (MethodModel method : classes.methods(className)) {
                if (!method.methodName().equalsString("<init>")) {
                    continue;
                }
                Value stored = classes.facts(className, method).fields().get(name);
                if (stored == null) {
                    continue;
                }
                List<Bound> params = new ArrayList<>();
                params.add(receiver);
                boolean matches = args != null && method.methodTypeSymbol().parameterCount() == args.size();
                if (matches) {
                    params.addAll(args);
                }
                Bound found = resolve(stored, params, depth + 1);
                if (found != null) {
                    return found;
                }
            }
            className = classes.superclass(className).orElse(null);
        }
        return null;
    }

    /** The compound under {@code key} (or the element compound of the list under it), created on first use. */
    private NbtType.Compound child(NbtType.Compound parent, String key, boolean list) {
        NbtType existing = parent.field(key);
        if (list && existing instanceof NbtType.ListOf(NbtType.Compound element, boolean _)) {
            return element;
        }
        if (!list && existing instanceof NbtType.Compound compound) {
            return compound;
        }
        NbtType.Compound created = new NbtType.Compound(true, true);
        NbtType type = list ? new NbtType.ListOf(created, true) : created;
        if (existing == null && writing) {
            parent.putWritten(key, type);
            return created;
        }
        if (existing == null || existing instanceof NbtType.Any) {
            parent.fields().put(key, type);
            return created;
        }
        // read both ways: keep the first, the second reads nothing we can check
        incomplete(created);
        return created;
    }
}
