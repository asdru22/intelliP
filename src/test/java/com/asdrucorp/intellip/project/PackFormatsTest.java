package com.asdrucorp.intellip.project;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PackFormatsTest {

    @Test
    void readsMajorMinorFormatsFromModernVersionJson() {
        PackFormats formats = parse("""
                {"id": "26.3", "pack_version": {"resource_major": 97, "resource_minor": 1,
                 "data_major": 121, "data_minor": 0}}""");
        assertThat(formats.data()).isEqualTo(new PackVersion(121, 0));
        assertThat(formats.resource()).isEqualTo(new PackVersion(97, 1));
        assertThat(formats.singularDataFolders()).isTrue();
    }

    @Test
    void readsSplitIntegerFormatsFrom118To1218() {
        PackFormats formats = parse("""
                {"id": "1.20.4", "pack_version": {"resource": 22, "data": 26}}""");
        assertThat(formats.data()).isEqualTo(PackVersion.of(26));
        assertThat(formats.resource()).isEqualTo(PackVersion.of(22));
        assertThat(formats.singularDataFolders()).isFalse();
    }

    @Test
    void readsSingleIntegerFormat() {
        PackFormats formats = parse("""
                {"id": "1.17.1", "pack_version": 7}""");
        assertThat(formats.data()).isEqualTo(PackVersion.of(7));
        assertThat(formats.resource()).isEqualTo(PackVersion.of(7));
    }

    @Test
    void rejectsVersionJsonWithoutPackVersion() {
        assertThatThrownBy(() -> parse("""
                {"id": "1.20.4"}""")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void singularFoldersStartAtFormat45() {
        assertThat(new PackFormats(PackVersion.of(44), PackVersion.of(32)).singularDataFolders()).isFalse();
        assertThat(new PackFormats(PackVersion.of(45), PackVersion.of(32)).singularDataFolders()).isTrue();
    }

    private static PackFormats parse(String json) {
        return PackFormats.fromVersionJson(JsonParser.parseString(json).getAsJsonObject());
    }
}
