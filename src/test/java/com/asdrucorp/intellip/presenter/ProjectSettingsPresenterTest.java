package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.project.MinecraftWorld;
import com.asdrucorp.intellip.project.MinecraftWorlds;
import com.asdrucorp.intellip.project.PackMcmeta;
import com.asdrucorp.intellip.project.PackVersion;
import com.asdrucorp.intellip.project.ProjectSettingsStore;
import com.asdrucorp.intellip.project.TestLinkers;
import com.asdrucorp.intellip.project.WorldLinker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectSettingsPresenterTest {

    static final class FakeView implements ProjectSettingsView {
        Listener listener;
        final List<String> warnings = new java.util.ArrayList<>();
        String project = "unset";
        List<String> versions = List.of();
        String selectedVersion;
        String defaultLabel;
        List<Pack> packs = List.of();
        boolean canUpdate;
        List<MinecraftWorld> worlds = List.of();
        String selectedWorld;
        List<Link> links = List.of();
        boolean canLink;
        boolean canUnlink;
        String message;
        boolean error;
        int opened;

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void setProject(String name) {
            project = name;
        }

        @Override
        public void setVersions(List<String> versionIds, String selected, String defaultLabel, boolean includeSnapshots) {
            versions = versionIds;
            selectedVersion = selected;
            this.defaultLabel = defaultLabel;
        }

        @Override
        public void setPacks(List<Pack> packs, boolean canUpdate) {
            this.packs = packs;
            this.canUpdate = canUpdate;
        }

        @Override
        public void setWorlds(List<MinecraftWorld> worlds, String selected) {
            this.worlds = worlds;
            selectedWorld = selected;
        }

        @Override
        public void setLinks(List<Link> links, boolean canLink, boolean canUnlink) {
            this.links = links;
            this.canLink = canLink;
            this.canUnlink = canUnlink;
        }

        @Override
        public void setMessage(String message, boolean error) {
            this.message = message;
            this.error = error;
        }

        @Override
        public void showWarning(String title, String message) {
            warnings.add(title);
        }

        @Override
        public void open() {
            opened++;
        }
    }

    /** The editor: pack.mcmeta files open in a tab. */
    static final class FakeDocuments implements ProjectSettingsPresenter.Documents {
        final Map<Path, String> open = new HashMap<>();

        @Override
        public Optional<String> text(Path file) {
            return Optional.ofNullable(open.get(file));
        }

        @Override
        public boolean replaceText(Path file, String text) {
            if (!open.containsKey(file)) {
                return false;
            }
            open.put(file, text);
            return true;
        }
    }

    @TempDir
    Path temp;

    private final FakeView view = new FakeView();
    private final FakeDocuments documents = new FakeDocuments();
    private final List<String> selected = new ArrayList<>();
    private final NewProjectPresenterTest.FakeCatalog catalog = new NewProjectPresenterTest.FakeCatalog();
    private Path root;
    private Path world;
    private ProjectSettingsPresenter presenter;

    @BeforeEach
    void setUp() throws IOException {
        root = Files.createDirectories(temp.resolve("Graph Thing"));
        pack(root.resolve("datapack"), "data", "{\"pack\": {\"pack_format\": 26, \"description\": \"Graph\"}}");
        pack(root.resolve("resourcepack"), "assets", PackMcmeta.resourcePack(catalog.formats.get("26.3"), "Graph"));
        Path gameDir = temp.resolve(".minecraft");
        world = Files.createDirectories(gameDir.resolve("saves/Test"));
        Files.createFile(world.resolve("level.dat"));
        presenter = new ProjectSettingsPresenter(catalog, new MinecraftWorlds(gameDir),
                new WorldLinker(TestLinkers.withoutUac()), selected::add, Runnable::run, Runnable::run, "latest-release");
        presenter.attach(view, documents);
    }

    private static void pack(Path folder, String content, String mcmeta) throws IOException {
        Files.createDirectories(folder.resolve(content));
        Files.writeString(folder.resolve("pack.mcmeta"), mcmeta);
    }

    @Test
    void withoutAFolderThePageSaysSoAndTheDefaultVersionLoads() {
        presenter.projectOpened(null);
        assertThat(view.project).isNull();
        assertThat(selected).containsExactly((String) null);
    }

    @Test
    void aProjectWithoutSettingsUsesTheDefaultVersion() {
        presenter.projectOpened(root);
        assertThat(view.project).isEqualTo("Graph Thing");
        assertThat(selected).containsExactly((String) null);
        assertThat(view.selectedVersion).isEqualTo(ProjectSettingsView.DEFAULT_VERSION);
        assertThat(view.defaultLabel).isEqualTo("Default (latest-release)");
        assertThat(view.packs).extracting(ProjectSettingsView.Pack::name, ProjectSettingsView.Pack::format)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("datapack", "26.0"),
                        org.assertj.core.groups.Tuple.tuple("resourcepack", "97.1"));
        assertThat(view.canUpdate).isFalse();
    }

    @Test
    void openingAProjectListsTheVersionsWithoutSnapshotsUntilAsked() {
        presenter.projectOpened(root);
        // Listed without open(): the page can be reached from the Settings tab's page list too.
        assertThat(view.versions).containsExactly("26.3", "1.20.4", "1.19");
        presenter.open();
        assertThat(view.opened).isEqualTo(1);
        assertThat(view.versions).containsExactly("26.3", "1.20.4", "1.19");
        view.listener.onIncludeSnapshotsChanged(true);
        assertThat(view.versions).containsExactly("26.4-snapshot-1", "26.3", "1.20.4", "1.19");
    }

    @Test
    void pickingAVersionSavesItLoadsItsGrammarAndComparesThePacks() {
        presenter.projectOpened(root);
        view.listener.onVersionSelected("26.3");

        assertThat(ProjectSettingsStore.load(root).minecraftVersion()).isEqualTo("26.3");
        assertThat(selected).containsExactly(null, "26.3");
        assertThat(view.packs.getFirst().note()).isEqualTo("26.3 uses 121.0");
        assertThat(view.packs.get(1).note()).isNull();
        assertThat(view.canUpdate).isTrue();

        // Reopening the project loads its own version.
        selected.clear();
        presenter.projectOpened(root);
        assertThat(selected).containsExactly("26.3");
        assertThat(view.selectedVersion).isEqualTo("26.3");
    }

    @Test
    void updateWritesTheVersionsFormatsKeepingTheDescription() throws IOException {
        presenter.projectOpened(root);
        view.listener.onVersionSelected("26.3");
        Path resourceMcmeta = root.resolve("resourcepack/pack.mcmeta");
        documents.open.put(resourceMcmeta, PackMcmeta.resourcePack(catalog.formats.get("1.20.4"), "Open"));

        view.listener.onUpdatePackFormatsRequested();

        String data = Files.readString(root.resolve("datapack/pack.mcmeta"));
        assertThat(PackMcmeta.formatOf(data)).contains(new PackVersion(121, 0));
        assertThat(data).contains("\"description\": \"Graph\"").doesNotContain("pack_format");
        // The open file changes through its tab, not on disk.
        assertThat(PackMcmeta.formatOf(documents.open.get(resourceMcmeta))).contains(new PackVersion(97, 1));
        assertThat(view.message).startsWith("Updated the format of datapack, resourcepack");
        assertThat(view.error).isFalse();
        assertThat(view.canUpdate).isFalse();
    }

    @Test
    void choosingAWorldShowsTheLinksAndLinkingCreatesThem() {
        presenter.projectOpened(root);
        assertThat(view.worlds).extracting(MinecraftWorld::name).containsExactly("Test");
        assertThat(view.selectedWorld).isEmpty();

        view.listener.onWorldSelected(world.toString());
        assertThat(ProjectSettingsStore.load(root).testWorld()).isEqualTo(world.toAbsolutePath().normalize());
        assertThat(view.links).extracting(ProjectSettingsView.Link::state).containsExactly("not linked", "not linked");
        assertThat(view.canLink).isTrue();
        assertThat(view.canUnlink).isFalse();

        view.listener.onLinkRequested();
        assertThat(world.resolve("datapacks/Graph Thing/pack.mcmeta")).isRegularFile();
        assertThat(temp.resolve(".minecraft/resourcepacks/Graph Thing/pack.mcmeta")).isRegularFile();
        assertThat(view.links).extracting(ProjectSettingsView.Link::linked).containsExactly(true, true);
        assertThat(view.canLink).isFalse();
        assertThat(view.message).startsWith("Linked the data pack");
        assertThat(view.warnings).containsExactly("Relaunch Minecraft");

        view.listener.onUnlinkRequested();
        assertThat(world.resolve("datapacks/Graph Thing")).doesNotExist();
        assertThat(root.resolve("datapack/pack.mcmeta")).isRegularFile();
        assertThat(view.links).extracting(ProjectSettingsView.Link::linked).containsExactly(false, false);
        assertThat(view.warnings).hasSize(1);
    }

    @Test
    void aFolderThatIsNoWorldIsRefused() throws IOException {
        presenter.projectOpened(root);
        view.listener.onWorldSelected(Files.createDirectories(temp.resolve("not a world")).toString());
        assertThat(view.error).isTrue();
        assertThat(ProjectSettingsStore.load(root).testWorld()).isNull();
    }

    @Test
    void aFolderInTheWayBlocksLinking() throws IOException {
        Files.createDirectories(world.resolve("datapacks/Graph Thing"));
        presenter.projectOpened(root);
        view.listener.onWorldSelected(world.toString());
        assertThat(view.links.getFirst().state()).isEqualTo("another folder is there");
        assertThat(view.canLink).isFalse();
    }
}
