package com.asdrucorp.intellip.store;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class JsonFileTest {

    @Test
    void missingFileReadsAsNothing(@TempDir Path dir) {
        JsonFile file = new JsonFile(dir.resolve("state.json"), "the state");
        assertThat(file.read()).isEmpty();
        assertThat(file.readObject()).isEqualTo(new JsonObject());
    }

    @Test
    void brokenOrOtherJsonReadsAsEmptyObject(@TempDir Path dir) throws IOException {
        Path path = Files.writeString(dir.resolve("state.json"), "{\"a\": ");
        JsonFile file = new JsonFile(path, "the state");
        assertThat(file.read()).isEmpty();
        assertThat(file.readObject()).isEqualTo(new JsonObject());
        Files.writeString(path, "[1, 2]");
        assertThat(file.read()).contains(array(1, 2));
        assertThat(file.readObject()).isEqualTo(new JsonObject());
    }

    @Test
    void writeCreatesFoldersPrettyPrintsAndLeavesNoTemporaryFile(@TempDir Path dir) throws IOException {
        Path path = dir.resolve("a/b/state.json");
        JsonObject json = new JsonObject();
        json.addProperty("name", "<a & b='c'>");
        new JsonFile(path, "the state").write(json);
        assertThat(Files.readString(path)).isEqualTo("""
                {
                  "name": "<a & b='c'>"
                }
                """);
        try (var files = Files.list(path.getParent())) {
            assertThat(files).containsExactly(path);
        }
    }

    @Test
    void writeReplacesTheWholeFile(@TempDir Path dir) throws IOException {
        Path path = Files.writeString(dir.resolve("state.json"), "{\"old\": \"" + "x".repeat(1000) + "\"}");
        JsonFile file = new JsonFile(path, "the state");
        JsonObject json = file.readObject();
        json.remove("old");
        json.addProperty("new", 1);
        file.write(json);
        assertThat(file.readObject().keySet()).containsExactly("new");
    }

    @Test
    void failedWriteLeavesNoTemporaryFile(@TempDir Path dir) throws IOException {
        // A folder that is not empty cannot be replaced by a file, so the move fails.
        Path blocked = Files.createDirectory(dir.resolve("state.json"));
        Files.writeString(blocked.resolve("inside.txt"), "x");
        new JsonFile(blocked, "the state").writeOrWarn(new JsonObject());
        assertThat(blocked.resolve("inside.txt")).exists();
        try (var files = Files.list(dir)) {
            assertThat(files).containsExactly(blocked);
        }
    }

    private static JsonArray array(int... values) {
        JsonArray array = new JsonArray();
        for (int value : values) {
            array.add(value);
        }
        return array;
    }
}
