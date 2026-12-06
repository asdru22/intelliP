package com.asdrucorp.intellip.language.symbol;

import com.asdrucorp.intellip.language.nbt.NbtType;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What the open project's functions say about its objectives, tags, storages and macro parameters, for completion and
 * checks: every name used, the names some function defines, and the keys written to each storage. Positions are left
 * out, so the summary only changes when a name does ({@link SymbolIndex} keeps them, for navigation). Immutable.
 */
public final class ProjectSymbols {

    /** Not indexed (yet): nothing is completed and nothing is worth a warning. */
    public static final ProjectSymbols EMPTY = new ProjectSymbols(false, Map.of(), Map.of(), Map.of(), Map.of(), Set.of());

    private final boolean indexed;
    private final Map<SymbolKind, Set<String>> names;
    private final Map<SymbolKind, Set<String>> defined;
    private final Map<String, Set<String>> macroParameters;
    private final Map<String, Set<String>> storagePaths;
    private final Set<String> translations;

    private ProjectSymbols(boolean indexed, Map<SymbolKind, Set<String>> names, Map<SymbolKind, Set<String>> defined,
                           Map<String, Set<String>> macroParameters, Map<String, Set<String>> storagePaths,
                           Set<String> translations) {
        this.indexed = indexed;
        this.translations = translations;
        this.names = names;
        this.defined = defined;
        this.macroParameters = macroParameters;
        this.storagePaths = storagePaths;
    }

    /** The summary of the mentions of every function of a project. */
    public static ProjectSymbols of(Collection<SymbolUse> uses) {
        Map<SymbolKind, Set<String>> names = new EnumMap<>(SymbolKind.class);
        Map<SymbolKind, Set<String>> defined = new EnumMap<>(SymbolKind.class);
        Map<String, Set<String>> macros = new TreeMap<>();
        Map<String, Set<String>> paths = new TreeMap<>();
        for (SymbolUse use : uses) {
            SymbolKey key = use.key();
            switch (key.kind()) {
                case MACRO -> {
                    if (use.definition()) {
                        macros.computeIfAbsent(key.scope(), _ -> new TreeSet<>()).add(key.name());
                    }
                }
                case STORAGE_PATH -> paths.computeIfAbsent(key.scope(), _ -> new TreeSet<>()).add(key.name());
                default -> {
                    names.computeIfAbsent(key.kind(), _ -> new TreeSet<>()).add(key.name());
                    if (use.definition()) {
                        defined.computeIfAbsent(key.kind(), _ -> new TreeSet<>()).add(key.name());
                    }
                }
            }
        }
        return new ProjectSymbols(true, freeze(names), freeze(defined), freeze(macros), freeze(paths), Set.of());
    }

    /** The same, knowing the translation keys of the project's resource packs' lang files. */
    public ProjectSymbols withTranslations(Collection<String> keys) {
        return new ProjectSymbols(indexed, names, defined, macroParameters, storagePaths,
                Collections.unmodifiableSet(new TreeSet<>(keys)));
    }

    /** The translation keys the project's resource packs' lang files define ({@code item.demo.wand}), sorted. */
    public Set<String> translations() {
        return translations;
    }

    /** An unmodifiable copy whose sets stay sorted. */
    private static <K> Map<K, Set<String>> freeze(Map<K, Set<String>> map) {
        Map<K, Set<String>> frozen = new LinkedHashMap<>();
        map.forEach((key, set) -> frozen.put(key, Collections.unmodifiableSet(new TreeSet<>(set))));
        return Collections.unmodifiableMap(frozen);
    }

    /** Whether the project was indexed: an empty summary of an indexed project still means "never created". */
    public boolean indexed() {
        return indexed;
    }

    /** Every name of {@code kind} some function mentions, sorted. */
    public Set<String> names(SymbolKind kind) {
        return names.getOrDefault(kind, Set.of());
    }

    /** Whether some function creates or writes {@code name} ({@code scoreboard objectives add}, {@code tag … add} …). */
    public boolean isDefined(SymbolKind kind, String name) {
        return defined.getOrDefault(kind, Set.of()).contains(name);
    }

    /** The parameters ({@code $(name)}) of the macro function {@code function}, sorted; empty for any other function. */
    public Set<String> macroParameters(String function) {
        return macroParameters.getOrDefault(function, Set.of());
    }

    /** The storage paths ({@code a.b[].c}) written to or read from {@code storage}, sorted. */
    public Set<String> storagePaths(String storage) {
        return storagePaths.getOrDefault(storage, Set.of());
    }

    /**
     * What {@code storage} is known to hold, as NBT, so paths and values into it complete like an entity's: a compound
     * with the keys some function writes or reads. Never complete: other packs and the game may write more.
     */
    public NbtType.Compound storageType(String storage) {
        NbtType.Compound root = new NbtType.Compound(false, false);
        for (String path : storagePaths(storage)) {
            NbtType.Compound current = root;
            String[] keys = path.split("\\.");
            for (int i = 0; i < keys.length && current != null; i++) {
                String key = keys[i];
                int lists = 0;
                while (key.endsWith("[]")) {
                    key = key.substring(0, key.length() - 2);
                    lists++;
                }
                boolean last = i == keys.length - 1;
                current = descend(current, key, lists, last);
            }
        }
        return root;
    }

    /** Puts {@code key} into {@code parent} (a compound, or a list of one, when more keys follow) and returns the compound below. */
    private static NbtType.Compound descend(NbtType.Compound parent, String key, int lists, boolean last) {
        NbtType existing = parent.field(key);
        if (last && lists == 0) {
            if (existing == null) {
                parent.put(key, NbtType.ANY);
            }
            return null;
        }
        NbtType.Compound child = compoundIn(existing, lists);
        if (child == null) {
            child = new NbtType.Compound(false, false);
            NbtType wrapped = child;
            for (int i = 0; i < lists; i++) {
                wrapped = new NbtType.ListOf(wrapped, false);
            }
            parent.fields().put(key, wrapped);
        }
        return child;
    }

    private static NbtType.Compound compoundIn(NbtType type, int lists) {
        NbtType current = type;
        for (int i = 0; i < lists; i++) {
            if (!(current instanceof NbtType.ListOf(NbtType element, boolean _))) {
                return null;
            }
            current = element;
        }
        return current instanceof NbtType.Compound compound ? compound : null;
    }

    /** Storage ids, sorted: those some function names. */
    public List<String> storages() {
        return List.copyOf(names(SymbolKind.STORAGE));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ProjectSymbols other && indexed == other.indexed && names.equals(other.names)
                && defined.equals(other.defined) && macroParameters.equals(other.macroParameters)
                && storagePaths.equals(other.storagePaths) && translations.equals(other.translations);
    }

    @Override
    public int hashCode() {
        return Objects.hash(indexed, names, defined, macroParameters, storagePaths, translations);
    }
}
