package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.json.CodecType;

import java.lang.classfile.MethodModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Reads the game's codecs out of its code: every {@code RecordCodecBuilder} with its fields and what each field reads
 * ({@code AdvancementRewards}: {@code experience} a number, {@code loot} loot tables, {@code recipes} recipes,
 * {@code function} a function), and the codec each data pack registry is loaded with where the code pairs them
 * ({@code new RegistryData(Registries.BIOME, Biome.DIRECT_CODEC)}). A facade that walks the classes once and hands each
 * job to its part:
 *
 * <ul>
 *   <li>{@link CodecDescriber}: what the codec an expression builds reads, following fields, helpers and record
 *       builders; DataFixerUpper's combinators, whose code is not in the jar, by name ({@link CodecCombinators}).</li>
 *   <li>{@link CodecRegistrations}: what each type of a dispatching codec reads, from the game's registrations.</li>
 *   <li>Here: which codec whole files of a data pack kind ({@link Result#roots}) or of a folder ({@link Result#folders})
 *       are read with.</li>
 * </ul>
 *
 * <p>Needs readable class names (Minecraft 26.1 and later); older jars give nothing.
 */
public final class GameCodecs {

    /**
     * @param records  every record codec of the game
     * @param roots    the codec of whole files of a data pack kind, by kind id, where the code pairs them
     * @param variants what each type of a dispatching codec reads, by type registry then type id:
     *                 {@code minecraft:context_float_provider_type} → {@code minecraft:abs} → its record, from
     *                 {@code Registry.register(registry, "abs", Absolute.MAP_CODEC)}; types kept in an id mapper instead
     *                 of a registry ({@code ItemModels.ID_MAPPER.put(…)}) are under {@code mapper:item_models}
     * @param folders  the codec files of a folder are read with, by folder name ({@code items} → {@code ClientItem.CODEC}),
     *                 where the code pairs a {@code FileToIdConverter.json("items")} with a codec
     */
    public record Result(List<CodecType.Record> records, Map<String, CodecType> roots,
                         Map<String, Map<String, CodecType>> variants, Map<String, CodecType> folders) {

        public static final Result EMPTY = new Result(List.of(), Map.of(), Map.of(), Map.of());
    }

    static final String COMPONENT_SERIALIZATION = "net/minecraft/network/chat/ComponentSerialization";
    private static final String FILE_TO_ID = "net/minecraft/resources/FileToIdConverter";

    private GameCodecs() {
    }

    public static Result read(ClassIndex classes) {
        if (classes.isEmpty()) {
            return Result.EMPTY;
        }
        CodecDescriber describer = new CodecDescriber(classes);
        CodecRegistrations registrations = new CodecRegistrations(classes, describer);
        Map<String, CodecType> roots = new LinkedHashMap<>();
        Map<String, CodecType> folders = new LinkedHashMap<>();
        for (String className : List.copyOf(classes.names())) {
            boolean builds = classes.mentions(className, "RecordCodecBuilder");
            boolean pairs = classes.mentions(className, "ResourceKey") && classes.mentions(className, "Codec");
            boolean registers = classes.mentions(className, CodecRegistrations.REGISTRY)
                    || classes.mentions(className, "IdMapper");
            boolean lists = classes.mentions(className, FILE_TO_ID);
            if (lists) {
                try {
                    folder(classes, describer, className, folders);
                } catch (RuntimeException | StackOverflowError e) {
                    // skip it
                }
            }
            if (!builds && !pairs && !registers) {
                continue;
            }
            for (MethodModel method : classes.methods(className)) {
                boolean init = method.methodName().equalsString("<clinit>");
                for (Value call : classes.facts(className, method).calls()) {
                    try {
                        if (builds && call instanceof Value.Call c && c.owner().equals(CodecDescriber.RECORD_BUILDER)
                                && !c.args().isEmpty() && c.args().getFirst() instanceof Value.Lambda lambda
                                && lambda.captured().isEmpty()) {
                            describer.record(lambda, null, 0);
                        }
                        if (pairs && init && call instanceof Value.New created) {
                            root(describer, created, roots);
                        }
                        if (registers && call instanceof Value.Call c) {
                            registrations.note(className, method, c);
                        }
                    } catch (RuntimeException | StackOverflowError e) {
                        // Odd code: skip it, never fail the whole read.
                    }
                }
            }
        }
        Map<String, Map<String, CodecType>> variants = registrations.variants();
        return new Result(describer.records(), Map.copyOf(roots), variants, Map.copyOf(folders));
    }

    /** What the codec in the static field {@code owner.name} reads. */
    public static CodecType describeField(ClassIndex classes, String owner, String name) {
        return new CodecDescriber(classes).describe(new Value.Static(owner, name, "Lcom/mojang/serialization/Codec;"));
    }

    /**
     * Describes many codecs with one reader, so a codec met twice is read once and gives the same {@link CodecType}
     * (records stay shared).
     */
    static Function<Value, CodecType> describer(ClassIndex classes) {
        return new CodecDescriber(classes)::describe;
    }

    /** What the codec that {@code value} (an expression read from the game's code) builds reads. */
    static CodecType describeValue(ClassIndex classes, Value value) {
        return new CodecDescriber(classes).describe(value);
    }

    /**
     * A class that lists the files of a folder ({@code static final FileToIdConverter LISTER = FileToIdConverter.json("items")})
     * and reads them with a codec: one it parses with ({@code ClientItem.CODEC.parse(…)}) or hands over together with
     * the lister ({@code super(EquipmentClientInfo.CODEC, ASSET_LISTER)}).
     */
    private static void folder(ClassIndex classes, CodecDescriber describer, String className,
                               Map<String, CodecType> found) {
        Map<String, String> listers = new HashMap<>();
        classes.staticInit(className).statics().forEach((field, value) -> {
            if (value instanceof Value.Call call && call.owner().equals(FILE_TO_ID) && call.name().equals("json")
                    && !call.args().isEmpty() && Value.string(call.args().getFirst()) != null) {
                listers.put(field.substring(field.lastIndexOf('.') + 1), Value.string(call.args().getFirst()));
            }
            // new FileToIdConverter("atlases", ".json"): the same lister, spelled out (SpriteSourceList)
            if (value instanceof Value.New(String owner, List<Value> args) && owner.equals(FILE_TO_ID)
                    && args.size() == 2 && Value.string(args.getFirst()) != null
                    && ".json".equals(Value.string(args.get(1)))) {
                listers.put(field.substring(field.lastIndexOf('.') + 1), Value.string(args.getFirst()));
            }
        });
        if (listers.isEmpty()) {
            return;
        }
        for (MethodModel method : classes.methods(className)) {
            for (Value value : classes.facts(className, method).calls()) {
                List<Value> args = switch (value) {
                    case Value.Call call when call.name().equals("parse") || call.name().equals("decode") -> {
                        List<Value> receiver = new ArrayList<>();
                        receiver.add(call.receiver());
                        yield receiver;
                    }
                    case Value.Call call -> call.args();
                    case Value.New created -> created.args();
                    default -> List.of();
                };
                String folder = null;
                Value codec = null;
                boolean parse = value instanceof Value.Call call && (call.name().equals("parse") || call.name().equals("decode"));
                for (Value arg : args) {
                    if (arg instanceof Value.Static(String owner, String name, String descriptor)) {
                        if (owner.equals(className) && listers.containsKey(name)) {
                            folder = listers.get(name);
                        } else if (codec == null && descriptor.endsWith("Codec;")) {
                            codec = arg;
                        }
                    }
                }
                if (parse && listers.size() == 1) {
                    folder = listers.values().iterator().next();
                }
                if (folder != null && codec != null && !found.containsKey(folder)) {
                    CodecType type = describer.describe(codec);
                    if (type instanceof CodecType.Record || type instanceof CodecType.Union
                            || type instanceof CodecType.Dispatch) {
                        found.put(folder, type);
                    }
                }
            }
        }
    }

    /** {@code new RegistryData(Registries.X, X.DIRECT_CODEC)}: a registry key next to a codec. */
    private static void root(CodecDescriber describer, Value.New created, Map<String, CodecType> roots) {
        String registry = null;
        CodecType codec = null;
        for (Value arg : created.args()) {
            if (registry == null && describer.registryKey(arg) != null) {
                registry = describer.registryKey(arg);
            } else if (codec == null && arg instanceof Value.Static(String _, String _, String descriptor)
                    && descriptor.contains("Codec;")) {
                CodecType type = describer.describe(arg);
                if (type instanceof CodecType.Record || type instanceof CodecType.Dispatch
                        || type instanceof CodecType.Union) {
                    codec = type;
                }
            }
        }
        if (registry != null && codec != null) {
            roots.putIfAbsent(registry, codec);
        }
    }
}
