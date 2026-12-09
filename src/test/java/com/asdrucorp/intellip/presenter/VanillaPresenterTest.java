package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.minecraft.VanillaFiles;
import com.asdrucorp.intellip.minecraft.VanillaFilesChangedEvent;
import com.asdrucorp.intellip.project.PackFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class VanillaPresenterTest {

    /** Hand-written fake view: records what the presenter pushes. */
    static final class FakeView implements VanillaView {
        Listener listener;
        String empty;
        String title;
        final Map<String, List<VanillaFiles.Entry>> children = new LinkedHashMap<>();
        boolean tree;
        List<VanillaFiles.Entry> results;
        String summary;

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void showEmpty(String message) {
            empty = message;
            title = null;
            children.clear();
        }

        @Override
        public void setVersion(String title, String tooltip) {
            this.title = title;
            empty = null;
            children.clear();
        }

        @Override
        public void setChildren(String folder, List<VanillaFiles.Entry> entries) {
            children.put(folder, entries);
        }

        @Override
        public void showTree() {
            tree = true;
            results = null;
        }

        @Override
        public void showResults(List<VanillaFiles.Entry> entries, String text) {
            tree = false;
            results = entries;
            summary = text;
        }

        boolean answer = true;
        String asked;

        @Override
        public boolean confirm(String title, String message) {
            asked = message;
            return answer;
        }
    }

    static final class FakeHost implements VanillaPresenter.Host, OpenDocuments {
        final List<Path> opened = new ArrayList<>();
        String status;

        /** The navigator. */
        void openFile(Path file) {
            opened.add(file);
        }

        /** The status bar sink. */
        void showStatus(String message, boolean busy) {
            status = message;
        }

        Path dataPack;
        Path resourcePack;
        final Map<Path, String> tabs = new LinkedHashMap<>();

        @Override
        public Optional<Path> packFor(boolean data) {
            return Optional.ofNullable(data ? dataPack : resourcePack);
        }

        @Override
        public Optional<String> text(Path file) {
            return Optional.ofNullable(tabs.get(file));
        }

        @Override
        public boolean replaceText(Path file, String text) {
            if (!tabs.containsKey(file)) {
                return false;
            }
            tabs.put(file, text);
            return true;
        }
    }

    @TempDir
    Path versionDir;

    private final FakeView view = new FakeView();
    private final FakeHost host = new FakeHost();
    private final VanillaPresenter presenter = new VanillaPresenter(Runnable::run,
            (file, line, focus) -> host.openFile(file), host::showStatus, Runnable::run);

    @Test
    void showsWhyThereIsNothingBeforeAVersionLoads() {
        presenter.attach(view, host, host);

        assertThat(view.listener).isSameAs(presenter);
        assertThat(view.empty).contains("once a Minecraft version is loaded");
    }

    @Test
    void showsTheTopLevelOfANewVersionAndLoadsFoldersWhenExpanded() {
        presenter.attach(view, host, host);
        presenter.onVanillaFilesChanged(new VanillaFilesChangedEvent(VanillaFiles.of(versionDir, "26.3",
                List.of("data/minecraft/recipe/stick.json", "assets/minecraft/lang/en_us.json"))));

        assertThat(view.title).isEqualTo("Minecraft 26.3");
        assertThat(view.children).containsOnlyKeys("");
        assertThat(view.children.get("")).extracting(VanillaFiles.Entry::name).containsExactly("assets", "data");
        assertThat(view.tree).isTrue();

        view.listener.onExpanded("data/minecraft/recipe");
        assertThat(view.children.get("data/minecraft/recipe")).extracting(VanillaFiles.Entry::path)
                .containsExactly("data/minecraft/recipe/stick.json");
    }

    @Test
    void filterListsMatchingFilesAndBlankShowsTheTreeAgain() {
        List<String> paths = IntStream.range(0, VanillaPresenter.MAX_RESULTS + 10)
                .mapToObj(i -> "data/minecraft/recipe/r" + i + ".json").toList();
        presenter.attach(view, host, host);
        presenter.onVanillaFilesChanged(new VanillaFilesChangedEvent(VanillaFiles.of(versionDir, "26.3", paths)));

        view.listener.onFilterChanged("r12.");
        assertThat(view.results).extracting(VanillaFiles.Entry::name).containsExactly("r12.json");
        assertThat(view.summary).isEqualTo("1 match");

        view.listener.onFilterChanged("recipe");
        assertThat(view.results).hasSize(VanillaPresenter.MAX_RESULTS);
        assertThat(view.summary).isEqualTo("First " + VanillaPresenter.MAX_RESULTS + " matches");

        view.listener.onFilterChanged("nothing like it");
        assertThat(view.results).isEmpty();
        assertThat(view.summary).isEqualTo("No vanilla file matches");

        view.listener.onFilterChanged(" ");
        assertThat(view.tree).isTrue();
    }

    @Test
    void filterSurvivesANewVersion() {
        presenter.attach(view, host, host);
        view.listener.onFilterChanged("stick");
        presenter.onVanillaFilesChanged(new VanillaFilesChangedEvent(VanillaFiles.of(versionDir, "26.3",
                List.of("data/minecraft/recipe/stick.json"))));

        assertThat(view.results).extracting(VanillaFiles.Entry::name).containsExactly("stick.json");
    }

    @Test
    void opensAFileReadOutOfItsJar() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("assets/minecraft/lang/en_us.json"));
            zip.write("{\"a\":\"b\"}".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        Files.write(versionDir.resolve("client.jar"), bytes.toByteArray());
        presenter.attach(view, host, host);
        presenter.onVanillaFilesChanged(new VanillaFilesChangedEvent(VanillaFiles.of(versionDir, "26.3",
                List.of("assets/minecraft/lang/en_us.json", "assets/minecraft/lang/missing.json"))));

        view.listener.onOpenRequested("assets/minecraft/lang/en_us.json");
        assertThat(host.opened).containsExactly(versionDir.resolve("vanilla/assets/minecraft/lang/en_us.json"));
        assertThat(host.status).contains("read-only");

        view.listener.onOpenRequested("assets/minecraft/lang/missing.json");
        assertThat(host.opened).hasSize(1);
        assertThat(host.status).startsWith("Cannot open assets/minecraft/lang/missing.json");
    }

    private static final String MCMETA = """
            {
              "pack": {
                "pack_format": 48,
                "description": "x"
              }
            }
            """;

    @Test
    void removingAFileAddsAFilterPatternToTheDataPack(@TempDir Path project) throws IOException {
        Path pack = Files.createDirectories(project.resolve("datapack"));
        Files.writeString(pack.resolve("pack.mcmeta"), MCMETA);
        host.dataPack = pack;
        presenter.attach(view, host, host);

        view.listener.onRemoveRequested("data/minecraft/recipe/stick.json", false);

        assertThat(view.asked).contains("minecraft:recipe/stick.json");
        String written = Files.readString(pack.resolve("pack.mcmeta"));
        assertThat(PackFilter.patterns(written)).containsExactly(
                new PackFilter.Pattern("^minecraft$", "^recipe/stick\\.json$"));
        assertThat(host.status).startsWith("Removed minecraft:recipe/stick.json");

        view.asked = null;
        view.listener.onRemoveRequested("data/minecraft/recipe/stick.json", false);
        assertThat(view.asked).isNull();
        assertThat(host.status).contains("already removed");
    }

    @Test
    void openPackMcmetaIsChangedThroughItsTabAndCancellingChangesNothing(@TempDir Path project) {
        Path pack = project.resolve("resourcepack");
        host.resourcePack = pack;
        host.tabs.put(pack.resolve("pack.mcmeta"), MCMETA);
        presenter.attach(view, host, host);

        view.answer = false;
        view.listener.onRemoveRequested("assets/minecraft/textures/block", true);
        assertThat(host.tabs.get(pack.resolve("pack.mcmeta"))).isEqualTo(MCMETA);

        view.answer = true;
        view.listener.onRemoveRequested("assets/minecraft/textures/block", true);
        assertThat(PackFilter.patterns(host.tabs.get(pack.resolve("pack.mcmeta"))))
                .containsExactly(new PackFilter.Pattern("^minecraft$", "^textures/block/"));
    }

    @Test
    void withoutAPackNothingIsRemoved() {
        presenter.attach(view, host, host);

        view.listener.onRemoveRequested("data/minecraft/recipe/stick.json", false);

        assertThat(view.asked).isNull();
        assertThat(host.status).contains("no data pack");
    }
}
