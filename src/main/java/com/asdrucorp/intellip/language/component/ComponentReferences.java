package com.asdrucorp.intellip.language.component;

import com.asdrucorp.intellip.language.RegistryData;
import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.Shape;
import com.asdrucorp.intellip.language.snbt.SnbtNode;
import com.asdrucorp.intellip.language.symbol.SymbolKey;
import com.asdrucorp.intellip.language.symbol.SymbolKind;
import com.asdrucorp.intellip.language.symbol.SymbolUse;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What a text component or style written in SNBT names, following the game's codec ({@link ComponentInfo}): ids of a
 * registry or data pack kind ({@code show_dialog}'s {@code dialog}, {@code show_item}'s {@code id}), the command a click
 * runs or suggests ({@link #COMMAND}, for the caller to parse), and the project's objectives ({@code score}'s
 * {@code objective}) and storages ({@code nbt} content's {@code storage}). Translation keys and fonts are found lexically
 * elsewhere, as they are in any SNBT.
 */
public final class ComponentReferences {

    /** An id the component names: {@code [start, end)} of the text, its quotes included. */
    public record Found(int start, int end, String value, String kind) {
    }

    /** What a component names. */
    public record Result(List<Found> ids, List<SymbolUse> symbols) {

        public static final Result NONE = new Result(List.of(), List.of());
    }

    /**
     * The kind of a {@link Found} that is a command a click runs or suggests ({@code value} the command as written): the
     * caller parses it with the grammar and links what it names.
     */
    public static final String COMMAND = "command";

    /** The field of a {@code translatable} content naming a translation key ({@code item.demo.wand}). */
    public static final String TRANSLATE = "translate";

    private static final int MAX_DEPTH = 32;

    private final ComponentInfo info;

    /**
     * What a plain string field of a text component names in the project, by the field's name: {@code score}'s
     * {@code objective} an objective, the {@code nbt} content's {@code storage} a storage; null for anything else. The
     * codecs only say these are strings, so this is the one place their meaning is written down.
     */
    public static SymbolKind namedSymbol(String key) {
        return switch (key) {
            case "objective" -> SymbolKind.OBJECTIVE;
            case "storage" -> SymbolKind.STORAGE;
            default -> null;
        };
    }

    /**
     * Whether {@code text} may hold a string field that names something ({@link #namedSymbol}) or a {@link #COMMAND}: a
     * quick test before reading a whole file.
     */
    public static boolean mayName(String text) {
        return text.contains("objective") || text.contains("storage") || text.contains(COMMAND);
    }

    /** The mention a string field {@code key} with {@code value} at {@code [start, end)} makes; null if it names nothing. */
    public static SymbolUse symbolUse(String key, String value, int start, int end) {
        SymbolKind kind = namedSymbol(key);
        if (kind == null || value.isBlank()) {
            return null;
        }
        String name = kind == SymbolKind.STORAGE ? RegistryData.normalize(value) : value;
        return new SymbolUse(SymbolKey.of(kind, name), start, end, false);
    }

    public ComponentReferences(ComponentInfo info) {
        this.info = info;
    }

    /**
     * What {@code root}, a component ({@code style} false) or a style, names.
     */
    public Result find(SnbtNode root, boolean style) {
        if (info.isEmpty() || root == null) {
            return Result.NONE;
        }
        List<Found> ids = new ArrayList<>();
        List<SymbolUse> symbols = new ArrayList<>();
        Walk walk = new Walk(ids, symbols);
        if (style) {
            walk.value(root, info.style(), null, 0);
        } else {
            walk.component(root, 0);
        }
        return new Result(List.copyOf(ids), List.copyOf(symbols));
    }

    private final class Walk {
        private final List<Found> ids;
        private final List<SymbolUse> symbols;

        Walk(List<Found> ids, List<SymbolUse> symbols) {
            this.ids = ids;
            this.symbols = symbols;
        }

        void component(SnbtNode node, int depth) {
            if (depth > MAX_DEPTH) {
                return;
            }
            switch (node) {
                case SnbtNode.ListNode list -> list.elements().forEach(element -> component(element, depth + 1));
                case SnbtNode.Compound compound -> {
                    Set<String> present = new LinkedHashSet<>();
                    compound.entries().forEach(entry -> present.add(entry.key()));
                    SnbtNode.Entry type = compound.entry(info.typeKey());
                    String content = info.contentName(present,
                            type != null && type.value() instanceof SnbtNode.Text name ? name.value() : null);
                    for (SnbtNode.Entry entry : compound.entries()) {
                        CodecType field = info.field(content, entry.key());
                        if (field != null && entry.value() != null) {
                            value(entry.value(), field, entry.key(), depth + 1);
                        }
                    }
                }
                default -> {
                }
            }
        }

        void value(SnbtNode node, CodecType type, String key, int depth) {
            if (depth > MAX_DEPTH || node == null) {
                return;
            }
            switch (type) {
                case CodecType.Text _ -> component(node, depth);
                case CodecType.ListOf(CodecType element) -> {
                    if (node instanceof SnbtNode.ListNode list) {
                        list.elements().forEach(item -> value(item, element, key, depth + 1));
                    }
                }
                case CodecType.Record record -> {
                    if (node instanceof SnbtNode.Compound compound) {
                        fields(compound, record, depth);
                    }
                }
                case CodecType.Dispatch _ -> {
                    ComponentInfo.Tagged tagged = key == null ? null : info.tagged().get(key);
                    if (tagged != null && node instanceof SnbtNode.Compound compound
                            && compound.entry(tagged.key()) != null
                            && compound.entry(tagged.key()).value() instanceof SnbtNode.Text action) {
                        CodecType.Record variant = tagged.variants().get(action.value());
                        if (variant != null) {
                            fields(compound, variant, depth);
                        }
                    }
                }
                case CodecType.Union(List<CodecType> members) -> {
                    for (CodecType member : members) {
                        if (fits(node, member)) {
                            value(node, member, key, depth);
                            break;
                        }
                    }
                }
                case CodecType.Ref(String kind, boolean tags, boolean tagIds) -> {
                    if (node instanceof SnbtNode.Text id && !id.value().isBlank()
                            && (tags || !id.value().startsWith("#"))) {
                        // a tag written without '#' (TagKey.codec) links like "#tag"
                        String value = tagIds && !id.value().startsWith("#") ? "#" + id.value() : id.value();
                        ids.add(new Found(id.start(), id.end(), value, kind));
                    }
                }
                case CodecType.Plain plain when (plain.types() & Shape.STRING) != 0 && key != null
                        && node instanceof SnbtNode.Text value -> plain(value, key);
                default -> {
                }
            }
        }

        private void fields(SnbtNode.Compound compound, CodecType.Record record, int depth) {
            for (SnbtNode.Entry entry : compound.entries()) {
                CodecType field = record.fields().get(entry.key());
                if (field != null) {
                    value(entry.value(), field, entry.key(), depth + 1);
                }
            }
        }

        /** A plain string that names something by the name of its field. */
        private void plain(SnbtNode.Text value, String key) {
            if (value.value().isBlank()) {
                return;
            }
            int start = value.quoted() ? value.start() + 1 : value.start();
            int end = value.quoted() ? value.end() - 1 : value.end();
            boolean exact = end - start == value.value().length();
            SymbolUse use = exact ? symbolUse(key, value.value(), start, end) : null;
            if (use != null) {
                symbols.add(use);
            } else if (exact && COMMAND.equals(key)) {
                ids.add(new Found(start, end, value.value(), COMMAND));
            }
        }

        private static boolean fits(SnbtNode node, CodecType type) {
            return switch (type) {
                case CodecType.Record _, CodecType.Dispatch _ -> node instanceof SnbtNode.Compound;
                case CodecType.ListOf _ -> node instanceof SnbtNode.ListNode;
                case CodecType.Ref _, CodecType.Plain _ -> node instanceof SnbtNode.Text;
                case CodecType.Text _ -> true;
                default -> false;
            };
        }
    }
}
