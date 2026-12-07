package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.project.WorldStructures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class StructureCopyPresenterTest {

    static final class FakeView implements StructureCopyView {
        Listener listener;
        String source;
        List<Row> rows = List.of();
        List<WorldStructures.Rule> rules = List.of();
        List<String> packs = List.of();
        String message;
        boolean error;
        int opened;
        boolean closed;

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void setSource(String text) {
            source = text;
        }

        @Override
        public void setRows(List<Row> rows) {
            this.rows = rows;
        }

        @Override
        public void setRules(List<WorldStructures.Rule> rules) {
            this.rules = rules;
        }

        @Override
        public void setPacks(List<String> packs) {
            this.packs = packs;
        }

        @Override
        public void setMessage(String message, boolean error) {
            this.message = message;
            this.error = error;
        }

        @Override
        public void open() {
            opened++;
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    @TempDir
    Path folder;

    private Path project;
    private Path world;
    private Path datapack;
    private List<WorldStructures.Rule> savedRules = new ArrayList<>();
    private final List<Path> copied = new ArrayList<>();
    private boolean hasWorld = true;
    private final FakeView view = new FakeView();
    private final StructureCopyPresenter presenter = new StructureCopyPresenter();

    @BeforeEach
    void setUp() throws IOException {
        project = folder.resolve("project");
        datapack = project.resolve("datapack");
        Files.createDirectories(datapack.resolve("data"));
        world = folder.resolve("saves/Test");
        save("test", "hall", "a");
        save("test", "rooms/kitchen", "b");
    }

    private void save(String namespace, String path, String content) throws IOException {
        Path file = world.resolve("generated").resolve(namespace).resolve("structures").resolve(path + ".nbt");
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private void attach() {
        presenter.attach(() -> view, new StructureCopyPresenter.Host() {
            @Override
            public Optional<Path> projectRoot() {
                return Optional.of(project);
            }

            @Override
            public Optional<Path> world() {
                return hasWorld ? Optional.of(world) : Optional.empty();
            }

            @Override
            public List<Path> dataPacks() {
                return List.of(datapack);
            }

            @Override
            public String structureFolder() {
                return "structure";
            }

            @Override
            public List<WorldStructures.Rule> rules() {
                return savedRules;
            }

            @Override
            public void saveRules(List<WorldStructures.Rule> rules) {
                savedRules = rules;
            }

            @Override
            public void copied(List<Path> files) {
                copied.addAll(files);
            }
        });
    }

    @Test
    void listsTheWorldsStructuresWithWhereTheyGo() {
        attach();

        assertThat(view.opened).isEqualTo(1);
        assertThat(view.source).contains("Test");
        assertThat(view.packs).containsExactly("datapack");
        assertThat(view.rows).containsExactly(
                new StructureCopyView.Row("test:hall", "datapack/data/test/structure/hall.nbt",
                        WorldStructures.Status.NEW, true),
                new StructureCopyView.Row("test:rooms/kitchen", "datapack/data/test/structure/rooms/kitchen.nbt",
                        WorldStructures.Status.NEW, true));
        assertThat(view.message).isEqualTo("2 new or changed");
    }

    @Test
    void copyAllCopiesNewAndChangedOnes() throws IOException {
        attach();

        view.listener.onCopyAllRequested();

        assertThat(datapack.resolve("data/test/structure/rooms/kitchen.nbt")).hasContent("b");
        assertThat(copied).hasSize(2);
        assertThat(view.message).isEqualTo("Copied 2 structures");
        assertThat(view.rows).allMatch(row -> row.status() == WorldStructures.Status.UP_TO_DATE);

        save("test", "hall", "changed");
        view.listener.onRefreshRequested();
        assertThat(view.rows.getFirst().status()).isEqualTo(WorldStructures.Status.CHANGED);
        copied.clear();
        view.listener.onCopyAllRequested();
        assertThat(copied).containsExactly(datapack.resolve("data/test/structure/hall.nbt"));
    }

    @Test
    void copySelectedCopiesOnlyThose() {
        attach();

        view.listener.onCopyRequested(List.of("test:hall"));

        assertThat(copied).containsExactly(datapack.resolve("data/test/structure/hall.nbt"));
        assertThat(Files.exists(datapack.resolve("data/test/structure/rooms/kitchen.nbt"))).isFalse();
    }

    @Test
    void editedRulesAreSavedAndMoveTheDestinations() {
        attach();

        view.listener.onRulesChanged(List.of(new WorldStructures.Rule("test", "rooms", "", "brt", "house")));

        assertThat(savedRules).hasSize(1);
        assertThat(view.rows).extracting(StructureCopyView.Row::destination)
                .containsExactly("", "datapack/data/brt/structure/house/kitchen.nbt");
        assertThat(view.rows.getFirst().copyable()).isFalse();
        assertThat(view.message).contains("1 without a rule");
    }

    @Test
    void ruleWithAProblemIsNotSaved() {
        attach();

        view.listener.onRulesChanged(List.of(new WorldStructures.Rule("Bad Name", "", "", "", "")));

        assertThat(savedRules).isEmpty();
        assertThat(view.error).isTrue();
        assertThat(view.message).startsWith("Rule 1:");
    }

    @Test
    void withoutTestWorldSaysWhereToLinkOne() {
        hasWorld = false;
        attach();

        assertThat(view.rows).isEmpty();
        assertThat(view.error).isTrue();
        assertThat(view.message).contains("Project Settings");
    }

    @Test
    void openingAgainReusesTheWindow() {
        attach();
        attach();

        assertThat(view.opened).isEqualTo(2);
        view.listener.onCloseRequested();
        assertThat(view.closed).isTrue();
    }
}
