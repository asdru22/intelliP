package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.bytecode.CodecDescriber.Env;
import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.NumberRange;
import com.asdrucorp.intellip.language.json.Shape;

import java.util.ArrayList;
import java.util.List;

import static com.asdrucorp.intellip.language.bytecode.CodecDescriber.resolve;

/**
 * DataFixerUpper's own methods ({@code listOf}, {@code either}, {@code unboundedMap}, {@code intRange}, {@code validate},
 * {@code xmap} …), whose code is not in the game jar, described by what they are known to do; and enum codecs
 * ({@code StringRepresentable.fromEnum(Rarity::values)}), whose names come from the enum's constants.
 */
final class CodecCombinators {

    private final CodecDescriber describer;
    private final ClassIndex classes;
    private final GameCode code;

    CodecCombinators(CodecDescriber describer, ClassIndex classes, GameCode code) {
        this.describer = describer;
        this.classes = classes;
        this.code = code;
    }

    /** A call to a DataFixerUpper method. */
    CodecType describe(Value.Call call, Env env, int depth) {
        List<Value> args = call.args();
        if (call.name().equals("recursive") && !args.isEmpty() && args.getLast() instanceof Value.Lambda lambda) {
            return describer.recursive(lambda, env, depth);
        }
        if (call.name().equals("lazyInitialized") && args.size() == 1
                && resolve(args.getFirst(), env) instanceof Value.Static holder) {
            CodecType held = describer.heldCodec(holder, depth);
            if (held != null) {
                return held;
            }
        }
        List<CodecType> codecArgs = new ArrayList<>();
        for (Value arg : args) {
            if (arg instanceof Value.Lambda lambda) {
                codecArgs.add(describer.lambdaResult(lambda, env, depth));
            } else {
                CodecType type = describer.describe(arg, env, depth + 1);
                if (!(type instanceof CodecType.Unknown)) {
                    codecArgs.add(type);
                }
            }
        }
        switch (call.name()) {
            case "list" -> {
                return codecArgs.isEmpty() ? CodecType.UNKNOWN : new CodecType.ListOf(codecArgs.getFirst());
            }
            case "unboundedMap", "simpleMap" -> {
                if (codecArgs.size() < 2) {
                    return CodecType.UNKNOWN;
                }
                if (args.size() == 2 && codecArgs.size() == 2 && codecArgs.getFirst() instanceof CodecType.Plain keys && !keys.open()
                        && !keys.values().isEmpty()) {
                    // keyed by an enum's names (EntityEquipment: EquipmentSlot → item): a record of optional fields
                    CodecType.Record record = new CodecType.Record("map " + String.join("|", keys.values()));
                    keys.values().forEach(key -> record.fields().put(key, codecArgs.get(1)));
                    record.optional().addAll(keys.values());
                    return record;
                }
                return new CodecType.MapOf(codecArgs.get(1));
            }
            case "intRange", "floatRange", "doubleRange" -> {
                // Codec.intRange(min, max): both inclusive
                Double min = args.size() == 2 ? number(resolve(args.get(0), env)) : null;
                Double max = args.size() == 2 ? number(resolve(args.get(1), env)) : null;
                return CodecType.Plain.number(new NumberRange(call.name().equals("intRange"), min, false, max, false));
            }
            case "validate" -> {
                if (call.receiver() != null && args.size() == 1) {
                    return validated(describer.describe(call.receiver(), env, depth + 1), resolve(args.getFirst(), env),
                            env);
                }
            }
            case "string", "sizeLimitedString" -> {
                // Codec.string(min, max), Codec.sizeLimitedString(max): a string of limited length (book pages)
                if (call.receiver() == null) {
                    return new CodecType.Plain(Shape.STRING, false);
                }
            }
            case "stringResolver" -> {
                // Codec.stringResolver(toString, fromString): a name the game looks up (SkullBlock.Type)
                return new CodecType.Plain(Shape.STRING, false);
            }
            case "pair", "mapPair", "unit", "empty", "of" -> {
                return CodecType.UNKNOWN;
            }
            case "comapFlatMap", "flatXmap", "flatComapMap" -> {
                CodecType parsed = call.receiver() == null ? null : parsedNames(call, env, depth);
                if (parsed != null) {
                    return parsed;
                }
            }
            default -> {
            }
        }
        if (call.receiver() != null) {
            // xmap, validate, orElse, codec(), stable() …: what the receiver reads; withAlternative adds a form
            CodecType self = describer.describe(call.receiver(), env, depth + 1);
            if (call.name().equals("withAlternative") || call.name().equals("either") || call.name().equals("xor")) {
                List<CodecType> all = new ArrayList<>(codecArgs);
                all.addFirst(self);
                return CodecType.union(all);
            }
            return self;
        }
        // either, withAlternative, xor, lazyInitialized, recursive …: any of the codecs it combines
        return CodecType.union(codecArgs);
    }

    /**
     * {@code Codec.STRING.comapFlatMap(TextColor::parseColor, …)}: a string whose parse function looks it up in a map of
     * its own class ({@code NAMED_COLORS.get(name)}) offers the names that class's static initializer registers
     * ({@code named("red", 0xFF5555)}). The parser may read other strings too ({@code #RRGGBB}), so the names are only
     * suggested. Null when the parse function reads no such map.
     */
    private CodecType parsedNames(Value.Call call, Env env, int depth) {
        if (call.args().isEmpty() || !(resolve(call.args().getFirst(), env) instanceof Value.Lambda parse)
                || !(describer.describe(call.receiver(), env, depth + 1) instanceof CodecType.Plain plain)
                || plain.types() != Shape.STRING) {
            return null;
        }
        boolean readsMap = false;
        for (Value value : code.facts(parse.owner(), parse.name(), parse.descriptor()).calls()) {
            if (value instanceof Value.Call get && get.name().equals("get")
                    && get.receiver() instanceof Value.Static(String owner, String _, String descriptor)
                    && owner.equals(parse.owner()) && descriptor.equals("Ljava/util/Map;")) {
                readsMap = true;
            }
        }
        if (!readsMap) {
            return null;
        }
        List<String> names = List.copyOf(code.registered(parse.owner()));
        return names.isEmpty() ? null : CodecType.Plain.suggesting(names);
    }

    /**
     * {@code codec.validate(check)}: a number codec whose check compares the value with bounds gets those bounds
     * ({@code ExtraCodecs.POSITIVE_INT}); anything else reads what the codec reads.
     */
    private CodecType validated(CodecType codec, Value check, Env env) {
        if (codec instanceof CodecType.Plain plain && plain.range() != null && check instanceof Value.Lambda lambda) {
            List<Value> captured = new ArrayList<>();
            for (Value value : lambda.captured()) {
                captured.add(resolve(value, env));
            }
            NumberRange range = Bounds.read(classes, lambda, captured, plain.range().integer());
            if (range != null) {
                return new CodecType.Plain(plain.types(), plain.identifier(), range, plain.values(), plain.open());
            }
        }
        return codec;
    }

    /**
     * A codec of the constants of an enum ({@code StringRepresentable.fromEnum(Rarity::values)}): a string that is one of
     * their serialized names. A codec that also maps the names ({@code fromEnumWithMapping}) reads some string. Null when
     * the call is not given an enum's {@code values}.
     */
    CodecType enumCodec(Value.Call call, Env env) {
        for (Value arg : call.args()) {
            if (resolve(arg, env) instanceof Value.Lambda lambda && lambda.name().equals("values")
                    && lambda.captured().isEmpty() && classes.isEnum(lambda.owner())) {
                List<String> names = code.enumNames(lambda.owner());
                if (names.isEmpty()) {
                    return null;
                }
                return call.args().size() == 1 ? CodecType.Plain.names(names) : new CodecType.Plain(Shape.STRING, false);
            }
        }
        if (call.name().equals("fromValues") && call.args().size() == 1
                && resolve(call.args().getFirst(), env) instanceof Value.Lambda supplier) {
            // StringRepresentable.fromValues(() -> SLOTS.toArray(…)): the names the values were built with
            List<String> names = List.copyOf(code.strings(supplier));
            if (!names.isEmpty()) {
                return CodecType.Plain.names(names);
            }
        }
        return null;
    }

    private static Double number(Value value) {
        return value instanceof Value.Const(Number n) ? n.doubleValue() : null;
    }
}
