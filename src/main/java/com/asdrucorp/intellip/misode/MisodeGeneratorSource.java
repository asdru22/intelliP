package com.asdrucorp.intellip.misode;

import java.util.concurrent.CompletableFuture;

/** Where misode's generator list comes from; implemented by {@link MisodeCatalog}, a lambda in tests. */
@FunctionalInterface
public interface MisodeGeneratorSource {

    /** The generator list, loaded once; never fails (an unavailable list is {@link MisodeGenerators#EMPTY}). */
    CompletableFuture<MisodeGenerators> generators();
}
