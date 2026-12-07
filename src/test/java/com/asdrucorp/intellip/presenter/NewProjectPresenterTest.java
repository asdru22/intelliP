package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.project.CreatedProject;
import com.asdrucorp.intellip.project.GitInitializer;
import com.asdrucorp.intellip.project.MinecraftWorld;
import com.asdrucorp.intellip.project.MinecraftWorlds;
import com.asdrucorp.intellip.project.PackFormats;
import com.asdrucorp.intellip.project.PackMcmeta;
import com.asdrucorp.intellip.project.TestLinkers;
import com.asdrucorp.intellip.project.PackVersion;
import com.asdrucorp.intellip.project.ProjectGenerator;
import com.asdrucorp.intellip.project.ProjectService;
import com.asdrucorp.intellip.project.VersionCatalog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

class NewProjectPresenterTest {

    /** Hand-written fake dialog: records what the presenter pushes. */
    static final class FakeNewProjectView implements NewProjectView {
        Listener listener;
        NewProjectForm form;
        String namespace;
        List<String> versions = List.of();
        String selectedVersion;
        List<MinecraftWorld> worlds = List.of();
        String packFormatInfo;
        String pathPreview;
        List<String> linkPreview = List.of();
        String validation;
        boolean createEnabled;
        boolean busy;
        String error;
        boolean opened;
        boolean closed;

        /** Simulates the user editing the dialog. */
        void edit(UnaryOperator<NewProjectForm> change) {
            form = change.apply(form);
            listener.onFormChanged(form);
        }

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void setForm(NewProjectForm form) {
            this.form = form;
        }

        @Override
        public void setNamespace(String namespace) {
            this.namespace = namespace;
            form = form.withNamespace(namespace);
        }

        @Override
        public void setVersions(List<String> versionIds, String selected) {
            versions = versionIds;
            selectedVersion = selected;
            form = form.withMinecraftVersion(selected == null ? "" : selected);
        }

        @Override
        public void setWorlds(List<MinecraftWorld> worlds, String selected) {
            this.worlds = worlds;
            form = form.withWorldPath(selected == null ? "" : selected);
        }

        @Override
        public void setPackFormatInfo(String text) {
            packFormatInfo = text;
        }

        @Override
        public void setProjectPathPreview(String text) {
            pathPreview = text;
        }

        @Override
        public void setLinkPreview(List<String> lines) {
            linkPreview = lines;
        }

        @Override
        public void setValidationMessage(String message) {
            validation = message;
        }

        @Override
        public void setCreateEnabled(boolean enabled) {
            createEnabled = enabled;
        }

        @Override
        public void setBusy(boolean busy, String message) {
            this.busy = busy;
        }

        @Override
        public void showError(String message) {
            error = message;
        }

        @Override
        public void open() {
            opened = true;
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    /** Fake catalog: two releases and a snapshot; one release whose pack format cannot be read. */
    static final class FakeCatalog implements VersionCatalog {
        final List<String> formatRequests = new ArrayList<>();
        final Map<String, PackFormats> formats = Map.of(
                "26.3", new PackFormats(new PackVersion(121, 0), new PackVersion(97, 1)),
                "26.4-snapshot-1", new PackFormats(new PackVersion(122, 0), new PackVersion(98, 0)),
                "1.20.4", new PackFormats(PackVersion.of(26), PackVersion.of(22)));

        @Override
        public Listing versions() {
            return new Listing(List.of(new GameVersion("26.4-snapshot-1", true), new GameVersion("26.3", false),
                    new GameVersion("1.20.4", false), new GameVersion("1.19", false)), "26.3", false);
        }

        @Override
        public PackFormats packFormats(String versionId) throws IOException {
            formatRequests.add(versionId);
            PackFormats known = formats.get(versionId);
            if (known == null) {
                throw new IOException("no server jar");
            }
            return known;
        }
    }

    @TempDir
    Path temp;

    private Path projects;
    private Path gameDir;
    private Path world;
    private final FakeCatalog catalog = new FakeCatalog();
    private final FakeNewProjectView view = new FakeNewProjectView();
    private final List<CreatedProject> created = new ArrayList<>();

    @BeforeEach
    void setUp() throws IOException {
        projects = Files.createDirectories(temp.resolve("projects"));
        gameDir = temp.resolve(".minecraft");
        world = Files.createDirectories(gameDir.resolve("saves/Test"));
        Files.createFile(world.resolve("level.dat"));
        ProjectService creator = new ProjectService(new ProjectGenerator(), new GitInitializer("intellip-no-such-git"),
                TestLinkers.withoutUac());
        NewProjectPresenter presenter = new NewProjectPresenter(catalog, creator, new MinecraftWorlds(gameDir), Runnable::run,
                Runnable::run, projects);
        presenter.attach(view, created::add);
    }

    @Test
    void opensWithDefaultsLatestReleaseAndItsPackFormat() {
        assertThat(view.opened).isTrue();
        assertThat(view.form.name()).isEqualTo("untitled");
        assertThat(view.form.location()).isEqualTo(projects.toString());
        assertThat(view.versions).containsExactly("26.3", "1.20.4", "1.19");
        assertThat(view.selectedVersion).isEqualTo("26.3");
        assertThat(view.packFormatInfo).isEqualTo("Data pack 121.0 · resource pack 97.1");
        assertThat(view.worlds).extracting(MinecraftWorld::name).containsExactly("Test");
        assertThat(view.pathPreview).isEqualTo(projects.toAbsolutePath().normalize().resolve("untitled").toString());
        assertThat(view.validation).isNull();
        assertThat(view.createEnabled).isTrue();
    }

    @Test
    void namespaceFollowsTheNameUntilEditedByHand() {
        view.edit(form -> new NewProjectForm("Graph Thing", form.location(), form.namespace(), "", form.minecraftVersion(),
                false, true, true, false, ""));
        assertThat(view.namespace).isEqualTo("graph_thing");

        view.edit(form -> form.withNamespace("graph"));
        view.edit(form -> new NewProjectForm("Graph Thing 2", form.location(), form.namespace(), "",
                form.minecraftVersion(), false, true, true, false, ""));
        assertThat(view.form.namespace()).isEqualTo("graph");
    }

    @Test
    void snapshotsAppearOnlyWhenAskedFor() {
        view.edit(form -> new NewProjectForm(form.name(), form.location(), form.namespace(), "", form.minecraftVersion(),
                true, true, true, false, ""));
        assertThat(view.versions).containsExactly("26.4-snapshot-1", "26.3", "1.20.4", "1.19");
        assertThat(view.selectedVersion).isEqualTo("26.3");
    }

    @Test
    void choosingAnotherVersionReadsItsPackFormatOnce() {
        view.edit(form -> form.withMinecraftVersion("1.20.4"));
        view.edit(form -> form.withMinecraftVersion("26.3"));
        view.edit(form -> form.withMinecraftVersion("1.20.4"));

        assertThat(catalog.formatRequests).containsExactly("26.3", "1.20.4");
        assertThat(view.packFormatInfo).isEqualTo("Data pack 26.0 · resource pack 22.0");
    }

    @Test
    void unreadablePackFormatBlocksCreation() {
        view.edit(form -> form.withMinecraftVersion("1.19"));
        assertThat(view.packFormatInfo).contains("no server jar");
        assertThat(view.validation).contains("unknown");
        assertThat(view.createEnabled).isFalse();
    }

    @Test
    void invalidInputIsReported() throws IOException {
        view.edit(form -> new NewProjectForm("bad:name", form.location(), "ok", "", form.minecraftVersion(),
                false, true, true, false, ""));
        assertThat(view.validation).contains("cannot contain");
        assertThat(view.createEnabled).isFalse();

        view.edit(form -> new NewProjectForm("good", form.location(), "Not Valid", "", form.minecraftVersion(),
                false, true, true, false, ""));
        assertThat(view.validation).startsWith("Namespace may only contain");

        Files.createDirectories(projects.resolve("taken/stuff"));
        view.edit(form -> new NewProjectForm("taken", form.location(), "taken", "", form.minecraftVersion(),
                false, true, true, false, ""));
        assertThat(view.validation).endsWith("already exists and is not empty");
    }

    @Test
    void linkingPreviewsBothLinksAndRejectsFoldersThatAreNotWorlds() throws IOException {
        view.edit(form -> new NewProjectForm("Graph", form.location(), "graph", "", form.minecraftVersion(),
                false, true, true, true, form.worldPath()));
        assertThat(view.form.worldPath()).isEqualTo(world.toString());
        assertThat(view.linkPreview).containsExactly(
                "Data pack → " + world.resolve("datapacks").resolve("Graph"),
                "Resource pack → " + gameDir.toAbsolutePath().normalize().resolve("resourcepacks").resolve("Graph"));
        assertThat(view.validation).isNull();

        Path notAWorld = Files.createDirectories(temp.resolve("somewhere"));
        view.edit(form -> form.withWorldPath(notAWorld.toString()));
        assertThat(view.validation).contains("is not a Minecraft world");
        assertThat(view.linkPreview).isEmpty();
    }

    @Test
    void createWritesTheProjectLinksItAndHandsItBack() {
        view.edit(form -> new NewProjectForm("Graph Thing", form.location(), form.namespace(), "", form.minecraftVersion(),
                false, true, false, true, form.worldPath()));
        view.listener.onCreateRequested();

        assertThat(view.closed).isTrue();
        assertThat(view.error).isNull();
        assertThat(created).singleElement().satisfies(project -> {
            assertThat(project.name()).isEqualTo("Graph Thing");
            assertThat(project.mainFunction()).isEqualTo(
                    projects.toAbsolutePath().normalize().resolve("Graph Thing/datapack/data/graph_thing/function/load.mcfunction"));
            assertThat(project.warnings()).isEmpty();
        });
        Path root = projects.resolve("Graph Thing");
        PackFormats formats = catalog.formats.get("26.3");
        assertThat(root.resolve("datapack/pack.mcmeta")).content()
                .isEqualTo(PackMcmeta.dataPack(formats, "Graph Thing"))
                .contains("[121, 0]");
        assertThat(root.resolve("resourcepack/pack.mcmeta")).content()
                .isEqualTo(PackMcmeta.resourcePack(formats, "Graph Thing"))
                .contains("[97, 1]");
        assertThat(world.resolve("datapacks/Graph Thing/pack.mcmeta")).isRegularFile();
        assertThat(gameDir.resolve("resourcepacks/Graph Thing/pack.mcmeta")).isRegularFile();
    }

    @Test
    void failureKeepsTheDialogOpenWithAnError() {
        NewProjectPresenter failing = new NewProjectPresenter(catalog, spec -> {
            throw new IOException("disk full");
        }, new MinecraftWorlds(gameDir), Runnable::run, Runnable::run, projects);
        FakeNewProjectView other = new FakeNewProjectView();
        failing.attach(other, created::add);

        other.listener.onCreateRequested();

        assertThat(other.closed).isFalse();
        assertThat(other.busy).isFalse();
        assertThat(other.error).contains("disk full");
        assertThat(created).isEmpty();
    }

    @Test
    void cancelClosesWithoutCreating() {
        view.listener.onCancelRequested();
        assertThat(view.closed).isTrue();
        assertThat(projects.resolve("untitled")).doesNotExist();
    }
}
