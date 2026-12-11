package com.asdrucorp.intellip.ui.browser;

import com.formdev.flatlaf.FlatClientProperties;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.CefSettings;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.browser.CefMessageRouter;
import org.cef.callback.CefQueryCallback;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefFocusHandlerAdapter;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.cef.handler.CefLoadHandler;
import org.cef.handler.CefLoadHandlerAdapter;
import org.cef.handler.CefMessageRouterHandlerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.UIManager;
import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagLayout;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A web page in an embedded Chromium (JCEF) with the cards around it: a setup card while the engine starts, the page
 * (with a thin strip above it for progress and notices) and a message in place of the page. A script ({@link
 * #setBridge}) is injected into each page after it loads; it talks back through {@code window.cefQuery} with JSON
 * messages that carry a {@code type}. The browser is created on the first {@link #loadPage}, once the engine runs.
 *
 * <p>Views that show a web site (misode, Blockbench) wrap one of these. It only renders and carries messages.
 */
public final class BrowserPane extends JPanel {

    private static final Logger log = LoggerFactory.getLogger(BrowserPane.class);
    private static final String SETUP = "setup";
    private static final String PAGE = "page";
    private static final String MESSAGE = "message";

    private final String name;
    private final CardLayout cards = new CardLayout();
    private final JLabel setupMessage = new JLabel(" ", SwingConstants.CENTER);
    private final JProgressBar setupBar = new JProgressBar(0, 100);
    private final JLabel setupPercent = new JLabel(" ", SwingConstants.CENTER);
    private final JPanel pageHost = new JPanel(new BorderLayout());
    private final JPanel strip = new JPanel(new BorderLayout(8, 0));
    private final JProgressBar stripBar = new JProgressBar(0, 100);
    private final JLabel stripMessage = new JLabel();
    private final JLabel notice = new JLabel();
    private final JLabel message = new JLabel("", SwingConstants.CENTER);

    /** Read on the browser's thread after each page load. */
    private volatile Supplier<String> bridge = () -> null;
    private Consumer<JsonObject> messageHandler = message -> { };
    private Consumer<String> failureHandler = error -> { };
    private CefBrowser browser;
    /** Whether Chromium holds the keyboard; EDT only. */
    private boolean browserFocused;
    /** The Swing component that had the focus before the page took it; EDT only. */
    private Component focusBeforeBrowser;

    /**
     * @param name   the site's name, in logs
     * @param title  the setup card's title ("Setting up misode")
     * @param credit the line under it, crediting the site
     */
    public BrowserPane(String name, String title, String credit) {
        this.name = name;
        setLayout(cards);
        // The browser is a native window: Swing's lightweight popups would open behind it.
        JPopupMenu.setDefaultLightWeightPopupEnabled(false);
        ToolTipManager.sharedInstance().setLightWeightPopupEnabled(false);
        add(createSetupCard(title, credit), SETUP);
        add(createPageCard(), PAGE);
        message.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));
        add(message, MESSAGE);
    }

    private JComponent createSetupCard(String titleText, String creditText) {
        JPanel box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setOpaque(false);
        JLabel title = new JLabel(titleText, SwingConstants.CENTER);
        title.putClientProperty(FlatClientProperties.STYLE_CLASS, "h3");
        JLabel credit = new JLabel(creditText, SwingConstants.CENTER);
        credit.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        credit.setForeground(UIManager.getColor("Label.disabledForeground"));
        setupBar.setPreferredSize(new Dimension(320, 6));
        setupBar.setMaximumSize(new Dimension(320, 6));
        setupPercent.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        for (JComponent component : new JComponent[]{title, credit, setupMessage, setupBar, setupPercent}) {
            component.setAlignmentX(CENTER_ALIGNMENT);
        }
        box.add(title);
        box.add(Box.createVerticalStrut(4));
        box.add(credit);
        box.add(Box.createVerticalStrut(18));
        box.add(setupMessage);
        box.add(Box.createVerticalStrut(8));
        box.add(setupBar);
        box.add(Box.createVerticalStrut(6));
        box.add(setupPercent);
        JPanel card = new JPanel(new GridBagLayout());
        card.add(box);
        return card;
    }

    private JComponent createPageCard() {
        stripBar.setPreferredSize(new Dimension(90, 4));
        stripMessage.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        notice.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        notice.setForeground(UIManager.getColor("Actions.Yellow"));
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        left.setOpaque(false);
        left.add(stripBar);
        left.add(stripMessage);
        strip.add(left, BorderLayout.WEST);
        strip.add(notice, BorderLayout.CENTER);
        strip.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
        strip.setVisible(false);
        JPanel card = new JPanel(new BorderLayout());
        card.add(strip, BorderLayout.NORTH);
        card.add(pageHost, BorderLayout.CENTER);
        return card;
    }

    /** The script injected into each page after it loads; null injects nothing. Called on the browser's thread. */
    public void setBridge(Supplier<String> bridge) {
        this.bridge = bridge;
    }

    /** Receives the page's messages, on the EDT. */
    public void setMessageHandler(Consumer<JsonObject> handler) {
        this.messageHandler = handler;
    }

    /** Receives the error text when a page cannot be loaded, on the EDT. */
    public void setFailureHandler(Consumer<String> handler) {
        this.failureHandler = handler;
    }

    /**
     * Progress of getting the page on screen. Before the first page, the setup card; after it, a thin bar above the
     * page. {@code percent} is 0 to 100, or negative when unknown.
     */
    public void showProgress(String text, int percent) {
        if (browser == null) {
            setupMessage.setText(text);
            setupBar.setIndeterminate(percent < 0);
            setupBar.setValue(Math.max(percent, 0));
            setupPercent.setText(percent < 0 ? " " : percent + "%");
            cards.show(this, SETUP);
            return;
        }
        stripBar.setIndeterminate(percent < 0);
        stripBar.setValue(Math.max(percent, 0));
        stripBar.setVisible(true);
        stripMessage.setText(text);
        updateStrip();
    }

    public void hideProgress() {
        stripBar.setVisible(false);
        stripMessage.setText("");
        updateStrip();
    }

    /** A message in place of the page. */
    public void showMessage(String text) {
        message.setText("<html><div style='text-align:center'>" + escape(text) + "</div></html>");
        cards.show(this, MESSAGE);
    }

    /** A short line above the page; null hides it. */
    public void setNotice(String text) {
        notice.setText(text == null ? "" : text);
        updateStrip();
    }

    private void updateStrip() {
        strip.setVisible(stripBar.isVisible() && !stripMessage.getText().isEmpty() || !notice.getText().isEmpty());
        strip.revalidate();
    }

    /** Shows the page and loads {@code url}, creating the browser the first time. */
    public void loadPage(String url) {
        if (browser == null) {
            createBrowser(url);
        } else {
            browser.loadURL(url);
        }
        cards.show(this, PAGE);
    }

    /** Runs {@code script} in the page; does nothing before the first page. */
    public void execute(String script) {
        if (browser != null) {
            browser.executeJavaScript(script, browser.getURL(), 0);
        }
    }

    /** Follows a theme change for the Swing parts. */
    public void applyTheme() {
        notice.setForeground(UIManager.getColor("Actions.Yellow"));
    }

    private void createBrowser(String url) {
        CefClient client = CefApp.getInstance().createClient();
        CefMessageRouter router = CefMessageRouter.create();
        router.addHandler(new CefMessageRouterHandlerAdapter() {
            @Override
            public boolean onQuery(CefBrowser source, CefFrame frame, long queryId, String request, boolean persistent,
                                   CefQueryCallback callback) {
                callback.success("");
                SwingUtilities.invokeLater(() -> receive(request));
                return true;
            }
        }, true);
        client.addMessageRouter(router);
        client.addLoadHandler(new CefLoadHandlerAdapter() {
            @Override
            public void onLoadEnd(CefBrowser source, CefFrame frame, int httpStatusCode) {
                String script = frame.isMain() ? bridge.get() : null;
                if (script != null) {
                    source.executeJavaScript(script, source.getURL(), 0);
                }
            }

            @Override
            public void onLoadError(CefBrowser source, CefFrame frame, CefLoadHandler.ErrorCode errorCode,
                                    String errorText, String failedUrl) {
                if (frame.isMain() && errorCode != CefLoadHandler.ErrorCode.ERR_ABORTED) {
                    SwingUtilities.invokeLater(() -> failureHandler.accept(errorText));
                }
            }
        });
        client.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
            @Override
            public boolean onBeforePopup(CefBrowser source, CefFrame frame, String target, String targetFrameName) {
                // Links that open a new window (wikis, donations) go to the system browser.
                SwingUtilities.invokeLater(() -> openExternally(target));
                return true;
            }
        });
        client.addDisplayHandler(new CefDisplayHandlerAdapter() {
            @Override
            public boolean onConsoleMessage(CefBrowser source, CefSettings.LogSeverity level, String text,
                                            String sourceUrl, int line) {
                log.debug("{} console: {}", name, text);
                return false;
            }
        });
        client.addFocusHandler(new CefFocusHandlerAdapter() {
            @Override
            public boolean onSetFocus(CefBrowser source, FocusSource focusSource) {
                // Loading a page (a file switch navigates to another generator, the mirror reloads) would give the
                // windowed browser the native keyboard focus behind AWT's back: typing would go to the page while the
                // editor still looks focused. Only the user's own click may focus the page.
                return focusSource == FocusSource.FOCUS_SOURCE_NAVIGATION;
            }

            @Override
            public void onGotFocus(CefBrowser source) {
                SwingUtilities.invokeLater(BrowserPane.this::browserTookFocus);
            }

            @Override
            public void onTakeFocus(CefBrowser source, boolean next) {
                // Tabbing out of the page: CefClient moves the focus to the next Swing component itself.
                SwingUtilities.invokeLater(() -> browserFocused = false);
            }
        });
        browser = client.createBrowser(url, false, false);
        pageHost.add(browser.getUIComponent(), BorderLayout.CENTER);
        pageHost.revalidate();
        Toolkit.getDefaultToolkit().addAWTEventListener(this::returnFocusOnClick, AWTEvent.MOUSE_EVENT_MASK);
    }

    /**
     * The page is a native child window: clicking it gives Chromium the Win32 keyboard focus without telling AWT, whose
     * focus owner stays the editor. Clicking the editor again then changes nothing for AWT, so Chromium keeps the
     * keyboard (and hides the mouse pointer while "typing"). Clearing AWT's focus owner here makes that click a real
     * focus change, which takes the native focus back (the same handshake as JCEF's own sample browser).
     */
    private void browserTookFocus() {
        if (browserFocused) {
            return;
        }
        browserFocused = true;
        KeyboardFocusManager focus = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        Component owner = focus.getFocusOwner();
        if (owner != null && !inBrowser(owner)) {
            focusBeforeBrowser = owner;
        }
        focus.clearGlobalFocusOwner();
    }

    /**
     * A mouse press anywhere outside the page while it holds the keyboard hands the keyboard back to Swing. AWT event
     * listeners run before the component's own listeners, so a text area or tree that focuses itself on click still
     * wins over the fallback to the component that had the focus before the page took it.
     *
     * <p>A press inside the page counts as the page taking the keyboard, even when Chromium's {@code onGotFocus} does
     * not come: otherwise the next press outside would find {@link #browserFocused} false and leave Chromium the
     * keyboard.
     */
    private void returnFocusOnClick(AWTEvent event) {
        if (browser == null || event.getID() != MouseEvent.MOUSE_PRESSED
                || !(event instanceof MouseEvent press) || !(press.getSource() instanceof Component target)) {
            return;
        }
        if (inBrowser(target) || isForwardedFromPage(target)) {
            browserTookFocus();
            return;
        }
        if (!browserFocused) {
            return;
        }
        browserFocused = false;
        browser.setFocus(false);
        Component fallback = focusBeforeBrowser;
        if (fallback != null && fallback.isShowing()
                && SwingUtilities.getWindowAncestor(fallback) == windowOf(target)) {
            fallback.requestFocus();
        } else if (target.isFocusable()) {
            target.requestFocus();
        }
    }

    private boolean inBrowser(Component component) {
        return browser != null && SwingUtilities.isDescendingFrom(component, browser.getUIComponent());
    }

    /**
     * JCEF forwards the page's own mouse events to Swing with the page's root window as their source ({@code
     * CefBrowserWr}). Swing's own presses never have a window as source while a component lies under the mouse
     * (the lightweight dispatcher retargets them), so the source tells them apart. Not the position: JCEF passes
     * native screen coordinates, device pixels on a scaled screen, which miss the page's bounds in user space and
     * took the keyboard away from Blockbench in the middle of a drag.
     */
    private boolean isForwardedFromPage(Component source) {
        // misode and Blockbench share one window but never show at once: only the page on screen can be clicked.
        Component page = browser.getUIComponent();
        return source instanceof Window && page.isShowing() && source == SwingUtilities.getRoot(page);
    }

    private static Window windowOf(Component component) {
        return component instanceof Window window ? window : SwingUtilities.getWindowAncestor(component);
    }

    private void receive(String request) {
        JsonObject received;
        try {
            received = JsonParser.parseString(request).getAsJsonObject();
        } catch (RuntimeException e) {
            log.debug("Ignoring malformed message from {}: {}", name, request);
            return;
        }
        messageHandler.accept(received);
    }

    private static void openExternally(String target) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(target));
            }
        } catch (IOException | IllegalArgumentException e) {
            log.info("Could not open {} in the system browser: {}", target, e.getMessage());
        }
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Reads a bridge script from the class path. */
    public static String readScript(String resource) {
        try (InputStream in = BrowserPane.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException(resource + " is missing");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
