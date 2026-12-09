package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.pixelart.PixelArtFiles;
import com.asdrucorp.intellip.project.Workspace;
import com.asdrucorp.intellip.settings.SidebarWidths;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * PNG files open in the pixel editor ({@link PixelEditorPresenter}, one per tab). Keeps the width of the editor's side
 * columns, which every image tab shares, and moves images' sidecars along when files move.
 */
@Component
@Order(100)
public class ImageTabKind implements TabKind {

    private final PixelEditorPresenter.Factory images;
    private final StatusSink status;
    private final Workspace workspace;
    private final EditorEvents events;
    /** The presenters of the open image tabs. */
    private final List<PixelEditorPresenter> open = new CopyOnWriteArrayList<>();
    private volatile SidebarWidths sidebars = SidebarWidths.DEFAULT;

    public ImageTabKind(PixelEditorPresenter.Factory images, StatusSink status, Workspace workspace,
                        EditorEvents events) {
        this.images = images;
        this.status = status;
        this.workspace = workspace;
        this.events = events;
    }

    @Override
    public boolean accepts(Path file) {
        return PixelArtFiles.isImage(file);
    }

    @Override
    public OpenedTab open(EditorTabsView tabs, int index, Path file, boolean readOnly) throws IOException {
        PixelEditorView editor = tabs.addTab(index, TabKind.nameOf(file), null, PixelEditorView.class);
        PixelEditorPresenter image;
        try {
            image = images.create(editor, new PixelEditorPresenter.Host() {
                @Override
                public Optional<Path> root() {
                    return workspace.root();
                }

                @Override
                public void showMessage(String message) {
                    status.show(message);
                }

                @Override
                public void sidebarsResized(int paletteWidth, int sideWidth) {
                    setSidebars(new SidebarWidths(paletteWidth, sideWidth));
                    events.publish(new EditorEvent.SidebarsResized(sidebars));
                }
            });
            image.setSidebarWidths(sidebars.palette(), sidebars.side());
            image.setReadOnly(readOnly);
            image.open(file);
        } catch (IOException | RuntimeException e) {
            throw TabKind.failed(tabs, editor, e);
        }
        open.add(image);
        return new OpenedTab() {
            @Override
            public TabView view() {
                return editor;
            }

            @Override
            public boolean edited() {
                return image.modified();
            }

            @Override
            public boolean write(Path target) throws IOException {
                image.save(target);
                return true;
            }

            @Override
            public void reloadIfChanged(Path current) throws IOException {
                image.reloadIfChanged(current);
            }

            @Override
            public void dispose() {
                open.remove(image);
            }
        };
    }

    /** Sizes the side columns of every image tab, and of those opened later. UI thread. */
    public void setSidebars(SidebarWidths widths) {
        sidebars = widths;
        open.forEach(image -> image.setSidebarWidths(widths.palette(), widths.side()));
    }

    @Override
    public void fileMoved(Path from, Path to) {
        images.moved(workspace.root().orElse(null), from, to);
    }
}
