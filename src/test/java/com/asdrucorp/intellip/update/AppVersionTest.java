package com.asdrucorp.intellip.update;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AppVersionTest {

    @Test
    void parsesInstallerVersionsAndTags() {
        assertThat(AppVersion.parse("0.1.42")).contains(new AppVersion(0, 1, 42));
        assertThat(AppVersion.parse("v1.2.3")).contains(new AppVersion(1, 2, 3));
        assertThat(AppVersion.parse(" 1.2.3 ")).contains(new AppVersion(1, 2, 3));
    }

    @Test
    void rejectsOtherForms() {
        assertThat(AppVersion.parse(null)).isEmpty();
        assertThat(AppVersion.parse("")).isEmpty();
        assertThat(AppVersion.parse("1.2")).isEmpty();
        assertThat(AppVersion.parse("0.1.0-SNAPSHOT")).isEmpty();
    }

    @Test
    void comparesNumerically() {
        assertThat(new AppVersion(0, 1, 10).isNewerThan(new AppVersion(0, 1, 9))).isTrue();
        assertThat(new AppVersion(0, 2, 0).isNewerThan(new AppVersion(0, 1, 99))).isTrue();
        assertThat(new AppVersion(1, 0, 0).isNewerThan(new AppVersion(1, 0, 0))).isFalse();
        assertThat(new AppVersion(0, 9, 9).isNewerThan(new AppVersion(1, 0, 0))).isFalse();
    }
}
