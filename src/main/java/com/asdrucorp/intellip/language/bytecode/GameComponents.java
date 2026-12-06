package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.component.ComponentInfo;
import com.asdrucorp.intellip.language.json.CodecType;

import java.lang.classfile.MethodModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reads, from the game's code, what a text component can hold. {@code ComponentSerialization} registers the kinds of
 * content ({@code put("text", PlainTextContents.MAP_CODEC)}), names the key a component states its type with, adds the
 * fields every component has ({@code extra}) and mixes in the style's codec ({@code Style.Serializer.MAP_CODEC}); the
 * style's {@code click_event} / {@code hover_event} dispatch on an action enum whose constants carry the codec of each
 * action. This follows those calls with {@link GameCodecs}, so the fields and which of them are required come from the
 * game. Components are read by their fields in game: the content type is whichever codec fits.
 *
 * <p>Returns {@link ComponentInfo#EMPTY} (components are then not checked) when the jar cannot be read or any kind of
 * content is not a plain record of fields: a partial description would give false errors.
 */
public final class GameComponents {

    private static final String SERIALIZATION = GameCodecs.COMPONENT_SERIALIZATION;

    private static final String DATA_COMPONENTS = "net/minecraft/core/component/DataComponents";

    private GameComponents() {
    }

    public static ComponentInfo read(ClassIndex classes) {
        if (classes.isEmpty() || classes.model(SERIALIZATION).isEmpty()) {
            return ComponentInfo.EMPTY;
        }
        try {
            ComponentInfo info = readInfo(classes);
            return info == null ? ComponentInfo.EMPTY : info.withItems(itemComponents(classes));
        } catch (RuntimeException | StackOverflowError e) {
            return ComponentInfo.EMPTY;
        }
    }

    /**
     * What each item data component reads: {@code DataComponents} registers them as
     * {@code register("custom_name", builder -> builder.persistent(ComponentSerialization.CODEC))}. A component with no
     * {@code persistent} codec (not stored) or one that cannot be described is left out.
     */
    public static Map<String, CodecType> itemComponents(ClassIndex classes) {
        Map<String, CodecType> found = new LinkedHashMap<>();
        if (classes.model(DATA_COMPONENTS).isEmpty()) {
            return found;
        }
        for (Value value : classes.staticInit(DATA_COMPONENTS).calls()) {
            if (!(value instanceof Value.Call call) || !call.name().equals("register") || call.args().size() != 2
                    || Value.string(call.args().getFirst()) == null
                    || !(call.args().get(1) instanceof Value.Lambda lambda)) {
                continue;
            }
            for (Value inner : classes.facts(lambda.owner(), lambda.name(), lambda.descriptor()).calls()) {
                if (inner instanceof Value.Call persistent && persistent.name().equals("persistent")
                        && persistent.args().size() == 1) {
                    CodecType type = GameCodecs.describeValue(classes, persistent.args().getFirst());
                    if (!(type instanceof CodecType.Unknown)) {
                        found.put(Value.string(call.args().getFirst()), type);
                    }
                    break;
                }
            }
        }
        return found;
    }

    private static ComponentInfo readInfo(ClassIndex classes) {
        List<Value.Call> calls = new ArrayList<>();
        for (MethodModel method : classes.methods(SERIALIZATION)) {
            for (Value value : classes.facts(SERIALIZATION, method).calls()) {
                if (value instanceof Value.Call call) {
                    calls.add(call);
                }
            }
        }
        String typeKey = "type";
        Map<String, CodecType.Record> contents = new LinkedHashMap<>();
        Value.Static styleCodec = null;
        CodecType.Record shared = new CodecType.Record("shared");
        for (Value.Call call : calls) {
            List<Value> args = call.args();
            if (call.name().equals("createLegacyComponentMatcher") && !args.isEmpty()
                    && Value.string(args.getLast()) != null) {
                typeKey = Value.string(args.getLast());
            } else if (call.name().equals("put") && args.size() == 2 && Value.string(args.getFirst()) != null
                    && args.get(1) instanceof Value.Static codec && isMapCodec(codec)) {
                CodecType type = GameCodecs.describeField(classes, codec.owner(), codec.name());
                if (!(type instanceof CodecType.Record record)) {
                    return null;
                }
                contents.put(Value.string(args.getFirst()), record);
            } else if (call.name().equals("forGetter") && call.receiver() instanceof Value.Static codec
                    && isMapCodec(codec) && styleCodec == null) {
                styleCodec = codec;
            } else if (isFieldOf(call.name()) && !args.isEmpty() && Value.string(args.getFirst()) != null) {
                String field = Value.string(args.getFirst());
                shared.fields().put(field, containsCall(call.receiver(), "listOf", 0)
                        ? new CodecType.ListOf(CodecType.TEXT) : CodecType.TEXT);
                if (!call.name().equals("fieldOf")) {
                    shared.optional().add(field);
                }
            }
        }
        if (contents.isEmpty() || styleCodec == null) {
            return null;
        }
        if (!(GameCodecs.describeField(classes, styleCodec.owner(), styleCodec.name()) instanceof CodecType.Record style)) {
            return null;
        }
        return new ComponentInfo(typeKey, contents, shared, style, tagged(classes, styleCodec.owner(), style));
    }

    /** The style fields that are objects naming their type, with the fields of each type. */
    private static Map<String, ComponentInfo.Tagged> tagged(ClassIndex classes, String styleOwner,
                                                            CodecType.Record style) {
        Map<String, Value> sources = new LinkedHashMap<>();
        for (MethodModel method : classes.methods(styleOwner)) {
            for (Value value : classes.facts(styleOwner, method).calls()) {
                if (value instanceof Value.Call call && isFieldOf(call.name()) && !call.args().isEmpty()
                        && Value.string(call.args().getFirst()) != null && call.receiver() != null) {
                    sources.putIfAbsent(Value.string(call.args().getFirst()), call.receiver());
                }
            }
        }
        Map<String, ComponentInfo.Tagged> found = new LinkedHashMap<>();
        for (String field : style.fields().keySet()) {
            Value source = sources.get(field);
            if (source instanceof Value.Static(String owner, String name, String _)) {
                Value.Call dispatch = dispatch(classes.staticValue(owner, name), 0);
                ComponentInfo.Tagged tagged = dispatch == null ? null : actions(classes, dispatch);
                if (tagged != null) {
                    found.put(field, tagged);
                }
            }
        }
        return found;
    }

    /** {@code Action.CODEC.dispatch("action", …)} somewhere in the expression of a codec. */
    private static Value.Call dispatch(Value value, int depth) {
        if (depth > 6 || !(value instanceof Value.Call call)) {
            return null;
        }
        if (call.name().startsWith("dispatch") && !call.args().isEmpty() && Value.string(call.args().getFirst()) != null) {
            return call;
        }
        return dispatch(call.receiver(), depth + 1);
    }

    /** The constants of the enum a dispatch reads its type from: {@code OPEN_URL("open_url", …, OpenUrl.CODEC)}. */
    private static ComponentInfo.Tagged actions(ClassIndex classes, Value.Call dispatch) {
        if (!(dispatch.receiver() instanceof Value.Static(String enumClass, String _, String _))
                || !classes.isEnum(enumClass)) {
            return null;
        }
        List<String> types = new ArrayList<>();
        Map<String, CodecType.Record> variants = new LinkedHashMap<>();
        for (Value value : classes.staticInit(enumClass).calls()) {
            if (!(value instanceof Value.New(String owner, List<Value> args)) || !owner.equals(enumClass)) {
                continue;
            }
            List<String> strings = args.stream().map(Value::string).filter(Objects::nonNull).toList();
            if (strings.size() < 2) {
                continue;
            }
            String type = strings.get(1);
            types.add(type);
            for (Value arg : args) {
                if (arg instanceof Value.Static codec && isMapCodec(codec)
                        && GameCodecs.describeField(classes, codec.owner(), codec.name()) instanceof CodecType.Record record) {
                    variants.put(type, record);
                    break;
                }
            }
        }
        return types.isEmpty() ? null : new ComponentInfo.Tagged(Value.string(dispatch.args().getFirst()), types, variants);
    }

    private static boolean isFieldOf(String name) {
        return name.equals("fieldOf") || name.equals("optionalFieldOf") || name.equals("lenientOptionalFieldOf");
    }

    private static boolean isMapCodec(Value.Static field) {
        return field.descriptor().endsWith("MapCodec;");
    }

    private static boolean containsCall(Value value, String name, int depth) {
        if (depth > 8 || !(value instanceof Value.Call call)) {
            return false;
        }
        if (call.name().equals(name)) {
            return true;
        }
        if (containsCall(call.receiver(), name, depth + 1)) {
            return true;
        }
        for (Value arg : call.args()) {
            if (containsCall(arg, name, depth + 1)) {
                return true;
            }
        }
        return false;
    }
}
