package com.asdrucorp.intellip.project;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RecentFoldersTest {

    @TempDir
    Path temp;

    @Test
    void mostRecentFirstWithoutDuplicates() throws IOException {
        Path a = Files.createDirectories(temp.resolve("a"));
        Path b = Files.createDirectories(temp.resolve("b"));
        RecentFolders recent = new RecentFolders(temp.resolve("state/recent-folders.json"));

        recent.opened(a);
        recent.opened(b);
        recent.opened(a);

        assertThat(recent.list()).containsExactly(a, b);
        assertThat(new RecentFolders(temp.resolve("state/recent-folders.json")).list()).containsExactly(a, b);
    }

    @Test
    void foldersThatNoLongerExistAreSkipped() throws IOException {
        Path gone = Files.createDirectories(temp.resolve("gone"));
        Path kept = Files.createDirectories(temp.resolve("kept"));
        RecentFolders recent = new RecentFolders(temp.resolve("recent.json"));
        recent.opened(kept);
        recent.opened(gone);

        Files.delete(gone);

        assertThat(recent.list()).containsExactly(kept);
    }

    @Test
    void keepsAtMostTheLimit() throws IOException {
        RecentFolders recent = new RecentFolders(temp.resolve("recent.json"));
        for (int i = 0; i < RecentFolders.MAX + 3; i++) {
            recent.opened(Files.createDirectories(temp.resolve("p" + i)));
        }

        assertThat(recent.list()).hasSize(RecentFolders.MAX).first().isEqualTo(temp.resolve("p" + (RecentFolders.MAX + 2)));
    }

    @Test
    void remembersTheLastFileOfEachFolder() throws IOException {
        Path a = Files.createDirectories(temp.resolve("a"));
        Path b = Files.createDirectories(temp.resolve("b"));
        Path aMain = Files.writeString(Files.createDirectories(a.resolve("data/x/function")).resolve("main.mcfunction"), "");
        Path aTick = Files.writeString(a.resolve("data/x/function/tick.mcfunction"), "");
        Path bLoad = Files.writeString(b.resolve("load.mcfunction"), "");
        RecentFolders recent = new RecentFolders(temp.resolve("recent.json"));

        recent.opened(a);
        recent.filesOpened(a, List.of(aMain), aMain);
        recent.filesOpened(a, List.of(aMain, aTick), aTick);
        recent.opened(b);
        recent.filesOpened(b, List.of(bLoad), bLoad);
        recent.opened(a);

        RecentFolders reloaded = new RecentFolders(temp.resolve("recent.json"));
        assertThat(reloaded.list()).containsExactly(a, b);
        assertThat(reloaded.lastFile(a)).contains(aTick);
        assertThat(reloaded.openFiles(a)).containsExactly(aMain, aTick);
        assertThat(reloaded.lastFile(b)).contains(bLoad);
    }

    @Test
    void openFilesSkipDeletedAndOutsideFiles() throws IOException {
        Path a = Files.createDirectories(temp.resolve("a"));
        Path kept = Files.writeString(a.resolve("kept.mcfunction"), "");
        Path gone = Files.writeString(a.resolve("gone.mcfunction"), "");
        Path outside = Files.writeString(temp.resolve("outside.mcfunction"), "");
        RecentFolders recent = new RecentFolders(temp.resolve("recent.json"));

        recent.filesOpened(a, List.of(outside, gone, kept), outside);
        Files.delete(gone);

        assertThat(recent.openFiles(a)).containsExactly(kept);
        assertThat(recent.lastFile(a)).isEmpty();
    }

    @Test
    void anOlderEntryHadOnlyItsLastFileOpen() throws IOException {
        Path a = Files.createDirectories(temp.resolve("a"));
        Path main = Files.writeString(a.resolve("main.mcfunction"), "");
        Path json = temp.resolve("recent.json");
        JsonObject entry = new JsonObject();
        entry.addProperty("folder", a.toString());
        entry.addProperty("file", main.toString());
        JsonArray list = new JsonArray();
        list.add(entry);
        Files.writeString(json, list.toString());

        RecentFolders recent = new RecentFolders(json);

        assertThat(recent.openFiles(a)).containsExactly(main);
        assertThat(recent.lastFile(a)).contains(main);
    }

    @Test
    void lastFileIsEmptyWhenDeletedOrOutsideTheFolder() throws IOException {
        Path a = Files.createDirectories(temp.resolve("a"));
        Path outside = Files.writeString(temp.resolve("outside.mcfunction"), "");
        Path gone = Files.writeString(a.resolve("gone.mcfunction"), "");
        RecentFolders recent = new RecentFolders(temp.resolve("recent.json"));
        recent.opened(a);

        recent.filesOpened(a, List.of(outside), outside);
        assertThat(recent.lastFile(a)).isEmpty();

        recent.filesOpened(a, List.of(gone), gone);
        Files.delete(gone);
        assertThat(recent.lastFile(a)).isEmpty();
    }

    @Test
    void readsTheOlderListOfPlainFolders() throws IOException {
        Path a = Files.createDirectories(temp.resolve("a"));
        Path json = temp.resolve("recent.json");
        Files.writeString(json, new Gson().toJson(List.of(a.toString())));

        RecentFolders recent = new RecentFolders(json);

        assertThat(recent.list()).containsExactly(a);
        assertThat(recent.lastFile(a)).isEmpty();
    }

    @Test
    void missingOrBrokenFileMeansNoRecentFolders() throws IOException {
        assertThat(new RecentFolders(temp.resolve("none.json")).list()).isEmpty();
        Path broken = Files.writeString(temp.resolve("broken.json"), "{not json");
        assertThat(new RecentFolders(broken).list()).isEmpty();
    }
}
