package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.symbol.SymbolUse;

import java.util.List;

/**
 * What {@link CommandAnalyzer} found in one line of a function: tokens, the first problem, the resource references, the
 * warnings (what the game accepts but ignores), the objectives, tags, storages and macro parameters it names, and the
 * data pack values written inline. Offsets are line-relative.
 */
record LineAnalysis(List<SemanticToken> tokens, Problem problem, List<Reference> references,
                    List<Problem> warnings, List<SymbolUse> symbols, List<InlineValue> inline) {

    static final LineAnalysis EMPTY = new LineAnalysis(List.of(), null, List.of(), List.of(), List.of(), List.of());

    /** A data pack file's value written inline ({@code {type:…}}): what links inside it resolve through. */
    record InlineValue(int start, int end, String kind, String parser) {
    }

    /** A parsed argument that names a data pack resource of {@code kind}: the id, with its {@code #} if a tag. */
    record Reference(int start, int end, String kind, String value) {
        Reference(int start, int end, String kind) {
            this(start, end, kind, null);
        }
    }

    record Problem(int start, int end, String message) {
    }
}
