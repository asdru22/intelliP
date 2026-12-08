package com.asdrucorp.intellip.presenter;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplyGuardTest {

    private final ApplyGuard guard = new ApplyGuard();

    @Test
    void isUpOnlyWhileTheEditRuns() {
        assertThat(guard.active()).isFalse();
        boolean during = guard.apply(guard::active);
        assertThat(during).isTrue();
        assertThat(guard.active()).isFalse();
    }

    @Test
    void comesDownWhenTheEditFails() {
        assertThatThrownBy(() -> guard.apply(() -> {
            throw new IOException("disk full");
        })).isInstanceOf(IOException.class);
        assertThat(guard.active()).isFalse();
    }

    @Test
    void nestedEditsKeepItUpUntilTheOuterOneEnds() {
        guard.apply(() -> guard.apply(() -> null));
        boolean after = guard.apply(() -> {
            guard.apply(() -> null);
            return guard.active();
        });
        assertThat(after).isTrue();
        assertThat(guard.active()).isFalse();
    }
}
