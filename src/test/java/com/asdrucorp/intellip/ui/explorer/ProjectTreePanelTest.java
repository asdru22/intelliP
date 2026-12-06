package com.asdrucorp.intellip.ui.explorer;

import com.asdrucorp.intellip.presenter.ProjectTreeView;
import com.asdrucorp.intellip.project.FileEntry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.swing.JTree;
import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Compact folders: a folder whose only child is a folder shares its row with it, like VS Code. */
class ProjectTreePanelTest {

    final Path root = Path.of("project").toAbsolutePath();
    final Path a = root.resolve("a");
    final Path b = a.resolve("b");
    final Path c = b.resolve("c");
    final List<Path> expanded = new ArrayList<>();
    final List<Path> newFileIn = new ArrayList<>();
    ProjectTreePanel panel;

    @BeforeEach
    void setUp() {
        panel = new ProjectTreePanel();
        panel.setListener((ProjectTreeView.Listener) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{ProjectTreeView.Listener.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "onExpanded" -> expanded.add((Path) args[0]);
                        case "onNewFileRequested" -> newFileIn.add((Path) args[0]);
                        default -> { }
                    }
                    return null;
                }));
        panel.setRoot(root, "project");
        panel.setSections(List.of(new ProjectTreeView.Section(root, "project", "")));
        panel.showSection(root);
        panel.setChildren(root, List.of(folder(a), file(root.resolve("f.txt"))));
    }

    @Test
    void aFolderWithOnlyAFolderSharesItsRowAndLoadsTheNextOne() {
        JTree tree = tree();
        tree.expandRow(0);
        assertThat(expanded).containsExactly(a);

        panel.setChildren(a, List.of(folder(b)));
        assertThat(rows()).containsExactly("a/b", "Loading…", "f.txt");
        assertThat(expanded).containsExactly(a, b);

        panel.setChildren(b, List.of(folder(c)));
        panel.setChildren(c, List.of(file(c.resolve("x.json"))));
        assertThat(rows()).containsExactly("a/b/c", "x.json", "f.txt");
        assertThat(expanded).containsExactly(a, b, c);
    }

    @Test
    void aSecondEntrySplitsTheRowAndKeepsWhatWasOpen() {
        tree().expandRow(0);
        panel.setChildren(a, List.of(folder(b)));
        panel.setChildren(b, List.of(folder(c)));
        panel.setChildren(c, List.of(file(c.resolve("x.json"))));

        panel.setChildren(b, List.of(folder(c), folder(b.resolve("y"))));
        assertThat(rows()).containsExactly("a/b", "c", "x.json", "y", "f.txt");

        panel.setChildren(b, List.of(folder(c)));
        assertThat(rows()).containsExactly("a/b/c", "x.json", "f.txt");

        panel.setChildren(root, List.of(folder(a), file(root.resolve("f.txt"))));
        panel.setChildren(a, List.of(folder(b)));
        assertThat(rows()).containsExactly("a/b/c", "x.json", "f.txt");
    }

    @Test
    void anUnopenedFolderStaysAsItIsUntilItsChildrenAreKnown() {
        assertThat(rows()).containsExactly("a", "f.txt");
        panel.setChildren(a, List.of(folder(b)));
        assertThat(rows()).containsExactly("a/b", "f.txt");
        assertThat(expanded).isEmpty();
    }

    @Test
    void creatingInAFolderInTheMiddleEndsTheRowThere() {
        tree().expandRow(0);
        panel.setChildren(a, List.of(folder(b)));
        panel.setChildren(b, List.of(folder(c)));
        panel.setChildren(c, List.of());

        panel.startCreate(a, false);
        assertThat(rows()).containsExactly("a", "", "b/c", "f.txt");
    }

    @Test
    void clickingAnySegmentTogglesTheRow() {
        JTree tree = tree();
        tree.setSize(400, 400);
        tree.expandRow(0);
        panel.setChildren(a, List.of(folder(b)));
        panel.setChildren(b, List.of(folder(c)));
        panel.setChildren(c, List.of(file(c.resolve("x.json"))));
        tree.doLayout();
        java.awt.Rectangle bounds = tree.getRowBounds(0);
        for (int x = bounds.x; x < bounds.x + bounds.width + 50; x += 3) {
            boolean before = tree.isExpanded(0);
            click(tree, x, bounds.y + bounds.height / 2);
            assertThat(tree.isExpanded(0)).as("click at x=%d of %s", x, bounds).isNotEqualTo(before);
            assertThat(rows().getFirst()).isEqualTo("a/b/c");
        }
    }

    @Test
    void quickClicksOnTheSameSpotKeepToggling() {
        JTree tree = tree();
        tree.setSize(400, 400);
        tree.expandRow(0);
        panel.setChildren(a, List.of(folder(b)));
        panel.setChildren(b, List.of(folder(c)));
        panel.setChildren(c, List.of(file(c.resolve("x.json"))));
        tree.doLayout();
        java.awt.Rectangle bounds = tree.getRowBounds(0);
        for (int count = 1; count <= 3; count++) {
            boolean before = tree.isExpanded(0);
            click(tree, bounds.x + bounds.width - 2, bounds.y + bounds.height / 2, count);
            assertThat(tree.isExpanded(0)).as("click %d", count).isNotEqualTo(before);
        }
    }

    private static void click(JTree tree, int x, int y) {
        click(tree, x, y, 1);
    }

    private static void click(JTree tree, int x, int y, int count) {
        for (int id : new int[]{java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_RELEASED,
                java.awt.event.MouseEvent.MOUSE_CLICKED}) {
            tree.dispatchEvent(new java.awt.event.MouseEvent(tree, id, System.currentTimeMillis(),
                    java.awt.event.InputEvent.BUTTON1_DOWN_MASK, x, y, count, false, java.awt.event.MouseEvent.BUTTON1));
        }
    }

    private JTree tree() {
        return find(panel);
    }

    private List<String> rows() {
        JTree tree = tree();
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < tree.getRowCount(); i++) {
            rows.add(String.valueOf(tree.getPathForRow(i).getLastPathComponent()));
        }
        return rows;
    }

    private static JTree find(Container container) {
        for (Component child : container.getComponents()) {
            if (child instanceof JTree tree) {
                return tree;
            }
            if (child instanceof Container inner) {
                JTree found = find(inner);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static FileEntry folder(Path path) {
        return new FileEntry(path, true);
    }

    private static FileEntry file(Path path) {
        return new FileEntry(path, false);
    }
}
