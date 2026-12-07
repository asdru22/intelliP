package com.asdrucorp.intellip.ui.git;

import com.asdrucorp.intellip.git.GitBranch;
import com.asdrucorp.intellip.git.GitChange;
import com.asdrucorp.intellip.git.GitCommit;
import com.asdrucorp.intellip.git.GitStatus;
import com.asdrucorp.intellip.presenter.GitView;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.ui.editor.EditorTheme;
import com.formdev.flatlaf.FlatClientProperties;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.JToolBar;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The Git tool window at the bottom of the main window: changed files with check boxes and the commit message on the
 * left, the history on the right, like JetBrains' Commit and Git windows side by side. Also owns the status bar's branch
 * widget ({@link #branchWidget}). Passive: shows what the presenter pushes and reports gestures.
 */
@Component
@Lazy
public final class GitPanel extends JPanel implements GitView {

    /** What the Git menu of the main window can ask for; see {@link #perform}. */
    public enum Action {
        COMMIT, PUSH, PULL, FETCH, NEW_BRANCH, NEW_RELEASE, SET_UP_WORKFLOW, INIT, REFRESH
    }

    private static final String MESSAGE_PAGE = "message";
    private static final String READY_PAGE = "ready";

    private final CardLayout pages = new CardLayout();
    private final JPanel pagePanel = new JPanel(pages);
    private final JLabel stateMessage = new JLabel("", SwingConstants.CENTER);
    private final JButton initButton = new JButton("Initialize Repository");
    private final JLabel branchLabel = new JLabel();
    private final JLabel remoteLabel = new JLabel();
    private final JLabel busyLabel = new JLabel();
    private final JButton branchWidget = new JButton(GitIcons.branch());

    private final ChangesModel changes = new ChangesModel();
    private final JTable changesTable = new JTable(changes);
    private final JCheckBox allBox = new JCheckBox();
    private final JLabel changesTitle = new JLabel("Changes");
    private final JTextArea message = new HintTextArea("Commit message", 3, 30);
    private final JButton commitButton = new JButton("Commit");
    private final JButton commitPushButton = new JButton("Commit and Push");
    private final DefaultListModel<GitCommit> history = new DefaultListModel<>();
    private final JList<GitCommit> historyList = new JList<>(history);
    private final List<AbstractButton> actions = new ArrayList<>();

    private List<GitBranch> branches = List.of();

    private State state = State.NO_PROJECT;
    private Theme theme = Theme.DARCULA;
    private Listener listener;
    private Runnable revealHandler = () -> { };
    private Runnable hideHandler = () -> { };

    public GitPanel() {
        super(new BorderLayout());
        add(createHeader(), BorderLayout.NORTH);

        JPanel messagePage = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        messagePage.add(stateMessage, c);
        c.gridy = 1;
        c.insets = new Insets(10, 0, 0, 0);
        initButton.addActionListener(_ -> fire(Listener::onInitRepository));
        messagePage.add(initButton, c);
        pagePanel.add(messagePage, MESSAGE_PAGE);
        pagePanel.add(createReadyPage(), READY_PAGE);
        add(pagePanel, BorderLayout.CENTER);

        branchWidget.setFocusable(false);
        branchWidget.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        branchWidget.setToolTipText("Git branch");
        branchWidget.setVisible(false);
        branchWidget.addActionListener(_ -> showBranchMenu(branchWidget));

        setPreferredSize(new Dimension(800, 260));
        setMinimumSize(new Dimension(200, 80));
        setState(State.NO_PROJECT, "Open a folder to use Git");
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                fire(Listener::onShown);
            }
        });
    }

    private JComponent createHeader() {
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setBorder(BorderFactory.createEmptyBorder(2, 10, 2, 4));
        JPanel left = new JPanel();
        left.setOpaque(false);
        left.setLayout(new BoxLayout(left, BoxLayout.X_AXIS));
        JLabel title = new JLabel("Git");
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        left.add(title);
        left.add(Box.createHorizontalStrut(12));
        branchLabel.setIcon(GitIcons.branch());
        left.add(branchLabel);
        left.add(Box.createHorizontalStrut(12));
        remoteLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        left.add(remoteLabel);
        left.add(Box.createHorizontalStrut(12));
        busyLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        left.add(busyLabel);
        header.add(left, BorderLayout.CENTER);

        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.setOpaque(false);
        toolbar.setBorder(BorderFactory.createEmptyBorder());
        toolbar.add(action(new JButton(GitIcons.refresh()), "Refresh", Listener::onRefresh));
        toolbar.addSeparator();
        toolbar.add(action(new JButton(GitIcons.fetch()), "Fetch", Listener::onFetch));
        toolbar.add(action(new JButton("Pull", GitIcons.pull()), "Pull the upstream branch", Listener::onPull));
        toolbar.add(action(new JButton("Push", GitIcons.push()), "Push the current branch", Listener::onPush));
        toolbar.addSeparator();
        JButton branchButton = new JButton("Branches", GitIcons.branch());
        toolbar.add(action(branchButton, "Check out, create or delete branches", null));
        branchButton.addActionListener(_ -> showBranchMenu(branchButton));
        toolbar.add(action(new JButton("New Release…", GitIcons.tag()),
                "Tag the last commit and push the tag: GitHub Actions zips the packs and publishes the release",
                Listener::onNewRelease));
        toolbar.addSeparator();
        JButton hide = new JButton(GitIcons.hide());
        hide.setToolTipText("Hide");
        hide.setFocusable(false);
        hide.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        hide.addActionListener(_ -> hideHandler.run());
        toolbar.add(hide);
        header.add(toolbar, BorderLayout.EAST);
        return header;
    }

    /** A toolbar button sending {@code gesture} (if any); disabled while Git is busy or the project is no repository. */
    private AbstractButton action(AbstractButton button, String tooltip, Consumer<Listener> gesture) {
        button.setToolTipText(tooltip);
        button.setFocusable(false);
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        if (gesture != null) {
            button.addActionListener(_ -> fire(gesture));
        }
        actions.add(button);
        return button;
    }

    private JComponent createReadyPage() {
        // Changes: a check box per file, the file name coloured by what happened to it, its folder dimmed.
        changesTable.setTableHeader(null);
        changesTable.setShowGrid(false);
        changesTable.setIntercellSpacing(new Dimension(0, 0));
        changesTable.setRowHeight(22);
        changesTable.setFillsViewportHeight(true);
        changesTable.getColumnModel().getColumn(0).setMaxWidth(28);
        changesTable.getColumnModel().getColumn(1).setCellRenderer(new ChangeRenderer());
        changesTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = changesTable.rowAtPoint(e.getPoint());
                if (row >= 0 && SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2
                        && changesTable.columnAtPoint(e.getPoint()) == 1) {
                    GitChange change = changes.rows.get(row);
                    fire(l -> l.onOpenChange(change));
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                popup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                popup(e);
            }

            private void popup(MouseEvent e) {
                if (!e.isPopupTrigger()) {
                    return;
                }
                int row = changesTable.rowAtPoint(e.getPoint());
                if (row >= 0 && !changesTable.isRowSelected(row)) {
                    changesTable.setRowSelectionInterval(row, row);
                }
                showChangeMenu(e);
            }
        });
        allBox.setToolTipText("Check all files");
        allBox.addActionListener(_ -> changes.checkAll(allBox.isSelected()));

        JPanel changesHeader = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        changesHeader.add(allBox);
        changesHeader.add(changesTitle);
        JPanel changesPanel = new JPanel(new BorderLayout());
        changesPanel.add(changesHeader, BorderLayout.NORTH);
        JScrollPane changesScroll = new JScrollPane(changesTable);
        changesScroll.setBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, UIManager.getColor("Component.borderColor")));
        changesPanel.add(changesScroll, BorderLayout.CENTER);

        message.setLineWrap(true);
        message.setWrapStyleWord(true);
        JScrollPane messageScroll = new JScrollPane(message);
        messageScroll.setBorder(BorderFactory.createEmptyBorder());
        messageScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        commitButton.setToolTipText("Commit the checked files");
        commitPushButton.setToolTipText("Commit the checked files, then push the branch");
        commitButton.addActionListener(_ -> commit(false));
        commitPushButton.addActionListener(_ -> commit(true));
        actions.add(commitButton);
        actions.add(commitPushButton);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        buttons.add(commitButton);
        buttons.add(commitPushButton);
        JPanel commitPanel = new JPanel(new BorderLayout());
        commitPanel.add(messageScroll, BorderLayout.CENTER);
        commitPanel.add(buttons, BorderLayout.SOUTH);

        // The message box keeps its three rows; every other pixel goes to the changed files.
        JPanel left = new JPanel(new BorderLayout());
        left.add(changesPanel, BorderLayout.CENTER);
        left.add(commitPanel, BorderLayout.SOUTH);

        historyList.setCellRenderer(new CommitRenderer());
        historyList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JPanel historyPanel = new JPanel(new BorderLayout());
        JLabel historyTitle = new JLabel("History");
        historyTitle.setBorder(BorderFactory.createEmptyBorder(5, 8, 5, 8));
        historyPanel.add(historyTitle, BorderLayout.NORTH);
        JScrollPane historyScroll = new JScrollPane(historyList);
        historyScroll.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Component.borderColor")));
        historyPanel.add(historyScroll, BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, historyPanel);
        split.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Component.borderColor")));
        split.setResizeWeight(0.45);
        split.setContinuousLayout(true);
        return split;
    }

    private void commit(boolean push) {
        List<GitChange> checked = changes.checked();
        String text = message.getText();
        fire(l -> l.onCommit(text, checked, push));
    }

    private void showChangeMenu(MouseEvent e) {
        List<GitChange> selected = new ArrayList<>();
        for (int row : changesTable.getSelectedRows()) {
            selected.add(changes.rows.get(row));
        }
        if (selected.isEmpty()) {
            return;
        }
        JPopupMenu menu = new JPopupMenu();
        GitChange first = selected.getFirst();
        JMenuItem open = new JMenuItem("Open");
        open.setEnabled(first.kind() != GitChange.Kind.DELETED);
        open.addActionListener(_ -> fire(l -> l.onOpenChange(first)));
        menu.add(open);
        JMenuItem diff = new JMenuItem("Show Diff", GitIcons.diff());
        diff.addActionListener(_ -> fire(l -> l.onShowDiff(first)));
        menu.add(diff);
        menu.addSeparator();
        JMenuItem rollback = new JMenuItem("Rollback…", GitIcons.rollback());
        rollback.setEnabled(state == State.READY && busyLabel.getText().isEmpty());
        rollback.addActionListener(_ -> fire(l -> l.onRollback(selected)));
        menu.add(rollback);
        menu.show(e.getComponent(), e.getX(), e.getY());
    }

    /** The branch menu, like the branch popup of JetBrains IDEs: new branch, then local and remote branches. */
    private void showBranchMenu(java.awt.Component invoker) {
        JPopupMenu menu = new JPopupMenu();
        boolean ready = state == State.READY && busyLabel.getText().isEmpty();
        JMenuItem create = new JMenuItem("New Branch…");
        create.setEnabled(ready);
        create.addActionListener(_ -> fire(Listener::onNewBranch));
        menu.add(create);
        addBranchSection(menu, "Local Branches", branches.stream().filter(b -> !b.remote()).toList(), ready);
        addBranchSection(menu, "Remote Branches", branches.stream().filter(GitBranch::remote).toList(), ready);
        menu.show(invoker, 0, invoker == branchWidget ? -menu.getPreferredSize().height : invoker.getHeight());
    }

    private void addBranchSection(JPopupMenu menu, String title, List<GitBranch> section, boolean ready) {
        if (section.isEmpty()) {
            return;
        }
        menu.addSeparator();
        JLabel label = new JLabel(title);
        label.setForeground(UIManager.getColor("Label.disabledForeground"));
        label.setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));
        menu.add(label);
        for (GitBranch branch : section) {
            String text = branch.upstream() == null ? branch.name() : branch.name() + "  →  " + branch.upstream();
            if (branch.remote()) {
                JMenuItem item = new JMenuItem(text, GitIcons.branch());
                item.setEnabled(ready);
                item.setToolTipText("Check out as a local branch");
                item.addActionListener(_ -> fire(l -> l.onBranchSelected(branch)));
                menu.add(item);
                continue;
            }
            JMenu item = new JMenu(text);
            item.setIcon(GitIcons.branch());
            if (branch.current()) {
                item.setFont(item.getFont().deriveFont(Font.BOLD));
            }
            JMenuItem checkout = new JMenuItem("Checkout");
            checkout.setEnabled(ready && !branch.current());
            checkout.addActionListener(_ -> fire(l -> l.onBranchSelected(branch)));
            JMenuItem delete = new JMenuItem("Delete…");
            delete.setEnabled(ready && !branch.current());
            delete.addActionListener(_ -> fire(l -> l.onDeleteBranch(branch)));
            item.add(checkout);
            item.add(delete);
            menu.add(item);
        }
    }

    private void fire(Consumer<Listener> gesture) {
        if (listener != null) {
            gesture.accept(listener);
        }
    }

    /** Runs a Git menu entry of the main window. */
    public void perform(Action action) {
        switch (action) {
            case COMMIT -> {
                revealHandler.run();
                message.requestFocusInWindow();
            }
            case PUSH -> fire(Listener::onPush);
            case PULL -> fire(Listener::onPull);
            case FETCH -> fire(Listener::onFetch);
            case NEW_BRANCH -> fire(Listener::onNewBranch);
            case NEW_RELEASE -> fire(Listener::onNewRelease);
            case SET_UP_WORKFLOW -> fire(Listener::onSetUpWorkflow);
            case INIT -> fire(Listener::onInitRepository);
            case REFRESH -> fire(Listener::onRefresh);
        }
    }

    /** The status bar's branch widget: the current branch, opening the branch menu. */
    public JComponent branchWidget() {
        return branchWidget;
    }

    /** What revealing this panel and the Hide button do: the main window owns the split this panel sits in. */
    public void setVisibilityHandlers(Runnable reveal, Runnable hide) {
        this.revealHandler = reveal;
        this.hideHandler = hide;
    }

    public void applyTheme(Theme newTheme) {
        theme = newTheme;
        message.setFont(EditorTheme.editorFont().deriveFont(13f));
        remoteLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        busyLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        repaint();
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void setState(State newState, String text) {
        state = newState;
        if (newState == State.READY) {
            pages.show(pagePanel, READY_PAGE);
        } else {
            stateMessage.setText(text);
            initButton.setVisible(newState == State.NOT_REPOSITORY);
            pages.show(pagePanel, MESSAGE_PAGE);
            branchLabel.setText("");
            remoteLabel.setText("");
            branchWidget.setVisible(false);
            changes.setRows(List.of());
            history.clear();
            branches = List.of();
        }
        updateActions();
    }

    @Override
    public void setStatus(GitStatus newStatus) {
        String branch = newStatus.branch() != null ? newStatus.branch()
                : newStatus.head() != null ? "detached at " + newStatus.head() : "no commits yet";
        StringBuilder text = new StringBuilder(branch);
        if (newStatus.ahead() > 0) {
            text.append("  ↑").append(newStatus.ahead());
        }
        if (newStatus.behind() > 0) {
            text.append("  ↓").append(newStatus.behind());
        }
        if (newStatus.merging()) {
            text.append("  (merging)");
        }
        branchLabel.setText(text.toString());
        branchLabel.setToolTipText(newStatus.upstream() == null ? "No upstream branch" : "Tracks " + newStatus.upstream());
        branchWidget.setText(text.toString());
        branchWidget.setVisible(true);
        changes.setRows(newStatus.changes());
        int count = newStatus.changes().size();
        changesTitle.setText(count == 0 ? "No changes" : "Changes  " + count + (count == 1 ? " file" : " files"));
        allBox.setSelected(!changes.rows.isEmpty() && changes.checked().size() == changes.rows.size());
    }

    @Override
    public void setBranches(List<GitBranch> newBranches) {
        branches = List.copyOf(newBranches);
    }

    @Override
    public void setHistory(List<GitCommit> commits) {
        history.clear();
        commits.forEach(history::addElement);
    }

    @Override
    public void setRemote(String url) {
        remoteLabel.setText(url == null ? "no remote" : url);
    }

    @Override
    public void setBusy(String task) {
        busyLabel.setText(task == null ? "" : task + "…");
        updateActions();
    }

    private void updateActions() {
        boolean enabled = state == State.READY && busyLabel.getText().isEmpty();
        actions.forEach(button -> button.setEnabled(enabled));
        initButton.setEnabled(busyLabel.getText().isEmpty());
    }

    @Override
    public void clearCommitMessage() {
        message.setText("");
    }

    @Override
    public Optional<String> askText(String title, String text, String initial) {
        Object answer = JOptionPane.showInputDialog(window(), text, title, JOptionPane.PLAIN_MESSAGE, null, null, initial);
        return Optional.ofNullable(answer).map(Object::toString);
    }

    @Override
    public Optional<Release> askRelease(String suggestedTag, String lastTag) {
        JTextField tag = new JTextField(suggestedTag, 24);
        JTextArea notes = new HintTextArea("What changed (the release notes)", 6, 40);
        notes.setLineWrap(true);
        notes.setWrapStyleWord(true);
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(0, 0, 6, 8);
        form.add(new JLabel("Tag:"), c);
        c.gridx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        form.add(tag, c);
        c.gridx = 0;
        c.gridy = 1;
        c.gridwidth = 2;
        JLabel hint = new JLabel(lastTag == null ? "The first release." : "Last release: " + lastTag);
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        form.add(hint, c);
        c.gridy = 2;
        form.add(new JLabel("Notes:"), c);
        c.gridy = 3;
        c.fill = GridBagConstraints.BOTH;
        c.weighty = 1;
        form.add(new JScrollPane(notes), c);
        c.gridy = 4;
        c.weighty = 0;
        JLabel how = new JLabel("<html>The last commit is tagged and the tag pushed. GitHub Actions then zips<br>"
                + "the data and resource packs and attaches them to a new release.</html>");
        how.setForeground(UIManager.getColor("Label.disabledForeground"));
        form.add(how, c);
        Object[] options = {"Release", "Cancel"};
        int answer = JOptionPane.showOptionDialog(window(), form, "New Release", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (answer != 0 || tag.getText().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new Release(tag.getText().strip(), notes.getText().strip()));
    }

    @Override
    public boolean confirm(String title, String text, String confirmLabel) {
        Object[] options = {confirmLabel, "Cancel"};
        return JOptionPane.showOptionDialog(window(), text, title, JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, options, options[0]) == 0;
    }

    @Override
    public void showError(String title, String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setColumns(50);
        area.setRows(Math.clamp(text.lines().count(), 1, 12));
        JOptionPane.showMessageDialog(window(), area, title, JOptionPane.ERROR_MESSAGE);
    }

    @Override
    public void showDiff(String title, String diff) {
        JTextPane pane = new JTextPane();
        pane.setEditable(false);
        pane.setFont(EditorTheme.editorFont().deriveFont(13f));
        EditorTheme.ConsoleColors colors = EditorTheme.consoleColors(theme);
        pane.setBackground(colors.background());
        pane.setForeground(colors.foreground());
        StyledDocument document = pane.getStyledDocument();
        Color added = dark() ? new Color(0x629755) : new Color(0x067D17);
        Color removed = dark() ? new Color(0xD5756C) : new Color(0xC7222D);
        try {
            for (String line : diff.split("\n", -1)) {
                SimpleAttributeSet style = new SimpleAttributeSet();
                if (line.startsWith("+") && !line.startsWith("+++")) {
                    StyleConstants.setForeground(style, added);
                } else if (line.startsWith("-") && !line.startsWith("---")) {
                    StyleConstants.setForeground(style, removed);
                } else if (line.startsWith("@@")) {
                    StyleConstants.setForeground(style, colors.link());
                } else if (!line.startsWith(" ")) {
                    StyleConstants.setForeground(style, colors.dim());
                }
                document.insertString(document.getLength(), line + "\n", style);
            }
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        }
        pane.setCaretPosition(0);
        JDialog dialog = new JDialog(window(), "Diff: " + title);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.add(new JScrollPane(pane));
        dialog.setSize(900, 600);
        dialog.setLocationRelativeTo(window());
        dialog.setVisible(true);
    }

    private Window window() {
        return SwingUtilities.getWindowAncestor(this);
    }

    private boolean dark() {
        return theme != Theme.INTELLIJ;
    }

    /** The color JetBrains IDEs give a file of {@code kind} in the changes list. */
    private Color kindColor(GitChange.Kind kind) {
        return GitIcons.changeColor(kind, dark());
    }

    /** The changed files with a check box each. Checked paths stay checked across refreshes; new files start checked. */
    private final class ChangesModel extends AbstractTableModel {
        private List<GitChange> rows = List.of();
        private final Set<String> unchecked = new HashSet<>();

        void setRows(List<GitChange> newRows) {
            Set<String> paths = new HashSet<>();
            newRows.forEach(row -> paths.add(row.path()));
            unchecked.retainAll(paths);
            rows = List.copyOf(newRows);
            fireTableDataChanged();
        }

        List<GitChange> checked() {
            return rows.stream().filter(row -> !unchecked.contains(row.path())).toList();
        }

        void checkAll(boolean check) {
            unchecked.clear();
            if (!check) {
                rows.forEach(row -> unchecked.add(row.path()));
            }
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return column == 0 ? Boolean.class : GitChange.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == 0;
        }

        @Override
        public Object getValueAt(int row, int column) {
            GitChange change = rows.get(row);
            return column == 0 ? !unchecked.contains(change.path()) : change;
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            String path = rows.get(row).path();
            if (Boolean.TRUE.equals(value)) {
                unchecked.remove(path);
            } else {
                unchecked.add(path);
            }
            fireTableCellUpdated(row, column);
            allBox.setSelected(unchecked.isEmpty() && !rows.isEmpty());
        }
    }

    private final class ChangeRenderer extends DefaultTableCellRenderer {
        @Override
        public java.awt.Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                                boolean focused, int row, int column) {
            super.getTableCellRendererComponent(table, "", selected, false, row, column);
            GitChange change = (GitChange) value;
            Color dim = UIManager.getColor("Label.disabledForeground");
            String folder = change.folder();
            String extra = change.originalPath() != null ? "  ← " + change.originalPath() : folder.isEmpty() ? "" : "  " + folder;
            setText("<html><span style='color:" + hex(selected ? getForeground() : kindColor(change.kind())) + "'>"
                    + escape(change.name()) + "</span><span style='color:" + hex(dim) + "'>"
                    + escape(extra).replace("  ", "&nbsp;&nbsp;")
                    + "</span></html>");
            setToolTipText(change.kind().name().charAt(0) + change.kind().name().substring(1).toLowerCase() + ": "
                    + change.path());
            return this;
        }
    }

    private final class CommitRenderer extends DefaultListCellRenderer {
        @Override
        public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                               boolean selected, boolean focused) {
            super.getListCellRendererComponent(list, "", index, selected, focused);
            GitCommit commit = (GitCommit) value;
            Color dim = UIManager.getColor("Label.disabledForeground");
            Color refColor = dark() ? new Color(0xBBB529) : new Color(0x808000);
            String refs = commit.refs().isEmpty() ? "" : "<span style='color:" + hex(refColor) + "'>"
                    + escape(commit.refs().replace("HEAD -> ", "")) + "</span>&nbsp; ";
            setText("<html>" + refs + escape(commit.subject()) + "&nbsp;&nbsp;<span style='color:" + hex(dim) + "'>"
                    + escape(commit.author()) + ", " + escape(commit.date()) + " · " + commit.hash() + "</span></html>");
            setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));
            return this;
        }
    }

    private static String hex(Color color) {
        return String.format("#%06X", color.getRGB() & 0xFFFFFF);
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** A text area that shows a dimmed hint while empty (FlatLaf only paints placeholders in one-line fields). */
    private static final class HintTextArea extends JTextArea {
        private final String hint;

        HintTextArea(String hint, int rows, int columns) {
            super(rows, columns);
            this.hint = hint;
            getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    repaint();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    repaint();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    repaint();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (getDocument().getLength() > 0) {
                return;
            }
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                Color color = UIManager.getColor("TextField.placeholderForeground");
                g.setColor(color != null ? color : Color.GRAY);
                g.setFont(getFont());
                Insets insets = getInsets();
                g.drawString(hint, insets.left, insets.top + g.getFontMetrics().getAscent());
            } finally {
                g.dispose();
            }
        }
    }
}
