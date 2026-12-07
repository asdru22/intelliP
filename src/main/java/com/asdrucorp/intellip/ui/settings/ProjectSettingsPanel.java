package com.asdrucorp.intellip.ui.settings;

import com.asdrucorp.intellip.presenter.ProjectSettingsView;
import com.asdrucorp.intellip.project.MinecraftWorld;
import com.formdev.flatlaf.FlatClientProperties;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.UIManager;
import java.awt.CardLayout;
import java.awt.FlowLayout;
import java.io.File;
import java.nio.file.Path;
import java.util.List;

/**
 * The Project page of the Settings tab: the open project's Minecraft version, its packs' formats and the test world
 * its packs are linked into. Passive: it shows what {@link ProjectSettingsView} is told and reports each change; the
 * world chooser (Browse…) is its own.
 */
@Component
@Lazy
public final class ProjectSettingsPanel extends JPanel implements ProjectSettingsView {

    private static final String EMPTY = "empty";
    private static final String FORM = "form";

    private final CardLayout cards = new CardLayout();
    private final JLabel title;
    private final JComboBox<String> version = new JComboBox<>();
    private final JCheckBox snapshots = new JCheckBox("Show snapshots");
    private final JPanel packList = column();
    private final JButton updatePacks = new JButton("Update pack.mcmeta");
    private final JComboBox<MinecraftWorld> world = new JComboBox<>();
    private final JPanel linkList = column();
    private final JButton link = new JButton("Link Packs");
    private final JButton unlink = new JButton("Remove Links");
    private final JLabel message = new JLabel(" ");
    /** Stands for "no test world" in the world box. */
    private static final MinecraftWorld NO_WORLD = new MinecraftWorld("None", Path.of(""));
    private String defaultLabel = "Default";
    private boolean updating;
    private Runnable openHandler = () -> { };
    private Listener listener = new Listener() {
        @Override
        public void onVersionSelected(String versionId) {
        }

        @Override
        public void onIncludeSnapshotsChanged(boolean include) {
        }

        @Override
        public void onUpdatePackFormatsRequested() {
        }

        @Override
        public void onWorldSelected(String path) {
        }

        @Override
        public void onLinkRequested() {
        }

        @Override
        public void onUnlinkRequested() {
        }
    };

    public ProjectSettingsPanel() {
        setLayout(cards);
        setOpaque(false);

        SettingsForm empty = new SettingsForm();
        empty.title("Project");
        empty.full(SettingsForm.hint("Open a folder (File | Open Folder…) to see its project settings."), 12);
        add(empty.finish(), EMPTY);

        SettingsForm form = new SettingsForm();
        title = form.title("Project");

        form.section("Minecraft version");
        version.setRenderer(new DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                   boolean selected, boolean focused) {
                super.getListCellRendererComponent(list, value, index, selected, focused);
                if (DEFAULT_VERSION.equals(value)) {
                    setText(defaultLabel);
                }
                return this;
            }
        });
        version.setPrototypeDisplayValue("26.4-pre2 (snapshot)   ");
        version.addActionListener(_ -> {
            if (!updating && version.getSelectedItem() instanceof String selected) {
                listener.onVersionSelected(selected);
            }
        });
        snapshots.addActionListener(_ -> {
            if (!updating) {
                listener.onIncludeSnapshotsChanged(snapshots.isSelected());
            }
        });
        form.field("Version:", version, snapshots);
        form.indented(SettingsForm.hint("Commands, completion and checks follow this version. Kept in"
                + " .intellip/project.json."), 2);

        form.section("Packs");
        form.indented(packList, 0);
        updatePacks.setToolTipText("Write the formats of the chosen version into every pack.mcmeta");
        updatePacks.addActionListener(_ -> listener.onUpdatePackFormatsRequested());
        form.indented(updatePacks, 8);

        form.section("Test world");
        world.setRenderer(new DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                   boolean selected, boolean focused) {
                super.getListCellRendererComponent(list, value, index, selected, focused);
                if (value instanceof MinecraftWorld w) {
                    setText(w == NO_WORLD ? "None" : index < 0 ? w.name()
                            : "<html>" + escape(w.name()) + "&nbsp;&nbsp;<span style='color:gray'>"
                            + escape(w.directory().toString()) + "</span></html>");
                }
                return this;
            }
        });
        world.setPrototypeDisplayValue(new MinecraftWorld("A world with a long name", Path.of("")));
        world.addActionListener(_ -> {
            if (!updating && world.getSelectedItem() instanceof MinecraftWorld selected) {
                listener.onWorldSelected(selected == NO_WORLD ? "" : selected.directory().toString());
            }
        });
        JButton browse = new JButton("Browse…");
        browse.addActionListener(_ -> browseWorld());
        form.field("World:", world, browse);
        form.indented(linkList, 6);
        JPanel linkButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        linkButtons.setOpaque(false);
        link.setToolTipText("Link the packs into the world (data packs) and its game's resourcepacks folder");
        link.addActionListener(_ -> listener.onLinkRequested());
        unlink.setToolTipText("Remove the links; the packs themselves stay");
        unlink.addActionListener(_ -> listener.onUnlinkRequested());
        linkButtons.add(link);
        linkButtons.add(Box.createHorizontalStrut(8));
        linkButtons.add(unlink);
        form.indented(linkButtons, 8);

        form.full(message, 20);
        add(form.finish(), FORM);
        cards.show(this, EMPTY);
    }

    private static JPanel column() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setOpaque(false);
        return panel;
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void browseWorld() {
        Object current = world.getSelectedItem();
        File start = current instanceof MinecraftWorld w && w != NO_WORLD ? w.directory().toFile() : null;
        JFileChooser chooser = new JFileChooser(start);
        chooser.setDialogTitle("Choose a Test World (the folder with level.dat)");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
            listener.onWorldSelected(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    /** Told to show the Settings tab on this page; set by the Settings tab, which holds it. */
    public void setOpenHandler(Runnable handler) {
        this.openHandler = handler;
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void setProject(String name) {
        if (name != null) {
            title.setText("Project: " + name);
        }
        cards.show(this, name == null ? EMPTY : FORM);
    }

    @Override
    public void setVersions(List<String> versionIds, String selected, String defaultLabel, boolean includeSnapshots) {
        updating = true;
        try {
            this.defaultLabel = defaultLabel;
            DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
            model.addElement(DEFAULT_VERSION);
            versionIds.forEach(model::addElement);
            version.setModel(model);
            version.setSelectedItem(selected);
            snapshots.setSelected(includeSnapshots);
        } finally {
            updating = false;
        }
    }

    @Override
    public void setPacks(List<Pack> packs, boolean canUpdate) {
        packList.removeAll();
        if (packs.isEmpty()) {
            packList.add(SettingsForm.hint("No folder of the project has a pack.mcmeta with data/ or assets/ next to it."));
        }
        for (Pack pack : packs) {
            JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 2));
            row.setOpaque(false);
            JLabel name = new JLabel(pack.name());
            name.putClientProperty(FlatClientProperties.STYLE, "font: bold");
            row.add(name);
            row.add(new JLabel("  " + pack.kind() + ", format " + pack.format()));
            if (pack.note() != null) {
                JLabel note = new JLabel("   " + pack.note());
                note.setForeground(UIManager.getColor("Actions.Yellow"));
                row.add(note);
            }
            row.setAlignmentX(LEFT_ALIGNMENT);
            packList.add(row);
        }
        updatePacks.setEnabled(canUpdate);
        packList.revalidate();
        packList.repaint();
    }

    @Override
    public void setWorlds(List<MinecraftWorld> worlds, String selected) {
        updating = true;
        try {
            DefaultComboBoxModel<MinecraftWorld> model = new DefaultComboBoxModel<>();
            model.addElement(NO_WORLD);
            MinecraftWorld chosen = NO_WORLD;
            for (MinecraftWorld each : worlds) {
                model.addElement(each);
                if (!selected.isEmpty() && each.directory().toString().equals(selected)) {
                    chosen = each;
                }
            }
            world.setModel(model);
            world.setSelectedItem(chosen);
        } finally {
            updating = false;
        }
    }

    @Override
    public void setLinks(List<Link> links, boolean canLink, boolean canUnlink) {
        linkList.removeAll();
        if (links.isEmpty()) {
            linkList.add(SettingsForm.hint("Choose a world to link the project's packs into it."));
        }
        for (Link each : links) {
            JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 2));
            row.setOpaque(false);
            JLabel state = new JLabel("   " + each.state());
            state.setForeground(UIManager.getColor(each.linked() ? "Actions.Green" : "Label.disabledForeground"));
            row.add(new JLabel(each.pack() + " → " + each.target()));
            row.add(state);
            row.setAlignmentX(LEFT_ALIGNMENT);
            linkList.add(row);
        }
        link.setEnabled(canLink);
        unlink.setEnabled(canUnlink);
        linkList.revalidate();
        linkList.repaint();
    }

    @Override
    public void setMessage(String text, boolean error) {
        message.setText(text == null || text.isBlank() ? " " : text);
        message.setForeground(UIManager.getColor(error ? "Actions.Red" : "Label.foreground"));
    }

    @Override
    public void showWarning(String title, String message) {
        JOptionPane.showMessageDialog(this, message, title, JOptionPane.WARNING_MESSAGE);
    }

    @Override
    public void open() {
        openHandler.run();
    }
}
