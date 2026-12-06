package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.ParseSource;
import com.asdrucorp.intellip.language.component.ComponentChecker;
import com.asdrucorp.intellip.language.component.ComponentCompletion;
import com.asdrucorp.intellip.language.nbt.NbtCompletion;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Completion of text components wherever an argument holds one: a {@code component} argument, a {@code CustomName} in
 * entity NBT, an item's {@code custom_name=}. Ids come from the registries and from vanilla's and the project's files,
 * objectives and storages from the project's symbols.
 */
final class TextCompletions {

    private TextCompletions() {
    }

    /** What the completion of a text component looks things up in, for the given Brigadier source. */
    static ComponentCompletion.Lookup lookup(Function<String, List<String>> registries, Object source) {
        ParseSource parse = source instanceof ParseSource found ? found : null;
        Function<String, List<String>> ids = kind -> {
            Set<String> all = new LinkedHashSet<>(registries.apply(kind));
            if (parse != null) {
                all.addAll(parse.resources().elements(kind));
            }
            return new ArrayList<>(all);
        };
        return new ComponentCompletion.Lookup(ids, parse == null ? ProjectSymbols.EMPTY : parse.symbols(),
                parse == null ? List.of() : parse.translations());
    }

    /** Completes a text component written from the start of the text it is given; null when components are unknown. */
    static Function<String, NbtCompletion.Suggestions> of(ComponentChecker checker,
                                                          Function<String, List<String>> registries, Object source) {
        if (checker == null || checker.isEmpty()) {
            return null;
        }
        ComponentCompletion completion = new ComponentCompletion(checker.info());
        ComponentCompletion.Lookup lookup = lookup(registries, source);
        return text -> completion.complete(text, false, lookup);
    }
}
