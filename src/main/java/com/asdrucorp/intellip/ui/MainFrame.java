package com.asdrucorp.intellip.ui;

import com.asdrucorp.intellip.presenter.BlockbenchView;
import com.asdrucorp.intellip.presenter.ConsoleView;
import com.asdrucorp.intellip.presenter.EditorTabsView;
import com.asdrucorp.intellip.presenter.NewItemView;
import com.asdrucorp.intellip.presenter.StructureCopyView;
import com.asdrucorp.intellip.presenter.GitView;
import com.asdrucorp.intellip.presenter.MainView;
import com.asdrucorp.intellip.presenter.MisodeView;
import com.asdrucorp.intellip.presenter.NewProjectView;
import com.asdrucorp.intellip.presenter.ProjectSettingsView;
import com.asdrucorp.intellip.presenter.ProjectTreeView;
import com.asdrucorp.intellip.presenter.SearchView;
import com.asdrucorp.intellip.presenter.SettingsView;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.presenter.UpdateView;
import com.asdrucorp.intellip.presenter.TranslationView;
import com.asdrucorp.intellip.presenter.SoundsView;
import com.asdrucorp.intellip.presenter.OutlineView;
import com.asdrucorp.intellip.presenter.VanillaView;
import com.asdrucorp.intellip.settings.KeyAction;
import com.asdrucorp.intellip.settings.Keymap;
import com.asdrucorp.intellip.ui.blockbench.BlockbenchPanel;
import com.asdrucorp.intellip.ui.console.ConsolePanel;
import com.asdrucorp.intellip.ui.editor.EditorTabsPanel;
import com.asdrucorp.intellip.ui.explorer.ProjectTreePanel;
import com.asdrucorp.intellip.ui.explorer.OutlinePanel;
import com.asdrucorp.intellip.ui.explorer.VanillaFilesPanel;
import com.asdrucorp.intellip.ui.git.GitPanel;
import com.asdrucorp.intellip.ui.lang.TranslationPanel;
import com.asdrucorp.intellip.ui.sound.SoundsPanel;
import com.asdrucorp.intellip.ui.misode.MisodePanel;
import com.asdrucorp.intellip.ui.search.SearchDialog;
import com.asdrucorp.intellip.ui.settings.SettingsIcons;
import com.asdrucorp.intellip.ui.settings.SettingsPanel;
import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.util.UIScale;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JSeparator;
import javax.swing.JSplitPane;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Image;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.IntStream;

/** The main IDE window. Passive: menu actions go to the presenter, the presenter sets every label. */
@Component
@Lazy
public final class MainFrame extends JFrame implements MainView {

    private final EditorTabsPanel editors;
    private final ProjectTreePanel projectTree;
    private final VanillaFilesPanel vanilla;
    private final OutlinePanel outline;
    /**
     * The left side: the project tree above, below it Vanilla Files or Structure (one at a time, hidden until opened),
     * like stacked JetBrains tool windows.
     */
    private final JSplitPane sidebar;
    private int vanillaHeight = 300;
    private static final String VANILLA_WINDOW = "vanilla";
    private static final String STRUCTURE_WINDOW = "structure";
    private final CardLayout lowerLayout = new CardLayout();
    /** The lower half of the sidebar: Vanilla Files or Structure. */
    private final JPanel lowerWindows = new JPanel(lowerLayout);
    /** The lower tool window that shows, or null. */
    private String lowerShown;
    private final JSplitPane split;
    private final ConsolePanel console;
    private final GitPanel git;
    /** The bottom tool windows (Minecraft Log, Git) as cards: one shows at a time, like in JetBrains IDEs. */
    private final CardLayout toolLayout = new CardLayout();
    private final JPanel toolWindows = new JPanel(toolLayout);
    private static final String LOG_WINDOW = "log";
    private static final String GIT_WINDOW = "git";
    /** The tool window showing, or null while none does. */
    private String shownTool;
    private final JSplitPane consoleSplit;
    /** The project tree, the lower sidebar window, the editor area and the bottom tool windows as panels. */
    private final Island projectIsland;
    private final Island lowerIsland;
    private final Island editorIsland;
    private final Island toolIsland;
    private final JPanel content = new JPanel(new BorderLayout());
    private final JPanel statusBar;
    private final MisodePanel misode;
    private final BlockbenchPanel blockbench;
    /** misode or Blockbench, whichever the open file has, as cards: the browsers never leave the window. */
    private final CardLayout sideCardLayout = new CardLayout();
    private final JPanel sideCards = new JPanel(sideCardLayout);
    private static final String MISODE_CARD = "misode";
    private static final String BLOCKBENCH_CARD = "blockbench";
    /** The editors and the side cards side by side; one of them is hidden in the Text and site-only modes. */
    private final JSplitPane editorSplit;
    /** The modes misode and Blockbench ask for; at most one of them is not Text, as no file has both. */
    private MisodeView.Mode misodeMode = MisodeView.Mode.TEXT;
    private BlockbenchView.Mode blockbenchMode = BlockbenchView.Mode.TEXT;
    /** The layout on screen: which card, side by side, or the site only. */
    private String shownCard = MISODE_CARD;
    private boolean shownSplit;
    private boolean shownOnly;
    /** The translation table of language files, shown instead of {@link #editorSplit} in Table mode. */
    private final TranslationPanel translations;
    private final CardLayout editorCards = new CardLayout();
    private final JPanel editorCardPanel = new JPanel(editorCards);
    private TranslationView.Mode translationMode = TranslationView.Mode.RAW;
    /** The structured view of sounds.json files, shown instead of {@link #editorSplit} in Structured mode. */
    private final SoundsPanel sounds;
    private SoundsView.Mode soundsMode = SoundsView.Mode.RAW;
    private static final String SOUNDS_CARD = "SOUNDS";
    /** The Settings tab's content, shown instead of the editors while its tab is selected. */
    private final SettingsPanel settings;
    private static final String SETTINGS_PAGE = "settings";
    /** The page tab showing (see {@link EditorTabsPanel#openPage}), or null while an editor shows. */
    private String shownPage;
    private final JComponent modeSwitches;
    private double sideShare = 0.5;
    private final JCheckBoxMenuItem projectItem = new JCheckBoxMenuItem("Project", true);
    private final JCheckBoxMenuItem vanillaItem = new JCheckBoxMenuItem("Vanilla Files", false);
    private final JCheckBoxMenuItem structureItem = new JCheckBoxMenuItem("Structure", false);
    private final JCheckBoxMenuItem consoleItem = new JCheckBoxMenuItem("Minecraft Log", false);
    private final JToggleButton consoleButton = new JToggleButton("Minecraft Log");
    private final JCheckBoxMenuItem gitItem = new JCheckBoxMenuItem("Git", false);
    private final JToggleButton gitButton = new JToggleButton("Git");
    private int sidebarWidth = 260;
    private int consoleHeight = 260;
    private final JLabel backgroundStatus = new JLabel();
    private final JProgressBar progress = new JProgressBar();
    private final JLabel problems = new JLabel();
    private final JLabel grammar = new JLabel();
    private final JLabel caret = new JLabel();
    private final JMenu recentMenu = new JMenu("Recent Projects");
    private final JRadioButtonMenuItem darculaItem = new JRadioButtonMenuItem("Darcula");
    private final JRadioButtonMenuItem intellijDarkItem = new JRadioButtonMenuItem("IntelliJ Dark");
    private final JRadioButtonMenuItem accentGlassItem = new JRadioButtonMenuItem("Accent Glass");
    private final JRadioButtonMenuItem intellijItem = new JRadioButtonMenuItem("IntelliJ Light");
    /** The menu items whose accelerator comes from the keymap. */
    private final Map<KeyAction, JMenuItem> keyedItems = new EnumMap<>(KeyAction.class);
    private JButton gear;

    private final UpdateDialogs updates = new UpdateDialogs(this, this::setBackgroundStatus);
    private SearchDialog searchDialog;
    private Listener listener;
    private Theme theme;
    private String projectName;
    private String documentName = "";

    /** The app icon in every bundled size; the OS picks the best one for the title bar, taskbar and Alt+Tab. */
    private static List<Image> appIcons() {
        return IntStream.of(16, 32, 48, 64, 128, 256, 512)
                .mapToObj(size -> MainFrame.class.getResource("/icons/intellip-" + size + ".png"))
                .filter(Objects::nonNull)
                .map(url -> new ImageIcon(url).getImage())
                .toList();
    }

    public MainFrame(EditorTabsPanel editors, ProjectTreePanel projectTree, VanillaFilesPanel vanilla,
                     OutlinePanel outline,
                     ConsolePanel console, GitPanel git, MisodePanel misode, BlockbenchPanel blockbench,
                     TranslationPanel translations, SoundsPanel sounds, SettingsPanel settings) {
        super("intelliP");
        this.editors = editors;
        this.settings = settings;
        this.translations = translations;
        this.sounds = sounds;
        this.projectTree = projectTree;
        this.vanilla = vanilla;
        this.outline = outline;
        this.console = console;
        this.git = git;
        this.misode = misode;
        this.blockbench = blockbench;
        setIconImages(appIcons());
        console.setVisibilityHandlers(() -> setToolWindow(LOG_WINDOW, true), () -> setToolWindow(LOG_WINDOW, false));
        git.setVisibilityHandlers(() -> setToolWindow(GIT_WINDOW, true), () -> setToolWindow(GIT_WINDOW, false));
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (listener != null) {
                    listener.onExitRequested();
                }
            }
        });

        setJMenuBar(createMenuBar());
        sideCards.add(misode, MISODE_CARD);
        sideCards.add(blockbench, BLOCKBENCH_CARD);
        editorSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, editors, sideCards);
        editorSplit.setBorder(BorderFactory.createEmptyBorder());
        editorSplit.setContinuousLayout(true);
        editorSplit.setResizeWeight(0.5);
        sideCards.setVisible(false);
        sideCards.setMinimumSize(new Dimension(200, 0));
        misode.setLayoutHandler(this::showMisodeMode);
        blockbench.setLayoutHandler(this::showBlockbenchMode);
        // The tabs carry no content: the selected tab's editor shows in the split, next to misode.
        translations.setLayoutHandler(this::showTranslationMode);
        sounds.setLayoutHandler(this::showSoundsMode);
        JComponent tabStrip = editors.tabStrip();
        JPanel switches = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        switches.setOpaque(false);
        switches.add(translations.modeSwitch());
        switches.add(sounds.modeSwitch());
        switches.add(misode.modeSwitch());
        switches.add(blockbench.modeSwitch());
        tabStrip.putClientProperty(FlatClientProperties.TABBED_PANE_TRAILING_COMPONENT, switches);
        modeSwitches = switches;
        editorCardPanel.add(editorSplit, TranslationView.Mode.RAW.name());
        editorCardPanel.add(translations, TranslationView.Mode.TABLE.name());
        editorCardPanel.add(sounds, SOUNDS_CARD);
        editorCardPanel.add(settings, SETTINGS_PAGE);
        settings.setOpenHandler(() -> editors.openPage(SETTINGS_PAGE, "Settings", SettingsIcons.gear()));
        // A menu item holds one accelerator: an action's other shortcuts work anywhere in the window.
        keyedItems.forEach((action, item) -> KeyBindings.bindAllButFirst(getRootPane(),
                JComponent.WHEN_IN_FOCUSED_WINDOW, action, item::doClick));
        editors.setPageHandler(this::showPage);
        JPanel editorArea = new JPanel(new BorderLayout());
        editorArea.add(tabStrip, BorderLayout.NORTH);
        editorArea.add(editorCardPanel, BorderLayout.CENTER);

        lowerWindows.add(vanilla, VANILLA_WINDOW);
        lowerWindows.add(outline, STRUCTURE_WINDOW);
        projectIsland = new Island(projectTree);
        lowerIsland = new Island(lowerWindows);
        editorIsland = new Island(editorArea);
        sidebar = new JSplitPane(JSplitPane.VERTICAL_SPLIT, projectIsland, lowerIsland);
        sidebar.setBorder(BorderFactory.createEmptyBorder());
        sidebar.setContinuousLayout(true);
        sidebar.setResizeWeight(1);
        lowerWindows.setMinimumSize(new Dimension(100, 80));
        lowerIsland.setVisible(false);
        split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sidebar, editorIsland);
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setContinuousLayout(true);
        split.setResizeWeight(0);
        split.setDividerLocation(sidebarWidth);

        // The bottom tool windows: hidden until a running game is detected or the user opens one.
        toolWindows.add(console, LOG_WINDOW);
        toolWindows.add(git, GIT_WINDOW);
        toolWindows.setMinimumSize(new Dimension(200, 80));
        toolIsland = new Island(toolWindows);
        consoleSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, split, toolIsland);
        consoleSplit.setBorder(BorderFactory.createEmptyBorder());
        consoleSplit.setContinuousLayout(true);
        consoleSplit.setResizeWeight(1);
        toolIsland.setVisible(false);

        statusBar = createStatusBar();
        content.add(consoleSplit, BorderLayout.CENTER);
        content.add(statusBar, BorderLayout.SOUTH);
        setContentPane(content);
        setMinimumSize(new Dimension(640, 400));
        setSize(1280, 820);
        setLocationRelativeTo(null);
    }

    private JMenuBar createMenuBar() {
        JMenuBar bar = new JMenuBar();

        JMenu file = new JMenu("File");
        file.setMnemonic('F');
        file.add(keyed(new JMenuItem("New Project…"), KeyAction.NEW_PROJECT, () -> listener.onNewProjectRequested()))
                .setMnemonic('P');
        file.add(keyed(new JMenuItem("Open Folder…"), KeyAction.OPEN_FOLDER, () -> listener.onOpenFolderRequested()))
                .setMnemonic('O');
        recentMenu.setMnemonic('R');
        recentMenu.setEnabled(false);
        file.add(recentMenu);
        file.add(keyed(new JMenuItem("Save"), KeyAction.SAVE, () -> listener.onSaveRequested()));
        file.addSeparator();
        file.add(keyed(new JMenuItem("Settings…", SettingsIcons.gear()), KeyAction.SETTINGS,
                () -> listener.onSettingsRequested()));
        file.add(keyed(new JMenuItem("Project Settings…"), KeyAction.PROJECT_SETTINGS,
                () -> listener.onProjectSettingsRequested()));
        file.addSeparator();
        file.add(keyed(new JMenuItem("Exit"), KeyAction.EXIT, () -> listener.onExitRequested()));

        JMenu edit = new JMenu("Edit");
        edit.setMnemonic('E');
        edit.add(keyed(new JMenuItem("Find in Files…"), KeyAction.FIND_IN_FILES, () -> listener.onFindInFilesRequested()));
        edit.add(keyed(new JMenuItem("Go to File…"), KeyAction.GO_TO_FILE, () -> listener.onGoToFileRequested()));
        edit.add(keyed(new JMenuItem("Find Usages"), KeyAction.FIND_USAGES, () -> listener.onFindUsagesRequested()));

        JMenu view = new JMenu("View");
        view.setMnemonic('V');
        JMenu themeMenu = new JMenu("Theme");
        ButtonGroup group = new ButtonGroup();
        group.add(darculaItem);
        group.add(intellijDarkItem);
        group.add(accentGlassItem);
        group.add(intellijItem);
        darculaItem.addActionListener(_ -> listener.onThemeSelected(Theme.DARCULA));
        intellijDarkItem.addActionListener(_ -> listener.onThemeSelected(Theme.INTELLIJ_DARK));
        accentGlassItem.addActionListener(_ -> listener.onThemeSelected(Theme.ACCENT_GLASS));
        intellijItem.addActionListener(_ -> listener.onThemeSelected(Theme.INTELLIJ));
        themeMenu.add(darculaItem);
        themeMenu.add(intellijDarkItem);
        themeMenu.add(accentGlassItem);
        themeMenu.add(intellijItem);
        view.add(keyed(projectItem, KeyAction.TOGGLE_PROJECT, () -> setSidebarVisible(projectItem.isSelected())));
        view.add(keyed(vanillaItem, KeyAction.TOGGLE_VANILLA,
                () -> setLowerWindow(VANILLA_WINDOW, vanillaItem.isSelected())));
        view.add(keyed(structureItem, KeyAction.TOGGLE_STRUCTURE,
                () -> setLowerWindow(STRUCTURE_WINDOW, structureItem.isSelected())));
        view.add(keyed(consoleItem, KeyAction.TOGGLE_LOG, () -> setToolWindow(LOG_WINDOW, consoleItem.isSelected())));
        view.add(keyed(gitItem, KeyAction.TOGGLE_GIT, () -> setToolWindow(GIT_WINDOW, gitItem.isSelected())));
        view.addSeparator();
        view.add(themeMenu);

        JMenu gitMenu = new JMenu("Git");
        gitMenu.setMnemonic('G');
        gitMenu.add(keyed(new JMenuItem("Commit…"), KeyAction.GIT_COMMIT, () -> git.perform(GitPanel.Action.COMMIT)));
        gitMenu.add(keyed(new JMenuItem("Push"), KeyAction.GIT_PUSH, () -> git.perform(GitPanel.Action.PUSH)));
        gitMenu.add(keyed(new JMenuItem("Pull"), KeyAction.GIT_PULL, () -> git.perform(GitPanel.Action.PULL)));
        gitMenu.add(plain("Fetch", () -> git.perform(GitPanel.Action.FETCH)));
        gitMenu.addSeparator();
        gitMenu.add(plain("New Branch…", () -> git.perform(GitPanel.Action.NEW_BRANCH)));
        gitMenu.add(plain("New Release…", () -> git.perform(GitPanel.Action.NEW_RELEASE)));
        gitMenu.add(plain("Set Up Release Workflow", () -> git.perform(GitPanel.Action.SET_UP_WORKFLOW)));
        gitMenu.addSeparator();
        gitMenu.add(plain("Initialize Repository", () -> git.perform(GitPanel.Action.INIT)));
        gitMenu.add(plain("Refresh", () -> git.perform(GitPanel.Action.REFRESH)));

        JMenu tools = new JMenu("Tools");
        tools.setMnemonic('T');
        tools.add(keyed(new JMenuItem("New Item…"), KeyAction.NEW_ITEM, () -> listener.onNewItemRequested()));
        tools.add(keyed(new JMenuItem("Copy Structures from World…"), KeyAction.COPY_STRUCTURES,
                () -> listener.onCopyStructuresRequested()));

        JMenu window = new JMenu("Window");
        window.setMnemonic('W');
        window.add(keyed(new JMenuItem("Close Tab"), KeyAction.CLOSE_TAB, editors::closeSelected));
        window.add(keyed(new JMenuItem("Select Next Tab"), KeyAction.NEXT_TAB, () -> editors.selectAdjacent(1)));
        window.add(keyed(new JMenuItem("Select Previous Tab"), KeyAction.PREVIOUS_TAB, () -> editors.selectAdjacent(-1)));

        JMenu code = new JMenu("Code");
        code.setMnemonic('C');
        JMenuItem completion = new JMenuItem("Basic Completion");
        completion.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, InputEvent.CTRL_DOWN_MASK));
        completion.setEnabled(false);
        JMenuItem comment = new JMenuItem("Comment with Line Comment");
        comment.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_SLASH, InputEvent.CTRL_DOWN_MASK));
        comment.setEnabled(false);
        code.add(completion);
        code.add(comment);

        bar.add(file);
        bar.add(edit);
        bar.add(view);
        bar.add(code);
        bar.add(gitMenu);
        bar.add(tools);
        bar.add(window);
        JMenu help = new JMenu("Help");
        help.setMnemonic('H');
        help.add(updates.checkItem());
        help.add(updates.startupItem());
        bar.add(help);
        // Glue makes the embedded menu bar fill the title bar: what follows sits at the right, next to the window buttons.
        bar.add(Box.createGlue());
        gear = new JButton(SettingsIcons.gear());
        gear.setFocusable(false);
        gear.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        gear.addActionListener(_ -> listener.onSettingsRequested());
        bar.add(gear);
        return bar;
    }

    private static JMenuItem plain(String label, Runnable action) {
        JMenuItem item = new JMenuItem(label);
        item.addActionListener(_ -> action.run());
        return item;
    }

    /** {@code item} running {@code action}, its accelerator taken from the keymap ({@link #applyKeymap}). */
    private <T extends JMenuItem> T keyed(T item, KeyAction key, Runnable action) {
        item.addActionListener(_ -> action.run());
        keyedItems.put(key, item);
        return item;
    }

    private JPanel createStatusBar() {
        JPanel bar = new JPanel(new BorderLayout());

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        consoleButton.setFocusable(false);
        consoleButton.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        consoleButton.addActionListener(_ -> setToolWindow(LOG_WINDOW, consoleButton.isSelected()));
        left.add(consoleButton);
        gitButton.setFocusable(false);
        gitButton.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        gitButton.addActionListener(_ -> setToolWindow(GIT_WINDOW, gitButton.isSelected()));
        left.add(gitButton);
        progress.setIndeterminate(true);
        progress.setPreferredSize(new Dimension(90, 6));
        progress.setVisible(false);
        left.add(progress);
        left.add(backgroundStatus);

        JPanel right = new JPanel();
        right.setOpaque(false);
        right.setLayout(new BoxLayout(right, BoxLayout.X_AXIS));
        right.add(git.branchWidget());
        for (JLabel label : new JLabel[]{problems, grammar, caret}) {
            label.setHorizontalAlignment(SwingConstants.RIGHT);
            right.add(Box.createHorizontalStrut(10));
            right.add(new JSeparator(SwingConstants.VERTICAL) {
                @Override
                public Dimension getMaximumSize() {
                    return new Dimension(1, 14);
                }
            });
            right.add(Box.createHorizontalStrut(10));
            right.add(label);
        }
        right.add(Box.createHorizontalStrut(10));
        right.add(new JLabel("UTF-8"));

        bar.add(left, BorderLayout.CENTER);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public UpdateView updates() {
        return updates;
    }

    @Override
    public EditorTabsView editors() {
        return editors;
    }

    @Override
    public ProjectTreeView projectTree() {
        return projectTree;
    }

    @Override
    public VanillaView vanilla() {
        return vanilla;
    }

    @Override
    public OutlineView outline() {
        return outline;
    }

    @Override
    public ConsoleView console() {
        return console;
    }

    @Override
    public GitView git() {
        return git;
    }

    @Override
    public MisodeView misode() {
        return misode;
    }

    @Override
    public BlockbenchView blockbench() {
        return blockbench;
    }

    @Override
    public TranslationView translations() {
        return translations;
    }

    @Override
    public SoundsView sounds() {
        return sounds;
    }

    @Override
    public SettingsView settings() {
        return settings;
    }

    @Override
    public ProjectSettingsView projectSettings() {
        return settings.projectPage();
    }

    @Override
    public Optional<Path> chooseFolder(String title, Path start) {
        JFileChooser chooser = new JFileChooser(start != null && Files.isDirectory(start) ? start.toFile() : null);
        chooser.setDialogTitle(title);
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION || chooser.getSelectedFile() == null) {
            return Optional.empty();
        }
        return Optional.of(chooser.getSelectedFile().toPath());
    }

    @Override
    public void showWarning(String title, String message) {
        javax.swing.JOptionPane.showMessageDialog(this, message, title, javax.swing.JOptionPane.WARNING_MESSAGE);
    }

    @Override
    public boolean confirm(String title, String message, String confirmLabel) {
        Object[] options = {confirmLabel, "Cancel"};
        return javax.swing.JOptionPane.showOptionDialog(this, message, title, javax.swing.JOptionPane.YES_NO_OPTION,
                javax.swing.JOptionPane.QUESTION_MESSAGE, null, options, options[0]) == 0;
    }

    @Override
    public void focusEditor() {
        editors.showEditor();
        if (translationMode == TranslationView.Mode.TABLE) {
            translations.requestFocusInWindow();
        } else if (soundsMode == SoundsView.Mode.STRUCTURED) {
            sounds.requestFocusInWindow();
        } else {
            editors.requestFocusInWindow();
        }
    }

    /** Shows the translation table instead of the editors (and misode), or the editors again. Presentation only. */
    private void showTranslationMode(TranslationView.Mode mode) {
        if (mode == translationMode) {
            return;
        }
        translationMode = mode;
        if (shownPage == null) {
            editorCards.show(editorCardPanel, editorCard());
            focusEditor();
        }
    }

    /** Shows the structured view of sounds.json instead of the editors (and misode), or the editors again. */
    private void showSoundsMode(SoundsView.Mode mode) {
        if (mode == soundsMode) {
            return;
        }
        soundsMode = mode;
        if (shownPage == null) {
            editorCards.show(editorCardPanel, editorCard());
            focusEditor();
        }
    }

    /**
     * The editor area's card: a language file's table, a sounds.json's structured view, else the editors. Each presenter
     * asks for its raw mode when the open file is not its kind, so at most one of them asks for another.
     */
    private String editorCard() {
        if (translationMode == TranslationView.Mode.TABLE) {
            return TranslationView.Mode.TABLE.name();
        }
        return soundsMode == SoundsView.Mode.STRUCTURED ? SOUNDS_CARD : TranslationView.Mode.RAW.name();
    }

    /** Shows a page tab's content (Settings) instead of the editors, or the editors again for {@code null}. */
    private void showPage(String page) {
        shownPage = page;
        editorCards.show(editorCardPanel, page != null ? page : editorCard());
        modeSwitches.setVisible(page == null);
        if (page != null) {
            settings.requestFocusInWindow();
        }
    }

    private void showMisodeMode(MisodeView.Mode mode) {
        misodeMode = mode;
        layoutEditors();
    }

    private void showBlockbenchMode(BlockbenchView.Mode mode) {
        blockbenchMode = mode;
        layoutEditors();
    }

    /**
     * Lays out the editor area for the modes misode and Blockbench ask for, remembering how wide the side was.
     * Blockbench wins when both ask for more than Text (they never should). Presentation only.
     */
    private void layoutEditors() {
        boolean model = blockbenchMode != BlockbenchView.Mode.TEXT;
        String card = model ? BLOCKBENCH_CARD : MISODE_CARD;
        boolean splitMode = model ? blockbenchMode == BlockbenchView.Mode.SPLIT : misodeMode == MisodeView.Mode.SPLIT;
        boolean only = model ? blockbenchMode == BlockbenchView.Mode.BLOCKBENCH : misodeMode == MisodeView.Mode.MISODE;
        if (card.equals(shownCard) && splitMode == shownSplit && only == shownOnly) {
            return;
        }
        if (shownSplit && editorSplit.getWidth() > 0) {
            sideShare = 1 - (double) editorSplit.getDividerLocation() / editorSplit.getWidth();
        }
        shownCard = card;
        shownSplit = splitMode;
        shownOnly = only;
        sideCardLayout.show(sideCards, card);
        editors.setVisible(!only);
        sideCards.setVisible(splitMode || only);
        if (splitMode) {
            editorSplit.setDividerLocation(1 - sideShare);
        }
        editorSplit.revalidate();
        editorSplit.repaint();
        if (!only) {
            editors.requestFocusInWindow();
        }
    }

    /** Shows or hides the project tree, remembering its width. Presentation only. */
    private void setSidebarVisible(boolean visible) {
        if (visible == projectIsland.isVisible()) {
            return;
        }
        boolean wasShown = sidebar.isVisible();
        projectIsland.setVisible(visible);
        projectItem.setSelected(visible);
        updateSidebar(wasShown);
    }

    /**
     * Shows a lower sidebar tool window ({@link #VANILLA_WINDOW}, {@link #STRUCTURE_WINDOW}) below the project tree in
     * place of the other, or hides it, remembering the height. Presentation only.
     */
    private void setLowerWindow(String card, boolean visible) {
        if (visible ? card.equals(lowerShown) : !card.equals(lowerShown)) {
            syncLowerItems();
            return;
        }
        boolean wasShown = sidebar.isVisible();
        boolean wasOpen = lowerIsland.isVisible();
        if (!visible && projectIsland.isVisible() && sidebar.getHeight() > 0) {
            vanillaHeight = sidebar.getHeight() - sidebar.getDividerLocation();
        }
        lowerShown = visible ? card : null;
        if (visible) {
            lowerLayout.show(lowerWindows, card);
        }
        lowerIsland.setVisible(visible);
        syncLowerItems();
        updateSidebar(wasShown);
        if (visible && !wasOpen && projectIsland.isVisible()) {
            sidebar.setDividerLocation(Math.max(80, sidebar.getHeight() - vanillaHeight));
        }
    }

    private void syncLowerItems() {
        vanillaItem.setSelected(VANILLA_WINDOW.equals(lowerShown));
        structureItem.setSelected(STRUCTURE_WINDOW.equals(lowerShown));
    }

    /** The left side shows while one of its tool windows does, at the width it had. */
    private void updateSidebar(boolean wasShown) {
        boolean shown = projectIsland.isVisible() || lowerIsland.isVisible();
        if (wasShown && !shown) {
            sidebarWidth = split.getDividerLocation();
        }
        sidebar.setVisible(shown);
        if (shown && !wasShown) {
            split.setDividerLocation(sidebarWidth);
        }
        // Revalidate the split, not the sidebar: Swing ignores revalidate() on a component that is hidden,
        // so after hiding the sidebar the editor would keep its old width until something else laid it out.
        split.revalidate();
        split.repaint();
    }

    /**
     * Shows a bottom tool window ({@link #LOG_WINDOW}, {@link #GIT_WINDOW}) in place of the other, or hides it,
     * remembering the height. Presentation only.
     */
    private void setToolWindow(String card, boolean visible) {
        if (visible) {
            boolean wasHidden = !toolIsland.isVisible();
            shownTool = card;
            toolLayout.show(toolWindows, card);
            if (wasHidden) {
                toolIsland.setVisible(true);
                consoleSplit.setDividerLocation(Math.max(120, consoleSplit.getHeight() - consoleHeight));
            }
        } else if (card.equals(shownTool)) {
            consoleHeight = consoleSplit.getHeight() - consoleSplit.getDividerLocation();
            toolIsland.setVisible(false);
            shownTool = null;
        }
        consoleItem.setSelected(LOG_WINDOW.equals(shownTool));
        consoleButton.setSelected(LOG_WINDOW.equals(shownTool));
        gitItem.setSelected(GIT_WINDOW.equals(shownTool));
        gitButton.setSelected(GIT_WINDOW.equals(shownTool));
    }

    @Override
    public void setDocumentName(String name) {
        documentName = name;
        updateTitle();
    }

    @Override
    public void setRecentProjects(List<Path> folders) {
        recentMenu.removeAll();
        for (Path folder : folders) {
            Path name = folder.getFileName();
            JMenuItem item = new JMenuItem(name == null ? folder.toString() : name + "  (" + folder + ")");
            item.addActionListener(_ -> listener.onRecentProjectSelected(folder));
            recentMenu.add(item);
        }
        recentMenu.setEnabled(!folders.isEmpty());
    }

    @Override
    public void setProjectName(String name) {
        projectName = name;
        updateTitle();
    }

    private void updateTitle() {
        String document = documentName == null ? "" : " – " + documentName;
        setTitle(projectName == null ? "intelliP" + document : projectName + document + " – intelliP");
    }

    @Override
    public SearchView search() {
        if (searchDialog == null) {
            searchDialog = new SearchDialog(this);
        }
        return searchDialog;
    }

    @Override
    public NewProjectView createNewProjectView() {
        return new NewProjectDialog(this);
    }

    @Override
    public NewItemView createNewItemView() {
        return new NewItemDialog(this);
    }

    @Override
    public StructureCopyView createStructureCopyView() {
        return new StructureCopyDialog(this);
    }

    @Override
    public void setCaretPosition(int line, int column) {
        caret.setText(line + ":" + column);
    }

    @Override
    public void setGrammarDescription(String description) {
        grammar.setText(description);
    }

    @Override
    public void setBackgroundStatus(String message, boolean busy) {
        backgroundStatus.setText(message);
        progress.setVisible(busy);
    }

    @Override
    public void setProblemCount(int count) {
        problems.setText(count == 0 ? "No problems" : count + (count == 1 ? " problem" : " problems"));
        problems.setForeground(count == 0
                ? UIManager.getColor("Label.foreground")
                : UIManager.getColor("Actions.Red"));
    }

    @Override
    public void applyTheme(Theme newTheme) {
        if (newTheme != FlatLafThemes.current() || theme == null) {
            FlatLafThemes.install(newTheme);
            FlatLaf.updateUI();
        }
        theme = newTheme;
        applyIslands();
        editors.applyTheme(newTheme);
        console.applyTheme(newTheme);
        git.applyTheme(newTheme);
        misode.applyTheme(newTheme);
        blockbench.applyTheme(newTheme);
        translations.applyTheme(newTheme);
        sounds.applyTheme(newTheme);
        if (searchDialog != null) {
            searchDialog.applyTheme(newTheme);
        }
        (switch (newTheme) {
            case INTELLIJ -> intellijItem;
            case INTELLIJ_DARK -> intellijDarkItem;
            case DARCULA -> darculaItem;
            case ACCENT_GLASS -> accentGlassItem;
        }).setSelected(true);
    }

    /**
     * Lays the window out for the installed look and feel: themes that define {@code intelliP.island.canvas} get
     * rounded panels with gaps of canvas between them, the others the flat JetBrains layout.
     */
    private void applyIslands() {
        Color canvas = UIManager.getColor("intelliP.island.canvas");
        int arc = canvas == null ? 0 : UIManager.getInt("intelliP.island.arc");
        int gap = canvas == null ? 0 : UIScale.scale(UIManager.getInt("intelliP.island.gap"));
        Color panel = UIManager.getColor("Panel.background");
        for (Island island : List.of(projectIsland, lowerIsland, editorIsland, toolIsland)) {
            island.setShape(arc, canvas);
        }
        int dividerSize = canvas == null ? UIManager.getInt("SplitPane.dividerSize") : gap;
        for (JSplitPane pane : List.of(sidebar, split, consoleSplit)) {
            pane.setBackground(canvas == null ? UIManager.getColor("SplitPane.background") : canvas);
            pane.setDividerSize(dividerSize);
        }
        content.setBackground(canvas == null ? panel : canvas);
        consoleSplit.setBorder(BorderFactory.createEmptyBorder(0, gap, 0, gap));
        statusBar.setBackground(canvas == null ? panel : canvas);
        statusBar.setBorder(canvas == null
                ? BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Component.borderColor")),
                        BorderFactory.createEmptyBorder(3, 10, 3, 10))
                : BorderFactory.createEmptyBorder(4, 10, 4, 10));
        content.revalidate();
        content.repaint();
    }

    @Override
    public void applyKeymap(Keymap keymap) {
        KeyBindings.apply(keymap);
        keyedItems.forEach((action, item) -> item.setAccelerator(KeyBindings.stroke(action)));
        gear.setToolTipText(KeyBindings.withShortcut("Settings", KeyAction.SETTINGS));
        consoleButton.setToolTipText(KeyBindings.withShortcut("Minecraft Log", KeyAction.TOGGLE_LOG));
        gitButton.setToolTipText(KeyBindings.withShortcut("Git", KeyAction.TOGGLE_GIT));
    }

    @Override
    public void open() {
        setExtendedState(getExtendedState() | MAXIMIZED_BOTH);
        setVisible(true);
        editors.requestFocusInWindow();
    }
}
