package com.asdrucorp.intellip.ui;

import com.asdrucorp.intellip.presenter.NewProjectForm;
import com.asdrucorp.intellip.presenter.NewProjectView;
import com.asdrucorp.intellip.project.MinecraftWorld;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JSeparator;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * The New Project dialog, laid out like JetBrains' New Project window. Passive: it reports every edit as a
 * complete {@link NewProjectForm} and shows whatever the presenter pushes. File choosers only fill fields.
 */
public final class NewProjectDialog extends JDialog implements NewProjectView {

    private final JTextField name = new JTextField(28);
    private final JTextField location = new JTextField(28);
    private final JButton browseLocation = new JButton("Browse…");
    private final JLabel pathPreview = hint();
    private final JTextField namespace = new JTextField(28);
    private final JTextField description = new JTextField(28);
    private final JComboBox<String> version = new JComboBox<>();
    private final JCheckBox snapshots = new JCheckBox("Show snapshots");
    private final JLabel packFormatInfo = hint();
    private final JCheckBox resourcePack = new JCheckBox("Create a resource pack next to the data pack");
    private final JCheckBox git = new JCheckBox("Create Git repository");
    private final JCheckBox linkWorld = new JCheckBox("Link the packs into a test world");
    private final JComboBox<MinecraftWorld> world = new JComboBox<>();
    private final JButton browseWorld = new JButton("Browse…");
    private final JLabel linkPreview = hint();
    private final JLabel validation = new JLabel(" ");
    private final JProgressBar progress = new JProgressBar();
    private final JButton create = new JButton("Create");
    private final JButton cancel = new JButton("Cancel");
    private final List<JComponent> inputs = List.of(name, location, browseLocation, namespace, description, version,
            snapshots, resourcePack, git, linkWorld, world, browseWorld);

    private Listener listener;
    private boolean adjusting;
    private boolean busy;

    public NewProjectDialog(Frame owner) {
        super(owner, "New Project", true);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                listener.onCancelRequested();
            }
        });
        getRootPane().registerKeyboardAction(_ -> listener.onCancelRequested(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().setDefaultButton(create);

        namespace.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "e.g. graph_thing");
        description.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Defaults to the project name");
        version.setMaximumRowCount(16);
        world.setMaximumRowCount(16);
        DefaultListCellRenderer worldRenderer = new DefaultListCellRenderer();
        world.setRenderer((list, value, index, selected, focused) -> {
            JLabel label = (JLabel) worldRenderer.getListCellRendererComponent(list, value, index, selected, focused);
            if (value != null) {
                label.setText(value.name());
                label.setToolTipText(value.directory().toString());
            }
            return label;
        });

        JPanel content = new JPanel(new BorderLayout());
        content.add(createForm(), BorderLayout.CENTER);
        content.add(createFooter(), BorderLayout.SOUTH);
        setContentPane(content);
        wireEvents();
        setLinkPreview(List.of());
        updateDependentControls();
    }

    private JPanel createForm() {
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(16, 20, 8, 20));
        Rows rows = new Rows(form);

        rows.field("Name:", name);
        rows.field("Location:", withButton(location, browseLocation));
        rows.hint(pathPreview);

        rows.section("Pack");
        rows.field("Namespace:", namespace);
        rows.field("Description:", description);
        JPanel versionRow = new JPanel(new BorderLayout(8, 0));
        versionRow.setOpaque(false);
        versionRow.add(version, BorderLayout.CENTER);
        versionRow.add(snapshots, BorderLayout.EAST);
        rows.field("Minecraft:", versionRow);
        rows.hint(packFormatInfo);
        rows.check(resourcePack);

        rows.section("Version control");
        rows.check(git);

        rows.section("Test world");
        rows.check(linkWorld);
        rows.field("World:", withButton(world, browseWorld));
        rows.hint(linkPreview);
        rows.filler();
        return form;
    }

    private JPanel createFooter() {
        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Component.borderColor")),
                BorderFactory.createEmptyBorder(10, 20, 10, 20)));
        progress.setIndeterminate(true);
        progress.setPreferredSize(new Dimension(80, 6));
        progress.setVisible(false);
        JPanel status = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        status.setOpaque(false);
        status.add(progress);
        status.add(validation);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(cancel);
        buttons.add(create);
        footer.add(status, BorderLayout.CENTER);
        footer.add(buttons, BorderLayout.EAST);
        return footer;
    }

    private void wireEvents() {
        for (JTextField field : List.of(name, location, namespace, description)) {
            field.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    fireChanged();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    fireChanged();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    fireChanged();
                }
            });
        }
        version.addActionListener(_ -> fireChanged());
        world.addActionListener(_ -> fireChanged());
        for (JCheckBox box : List.of(snapshots, resourcePack, git, linkWorld)) {
            box.addActionListener(_ -> fireChanged());
        }
        browseLocation.addActionListener(_ -> chooseDirectory("Project Location", location.getText())
                .ifPresent(dir -> location.setText(dir.toString())));
        browseWorld.addActionListener(_ -> chooseWorld());
        create.addActionListener(_ -> listener.onCreateRequested());
        cancel.addActionListener(_ -> listener.onCancelRequested());
    }

    private void chooseWorld() {
        MinecraftWorld selected = (MinecraftWorld) world.getSelectedItem();
        String start = selected == null ? "" : selected.directory().getParent().toString();
        chooseDirectory("Test World (the folder that contains level.dat)", start).ifPresent(dir -> {
            DefaultComboBoxModel<MinecraftWorld> model = (DefaultComboBoxModel<MinecraftWorld>) world.getModel();
            MinecraftWorld chosen = null;
            for (int i = 0; i < model.getSize(); i++) {
                if (model.getElementAt(i).directory().equals(dir)) {
                    chosen = model.getElementAt(i);
                }
            }
            if (chosen == null) {
                chosen = new MinecraftWorld(dir.getFileName() == null ? dir.toString() : dir.getFileName().toString(), dir);
                model.addElement(chosen);
            }
            linkWorld.setSelected(true);
            world.setSelectedItem(chosen);
            fireChanged();
        });
    }

    private Optional<Path> chooseDirectory(String title, String start) {
        JFileChooser chooser = new JFileChooser(start.isBlank() ? null : new File(start));
        chooser.setDialogTitle(title);
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION || chooser.getSelectedFile() == null) {
            return Optional.empty();
        }
        return Optional.of(chooser.getSelectedFile().toPath());
    }

    private void fireChanged() {
        updateDependentControls();
        if (!adjusting && listener != null) {
            listener.onFormChanged(readForm());
        }
    }

    private NewProjectForm readForm() {
        MinecraftWorld selectedWorld = (MinecraftWorld) world.getSelectedItem();
        Object selectedVersion = version.getSelectedItem();
        return new NewProjectForm(name.getText(), location.getText(), namespace.getText(), description.getText(),
                selectedVersion == null ? "" : selectedVersion.toString(), snapshots.isSelected(),
                resourcePack.isSelected(), git.isSelected(), linkWorld.isSelected(),
                selectedWorld == null ? "" : selectedWorld.directory().toString());
    }

    /** Enables the world chooser only while linking is on. Pure presentation state. */
    private void updateDependentControls() {
        for (JComponent input : inputs) {
            input.setEnabled(!busy);
        }
        world.setEnabled(!busy && linkWorld.isSelected());
        browseWorld.setEnabled(!busy && linkWorld.isSelected());
        cancel.setEnabled(!busy);
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void setForm(NewProjectForm form) {
        adjusting = true;
        try {
            name.setText(form.name());
            location.setText(form.location());
            namespace.setText(form.namespace());
            description.setText(form.description());
            version.setSelectedItem(form.minecraftVersion().isBlank() ? null : form.minecraftVersion());
            snapshots.setSelected(form.includeSnapshots());
            resourcePack.setSelected(form.resourcePack());
            git.setSelected(form.git());
            linkWorld.setSelected(form.linkWorld());
            selectWorld(form.worldPath());
        } finally {
            adjusting = false;
        }
        updateDependentControls();
    }

    @Override
    public void setNamespace(String value) {
        adjusting = true;
        try {
            namespace.setText(value);
        } finally {
            adjusting = false;
        }
    }

    @Override
    public void setVersions(List<String> versionIds, String selected) {
        adjusting = true;
        try {
            version.setModel(new DefaultComboBoxModel<>(versionIds.toArray(String[]::new)));
            version.setSelectedItem(selected);
        } finally {
            adjusting = false;
        }
    }

    @Override
    public void setWorlds(List<MinecraftWorld> worlds, String selected) {
        adjusting = true;
        try {
            world.setModel(new DefaultComboBoxModel<>(worlds.toArray(MinecraftWorld[]::new)));
            selectWorld(selected);
        } finally {
            adjusting = false;
        }
    }

    private void selectWorld(String path) {
        DefaultComboBoxModel<MinecraftWorld> model = (DefaultComboBoxModel<MinecraftWorld>) world.getModel();
        if (path == null || path.isBlank()) {
            return;
        }
        for (int i = 0; i < model.getSize(); i++) {
            if (model.getElementAt(i).directory().toString().equals(path)) {
                world.setSelectedIndex(i);
                return;
            }
        }
        Path dir = Path.of(path);
        MinecraftWorld custom = new MinecraftWorld(dir.getFileName() == null ? path : dir.getFileName().toString(), dir);
        model.addElement(custom);
        world.setSelectedItem(custom);
    }

    @Override
    public void setPackFormatInfo(String text) {
        packFormatInfo.setText(text);
    }

    @Override
    public void setProjectPathPreview(String text) {
        pathPreview.setText(text.isBlank() ? " " : "Project folder: " + text);
    }

    @Override
    public void setLinkPreview(List<String> lines) {
        // Always two lines tall, so the dialog does not jump while typing.
        List<String> shown = lines.stream().map(NewProjectDialog::escape).toList();
        String first = shown.isEmpty() ? "&nbsp;" : shown.getFirst();
        String second = shown.size() < 2 ? "&nbsp;" : shown.get(1);
        linkPreview.setText("<html>" + first + "<br>" + second + "</html>");
    }

    @Override
    public void setValidationMessage(String message) {
        if (busy) {
            return;
        }
        validation.setText(message == null ? " " : message);
        Color red = UIManager.getColor("Actions.Red");
        validation.setForeground(red == null ? Color.RED : red);
    }

    @Override
    public void setCreateEnabled(boolean enabled) {
        create.setEnabled(enabled && !busy);
    }

    @Override
    public void setBusy(boolean newBusy, String message) {
        busy = newBusy;
        progress.setVisible(newBusy);
        if (newBusy) {
            validation.setText(message);
            validation.setForeground(UIManager.getColor("Label.foreground"));
            create.setEnabled(false);
        }
        updateDependentControls();
    }

    @Override
    public void showError(String message) {
        JOptionPane.showMessageDialog(this, message, "New Project", JOptionPane.ERROR_MESSAGE);
    }

    @Override
    public void open() {
        pack();
        setMinimumSize(getSize());
        setLocationRelativeTo(getOwner());
        name.requestFocusInWindow();
        name.selectAll();
        setVisible(true);
    }

    @Override
    public void close() {
        setVisible(false);
        dispose();
    }

    private static JPanel withButton(JComponent field, JButton button) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setOpaque(false);
        row.add(field, BorderLayout.CENTER);
        row.add(button, BorderLayout.EAST);
        return row;
    }

    private static JLabel hint() {
        JLabel label = new JLabel(" ");
        label.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        label.setForeground(UIManager.getColor("Label.disabledForeground"));
        return label;
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Two-column GridBag rows: label, then a growing component. */
    private static final class Rows {
        private final JPanel panel;
        private int row;

        Rows(JPanel panel) {
            this.panel = panel;
        }

        void field(String label, JComponent component) {
            JLabel text = new JLabel(label);
            text.setLabelFor(component);
            panel.add(text, constraints(0, 1, 0, new Insets(4, 0, 4, 12)));
            panel.add(component, constraints(1, 1, 1, new Insets(4, 0, 4, 0)));
            row++;
        }

        void hint(JComponent component) {
            panel.add(component, constraints(1, 1, 1, new Insets(0, 2, 4, 0)));
            row++;
        }

        void check(JCheckBox box) {
            panel.add(box, constraints(1, 1, 1, new Insets(2, 0, 2, 0)));
            row++;
        }

        void section(String title) {
            JPanel header = new JPanel(new GridBagLayout());
            header.setOpaque(false);
            JLabel label = new JLabel(title);
            label.setFont(label.getFont().deriveFont(Font.BOLD));
            GridBagConstraints c = new GridBagConstraints();
            header.add(label, c);
            c.gridx = 1;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.insets = new Insets(0, 8, 0, 0);
            header.add(new JSeparator(), c);
            panel.add(header, constraints(0, 2, 1, new Insets(14, 0, 4, 0)));
            row++;
        }

        void filler() {
            GridBagConstraints c = constraints(0, 2, 1, new Insets(0, 0, 0, 0));
            c.weighty = 1;
            panel.add(Box.createGlue(), c);
            row++;
        }

        private GridBagConstraints constraints(int x, int width, double weightX, Insets insets) {
            GridBagConstraints c = new GridBagConstraints();
            c.gridx = x;
            c.gridy = row;
            c.gridwidth = width;
            c.weightx = weightX;
            c.anchor = GridBagConstraints.LINE_START;
            c.fill = weightX > 0 ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
            c.insets = insets;
            return c;
        }
    }
}
