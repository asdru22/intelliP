package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.Shape;
import com.asdrucorp.intellip.language.nbt.NbtType;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * What a codec the game reads NBT with ({@code input.read("Brain", Brain.Packed.CODEC)}) reads, as an {@link NbtType}.
 * Records become compounds that are never complete (codecs may take other forms); registry-keyed component maps a
 * compound of every component, other registry-keyed objects a compound of every type the game registers a codec for;
 * either of forms a {@link NbtType.OneOf}. Converted compounds are cached and shared, so cycles end at them.
 */
final class CodecToNbt {

    private static final String DATA_COMPONENT_TYPE = "minecraft:data_component_type";

    private final ClassIndex classes;
    private final Function<Value, CodecType> codecs;
    private final Map<CodecType, NbtType> converted = new IdentityHashMap<>();
    /** The codec of every item component ({@code custom_name} …), for compounds keyed by component type. */
    private Map<String, CodecType> components;
    private Map<String, Map<String, CodecType>> variants;

    CodecToNbt(ClassIndex classes) {
        this.classes = classes;
        this.codecs = GameCodecs.describer(classes);
    }

    /** What the codec {@code value} (an expression read from the game's code) builds reads. */
    CodecType codec(Value value) {
        return codecs.apply(value);
    }

    /** What the codec {@code value} builds reads, as NBT. */
    NbtType nbt(Value value) {
        return convert(codecs.apply(value));
    }

    NbtType convert(CodecType type) {
        return convert(type, 0);
    }

    /**
     * The codec of each type the game registers, by registry ({@code minecraft:data_component_predicate_type}): read
     * from the whole jar, so only once an object keyed by such a registry turns up.
     */
    private Map<String, Map<String, CodecType>> variants() {
        if (variants == null) {
            variants = GameCodecs.read(classes).variants();
        }
        return variants;
    }

    private Map<String, CodecType> components() {
        if (components == null) {
            components = GameComponents.itemComponents(classes);
        }
        return components;
    }

    /**
     * The forms of a codec that takes either: compounds merged into one (a value may mix keys of both), any form
     * dropped; one form is that form.
     */
    private NbtType union(List<CodecType> members, int depth) {
        List<NbtType> forms = new ArrayList<>();
        NbtType.Compound merged = null;
        for (CodecType member : members) {
            NbtType form = convert(member, depth + 1);
            if (form instanceof NbtType.Any) {
                continue;
            }
            if (form instanceof NbtType.Compound compound) {
                if (merged == null) {
                    merged = compound;
                    forms.add(compound);
                } else if (merged != compound) {
                    NbtType.Compound both = new NbtType.Compound(false, false);
                    both.addAll(merged);
                    both.addAll(compound);
                    forms.set(forms.indexOf(merged), both);
                    merged = both;
                }
                continue;
            }
            if (!forms.contains(form)) {
                forms.add(form);
            }
        }
        return forms.isEmpty() ? NbtType.ANY : forms.size() == 1 ? forms.getFirst() : new NbtType.OneOf(forms);
    }

    private NbtType convert(CodecType type, int depth) {
        // Cycles end at the records, keyed maps and dispatches cached below, so depth is only a safety net. Kept high:
        // a compound converted at the limit is cached with ANY fields and shared by every other place that reads it
        // (item components first reached through container → item → components → tool → rules).
        if (depth > 256) {
            return NbtType.ANY;
        }
        NbtType done = converted.get(type);
        if (done != null) {
            return done;
        }
        return switch (type) {
            case CodecType.Record record -> {
                NbtType.Compound compound = new NbtType.Compound(false, false);
                converted.put(record, compound);
                record.fields().forEach((field, value) -> compound.put(field, convert(value, depth + 1)));
                yield compound;
            }
            case CodecType.Text _ -> NbtType.TEXT;
            case CodecType.Ref(String kind, boolean _, boolean _) -> new NbtType.Ref(kind);
            case CodecType.ListOf(CodecType element) -> new NbtType.ListOf(convert(element, depth + 1), false);
            case CodecType.MapOf(CodecType value) -> new NbtType.MapOf(convert(value, depth + 1));
            case CodecType.KeyedMap(CodecType.Ref keys, CodecType _) when keys.kind().equals(DATA_COMPONENT_TYPE)
                    && !components().isEmpty() -> {
                // components by name (block entity components, item predicates): each read by its own codec
                NbtType.Compound compound = new NbtType.Compound(false, false);
                converted.put(type, compound);
                components().forEach((name, codec) -> compound.put(name, convert(codec, depth + 1)));
                yield compound;
            }
            // one codec for every key (debug_stick_state: block → property name)
            case CodecType.KeyedMap(CodecType.Ref _, CodecType values) when values != null ->
                    new NbtType.MapOf(convert(values, depth + 1));
            case CodecType.KeyedMap(CodecType.Ref keys, CodecType _)
                    when !variants().getOrDefault(keys.kind(), Map.of()).isEmpty() -> {
                // entries by type (component predicates of a lock or item predicate): each read by its type's codec
                NbtType.Compound compound = new NbtType.Compound(false, false);
                converted.put(type, compound);
                variants().get(keys.kind()).forEach((id, codec) -> compound.put(
                        id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id, convert(codec, depth + 1)));
                yield compound;
            }
            case CodecType.KeyedMap _ -> new NbtType.MapOf(NbtType.ANY);
            case CodecType.Dispatch(String key, CodecType keyType) -> {
                // an object naming its type ({id: "minecraft:stone"}, a particle's {type: …}); the rest is open
                NbtType.Compound compound = new NbtType.Compound(false, false);
                converted.put(type, compound);
                compound.put(key, convert(keyType, depth + 1));
                yield compound;
            }
            case CodecType.Union(List<CodecType> members) -> union(members, depth);
            case CodecType.Plain plain -> switch (plain.types()) {
                case Shape.NUMBER -> new NbtType.Scalar(NbtType.Kind.NUMBER, false);
                case Shape.BOOLEAN -> new NbtType.Scalar(NbtType.Kind.BOOLEAN, false);
                case Shape.STRING -> new NbtType.Scalar(NbtType.Kind.STRING, false);
                default -> NbtType.ANY;
            };
            default -> NbtType.ANY;
        };
    }
}
