package com.asdrucorp.intellip.ui.settings;

import com.asdrucorp.intellip.presenter.SettingsView;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.settings.KeyAction;
import com.asdrucorp.intellip.settings.Shortcut;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.Insets;
import java.util.List;

/**
 * The Settings tab, opened from the gear icon at the right of the title bar. Like JetBrains' settings, a list of pages
 * on the left (Appearance &amp; Editor, Keymap, Project) and the chosen page on the right. Passive: it shows the values it
 * is told and reports every change to the listener as the user makes it; there is no Apply button, changes take effect
 * at once. The Project page is its own view ({@link ProjectSettingsPanel}), driven by its own presenter.
 */
@Component
@Lazy
public final class SettingsPanel extends JPanel implements SettingsView {

    private final JComboBox<Theme> theme = new JComboBox<>(new Theme[]{Theme.DARCULA, Theme.INTELLIJ_DARK, Theme.ACCENT_GLASS, Theme.INTELLIJ});
    private final SpinnerNumberModel indentModel = new SpinnerNumberModel(18, 0, 100, 1);
    private final JSpinner treeIndent = new JSpinner(indentModel);
    private final JCheckBox wordWrap = new JCheckBox("Soft-wrap long lines");
    private final JCheckBox misodeMirror = new JCheckBox("Copy project packs into misode");
    private final JButton reset = new JButton("Restore Defaults");
    private final KeymapPanel keymap;
    private final ProjectSettingsPanel project;
    private final JList<Page> pages = new JList<>(Page.values());
    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);
    /** Set while the presenter fills the controls, whose events are not the user's. */
    private boolean updating;
    private Runnable openHandler = () -> { };

    private Listener listener = new Listener() {
        @Override
        public void onThemeChanged(Theme theme) {
        }

        @Override
        public void onTreeIndentChanged(int treeIndent) {
        }

        @Override
        public void onWordWrapChanged(boolean wordWrap) {
        }

        @Override
        public void onMisodeMirrorChanged(boolean misodeMirror) {
        }

        @Override
        public void onResetRequested() {
        }

        @Override
        public List<String> onShortcutProbed(KeyAction action, Shortcut shortcut) {
            return List.of();
        }

        @Override
        public void onShortcutAdded(KeyAction action, Shortcut shortcut, boolean removeConflicts) {
        }

        @Override
        public void onShortcutsRemoved(KeyAction action) {
        }

        @Override
        public void onShortcutReset(KeyAction action) {
        }

        @Override
        public void onKeymapReset() {
        }
    };

    public SettingsPanel(ProjectSettingsPanel project) {
        super(new BorderLayout());
        this.project = project;
        this.keymap = new KeymapPanel(() -> listener);
        project.setOpenHandler(() -> open(Page.PROJECT));
        theme.setRenderer(new DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                   boolean selected, boolean focused) {
                super.getListCellRendererComponent(list, value, index, selected, focused);
                if (value instanceof Theme t) {
                    setText(t.displayName());
                }
                return this;
            }
        });
        theme.addActionListener(_ -> {
            if (!updating && theme.getSelectedItem() instanceof Theme selected) {
                listener.onThemeChanged(selected);
            }
        });
        treeIndent.addChangeListener(_ -> {
            if (!updating) {
                listener.onTreeIndentChanged(((Number) treeIndent.getValue()).intValue());
            }
        });
        ((JSpinner.DefaultEditor) treeIndent.getEditor()).getTextField().setColumns(3);
        wordWrap.addActionListener(_ -> {
            if (!updating) {
                listener.onWordWrapChanged(wordWrap.isSelected());
            }
        });
        misodeMirror.addActionListener(_ -> {
            if (!updating) {
                listener.onMisodeMirrorChanged(misodeMirror.isSelected());
            }
        });
        reset.addActionListener(_ -> listener.onResetRequested());

        content.add(scrolled(generalPage()), Page.GENERAL.name());
        content.add(keymap, Page.KEYMAP.name());
        content.add(scrolled(project), Page.PROJECT.name());

        pages.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        pages.setSelectedIndex(0);
        pages.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                   boolean selected, boolean focused) {
                super.getListCellRendererComponent(list, value, index, selected, false);
                setText(value instanceof Page page ? page.label() : String.valueOf(value));
                setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
                return this;
            }
        });
        pages.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && pages.getSelectedValue() != null) {
                cards.show(content, pages.getSelectedValue().name());
            }
        });
        JScrollPane nav = new JScrollPane(pages);
        nav.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, UIManager.getColor("Component.borderColor")));
        nav.setPreferredSize(new Dimension(200, 0));
        add(nav, BorderLayout.WEST);
        add(content, BorderLayout.CENTER);
    }

    private JPanel generalPage() {
        SettingsForm form = new SettingsForm();
        form.title("Appearance & Editor");
        form.section("Appearance");
        form.field("Theme:", theme, (String) null);
        form.field("Project tree indent:", treeIndent, "pixels per level");
        form.section("Editor");
        form.full(wordWrap, 0);
        JLabel wrapHint = SettingsForm.hint("Long lines wrap at the window's edge instead of scrolling sideways.");
        wrapHint.setBorder(BorderFactory.createEmptyBorder(0, 24, 0, 0));
        form.full(wrapHint, 2);
        form.section("misode");
        form.full(misodeMirror, 0);
        JLabel mirrorHint = SettingsForm.hint(
                "misode's checker and previews then know your own resources. Off removes the copies it holds.");
        mirrorHint.setBorder(BorderFactory.createEmptyBorder(0, 24, 0, 0));
        form.full(mirrorHint, 2);
        GridBagConstraints buttons = form.next();
        buttons.insets = new Insets(24, 0, 0, 0);
        form.add(reset, buttons);
        return form.finish();
    }

    private static JScrollPane scrolled(JPanel page) {
        JPanel holder = new JPanel(new BorderLayout());
        holder.add(page, BorderLayout.WEST);
        JScrollPane scroll = new JScrollPane(holder);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        return scroll;
    }

    /** The Project page, a view of its own. */
    public ProjectSettingsPanel projectPage() {
        return project;
    }

    /** Told to show the Settings tab; set by the frame, which lays it out. */
    public void setOpenHandler(Runnable handler) {
        this.openHandler = handler;
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void showValues(Values values) {
        updating = true;
        try {
            theme.setSelectedItem(values.theme());
            treeIndent.setValue(values.treeIndent());
            wordWrap.setSelected(values.wordWrap());
            misodeMirror.setSelected(values.misodeMirror());
        } finally {
            updating = false;
        }
    }

    @Override
    public void showKeymap(List<KeymapRow> rows) {
        keymap.show(rows);
    }

    @Override
    public void setTreeIndentRange(int min, int max) {
        updating = true;
        try {
            indentModel.setMinimum(min);
            indentModel.setMaximum(max);
        } finally {
            updating = false;
        }
    }

    @Override
    public void open(Page page) {
        openHandler.run();
        pages.setSelectedValue(page, true);
        cards.show(content, page.name());
    }

    @Override
    public boolean requestFocusInWindow() {
        return pages.requestFocusInWindow();
    }
}
