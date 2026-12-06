package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.presenter.GameKeyboard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/**
 * {@link GameKeyboard} on Windows, through user32 with the FFM API (no extra dependency).
 *
 * <p>The game's window is the visible top-level window whose title starts with "Minecraft" and whose class is GLFW's
 * ({@code GLFW30}, before 26.x) or SDL's ({@code SDL_app}, 26.x). Keys are posted to it as {@code WM_KEYDOWN}/{@code
 * WM_KEYUP} with their scancode, which both libraries read, so keyboard layouts do not matter; text goes as
 * {@code WM_CHAR}. SDL drops keys unless its window is the foreground window, so the window is brought forward first
 * and the focus handed back afterwards. Windows allows both because the IDE is the foreground process when the user
 * clicks the button.
 */
public final class Win32GameKeyboard implements GameKeyboard {

    private static final Logger log = LoggerFactory.getLogger(Win32GameKeyboard.class);

    private static final int WM_KEYDOWN = 0x0100;
    private static final int WM_KEYUP = 0x0101;
    private static final int WM_CHAR = 0x0102;
    private static final int MAPVK_VSC_TO_VK = 1;
    private static final int SW_RESTORE = 9;
    private static final int SW_MINIMIZE = 6;
    private static final int SM_XVIRTUALSCREEN = 76;
    private static final int SM_YVIRTUALSCREEN = 77;
    private static final int SM_CXVIRTUALSCREEN = 78;
    private static final int SM_CYVIRTUALSCREEN = 79;
    private static final String ESCAPE = "key.keyboard.escape";
    /** Time for the game to see that it has the focus before keys arrive. */
    private static final long FOCUS_SETTLE_MILLIS = 120;
    /** Time for a screen to close and the game to take the mouse (a few frames, plus a tick). */
    private static final long SCREEN_SETTLE_MILLIS = 150;
    private static final int MAX_ESCAPES = 4;

    /** Set 1 scancodes of the game's key names (the non-extended keys, which is every key a binding is likely to use). */
    private static final Map<String, Integer> SCANCODES = scancodes();

    private final MethodHandle findWindowEx;
    private final MethodHandle getWindowText;
    private final MethodHandle getClassName;
    private final MethodHandle isWindowVisible;
    private final MethodHandle isIconic;
    private final MethodHandle showWindow;
    private final MethodHandle getForegroundWindow;
    private final MethodHandle setForegroundWindow;
    private final MethodHandle postMessage;
    private final MethodHandle mapVirtualKey;
    private final MethodHandle getClipCursor;
    private final MethodHandle getSystemMetrics;

    @SuppressWarnings("restricted") // native access is enabled for the app (pom.xml: spring-boot:run arguments, jar manifest)
    public Win32GameKeyboard() {
        Linker linker = Linker.nativeLinker();
        SymbolLookup user32 = SymbolLookup.libraryLookup("user32", Arena.global());
        findWindowEx = handle(linker, user32, "FindWindowExW", ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS);
        getWindowText = handle(linker, user32, "GetWindowTextW", JAVA_INT, ADDRESS, ADDRESS, JAVA_INT);
        getClassName = handle(linker, user32, "GetClassNameW", JAVA_INT, ADDRESS, ADDRESS, JAVA_INT);
        isWindowVisible = handle(linker, user32, "IsWindowVisible", JAVA_INT, ADDRESS);
        isIconic = handle(linker, user32, "IsIconic", JAVA_INT, ADDRESS);
        showWindow = handle(linker, user32, "ShowWindow", JAVA_INT, ADDRESS, JAVA_INT);
        getForegroundWindow = handle(linker, user32, "GetForegroundWindow", ADDRESS);
        setForegroundWindow = handle(linker, user32, "SetForegroundWindow", JAVA_INT, ADDRESS);
        postMessage = handle(linker, user32, "PostMessageW", JAVA_INT, ADDRESS, JAVA_INT, JAVA_LONG, JAVA_LONG);
        mapVirtualKey = handle(linker, user32, "MapVirtualKeyW", JAVA_INT, JAVA_INT, JAVA_INT);
        getClipCursor = handle(linker, user32, "GetClipCursor", JAVA_INT, ADDRESS);
        getSystemMetrics = handle(linker, user32, "GetSystemMetrics", JAVA_INT, JAVA_INT);
    }

    @Override
    public boolean supported() {
        return true;
    }

    @Override
    public synchronized boolean play(List<Stroke> strokes) {
        long game = findGameWindow();
        if (game == 0) {
            return false;
        }
        long previous = ((MemorySegment) call(getForegroundWindow)).address();
        boolean minimized = (int) call(isIconic, hwnd(game)) != 0;
        if (minimized) {
            call(showWindow, hwnd(game), SW_RESTORE);
        }
        if ((int) call(setForegroundWindow, hwnd(game)) == 0) {
            log.debug("Windows refused to bring the game window forward; sending keys anyway");
        }
        sleep(FOCUS_SETTLE_MILLIS);
        boolean closedScreens = false;
        try {
            for (Stroke stroke : strokes) {
                switch (stroke) {
                    case Stroke.LeaveScreens _ -> closedScreens = leaveScreens(game);
                    case Stroke.RestorePause _ -> {
                        if (closedScreens) {
                            key(game, ESCAPE, true);
                            key(game, ESCAPE, false);
                        }
                    }
                    case Stroke.Press press -> {
                        key(game, press.key(), true);
                        key(game, press.key(), false);
                    }
                    case Stroke.Chord chord -> {
                        key(game, chord.modifier(), true);
                        key(game, chord.key(), true);
                        key(game, chord.key(), false);
                        key(game, chord.modifier(), false);
                    }
                    case Stroke.Type type -> type.text().chars()
                            .forEach(c -> call(postMessage, hwnd(game), WM_CHAR, (long) c, 1L));
                    case Stroke.Wait wait -> sleep(wait.duration().toMillis());
                }
            }
            // Let the game read the last keys before it loses the focus.
            sleep(FOCUS_SETTLE_MILLIS);
        } finally {
            if (minimized) {
                call(showWindow, hwnd(game), SW_MINIMIZE);
            } else if (previous != 0 && previous != game) {
                call(setForegroundWindow, hwnd(previous));
            }
        }
        return true;
    }

    /**
     * Presses Escape until the game holds the mouse, which it does only in play. A screen (pause menu, inventory)
     * closes with one Escape, a sub-screen of the pause menu with two. In play without the mouse (the game does not
     * always take it back when it gets the focus), Escape opens the pause menu and the next one closes it, which
     * takes the mouse.
     *
     * @return whether Escape was pressed
     */
    private boolean leaveScreens(long game) {
        for (int pressed = 0; pressed < MAX_ESCAPES; pressed++) {
            if (holdsMouse()) {
                return pressed > 0;
            }
            key(game, ESCAPE, true);
            key(game, ESCAPE, false);
            sleep(SCREEN_SETTLE_MILLIS);
        }
        if (!holdsMouse()) {
            log.debug("The game still does not hold the mouse after {} Escapes", MAX_ESCAPES);
        }
        return true;
    }

    /**
     * Whether the game has the mouse captured: SDL confines the cursor to a small rectangle at the window's center,
     * GLFW to the window. A free cursor is confined to the whole virtual screen. Comparing with the window instead
     * fails for a maximized window, whose borders stick out past the screen. A GLFW game in full screen on a single
     * monitor confines the cursor to exactly the screen and reads as free: that only costs two extra Escapes.
     */
    private boolean holdsMouse() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment clip = arena.allocate(JAVA_INT, 4);
            call(getClipCursor, clip);
            int[] c = clip.toArray(JAVA_INT);
            int left = (int) call(getSystemMetrics, SM_XVIRTUALSCREEN);
            int top = (int) call(getSystemMetrics, SM_YVIRTUALSCREEN);
            int right = left + (int) call(getSystemMetrics, SM_CXVIRTUALSCREEN);
            int bottom = top + (int) call(getSystemMetrics, SM_CYVIRTUALSCREEN);
            return c[0] > left || c[1] > top || c[2] < right || c[3] < bottom;
        }
    }

    private void key(long game, String name, boolean down) {
        Integer scancode = SCANCODES.get(name);
        if (scancode == null) {
            throw new IllegalArgumentException("Cannot press " + name);
        }
        long virtualKey = (int) call(mapVirtualKey, scancode, MAPVK_VSC_TO_VK);
        long lParam = 1L | ((long) scancode << 16);
        if (!down) {
            lParam |= (1L << 30) | (1L << 31);   // previous state down, transition up
        }
        call(postMessage, hwnd(game), down ? WM_KEYDOWN : WM_KEYUP, virtualKey, lParam);
    }

    private long findGameWindow() {
        long window = 0;
        while ((window = findWindowEx(window)) != 0) {
            if ((int) call(isWindowVisible, hwnd(window)) == 0) {
                continue;
            }
            String title = text(getWindowText, window);
            if (!title.startsWith("Minecraft") || title.contains("Launcher")) {
                continue;
            }
            String windowClass = text(getClassName, window);
            if (windowClass.startsWith("GLFW") || windowClass.startsWith("SDL")) {
                return window;
            }
        }
        return 0;
    }

    /** The next top-level window after {@code after} (0 for the first). */
    private long findWindowEx(long after) {
        return ((MemorySegment) call(findWindowEx, MemorySegment.NULL, hwnd(after), MemorySegment.NULL, MemorySegment.NULL)).address();
    }

    private static String text(MethodHandle getter, long window) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment buffer = arena.allocate(512 * 2);
            call(getter, hwnd(window), buffer, 512);
            return buffer.getString(0, StandardCharsets.UTF_16LE);
        }
    }

    private static MemorySegment hwnd(long address) {
        return MemorySegment.ofAddress(address);
    }

    @SuppressWarnings("restricted") // native access is enabled for the app (pom.xml: spring-boot:run arguments, jar manifest)
    private static MethodHandle handle(Linker linker, SymbolLookup library, String name, MemoryLayout result, MemoryLayout... arguments) {
        MemorySegment address = library.find(name).orElseThrow(() -> new IllegalStateException("user32 has no " + name));
        return linker.downcallHandle(address, FunctionDescriptor.of(result, arguments));
    }

    private static Object call(MethodHandle handle, Object... arguments) {
        try {
            return handle.invokeWithArguments(arguments);
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static Map<String, Integer> scancodes() {
        Map<String, Integer> codes = new HashMap<>();
        String letters = "qwertyuiop";
        for (int i = 0; i < letters.length(); i++) {
            codes.put("key.keyboard." + letters.charAt(i), 0x10 + i);
        }
        letters = "asdfghjkl";
        for (int i = 0; i < letters.length(); i++) {
            codes.put("key.keyboard." + letters.charAt(i), 0x1E + i);
        }
        letters = "zxcvbnm";
        for (int i = 0; i < letters.length(); i++) {
            codes.put("key.keyboard." + letters.charAt(i), 0x2C + i);
        }
        for (int digit = 1; digit <= 9; digit++) {
            codes.put("key.keyboard." + digit, 0x01 + digit);
        }
        codes.put("key.keyboard.0", 0x0B);
        for (int f = 1; f <= 10; f++) {
            codes.put("key.keyboard.f" + f, 0x3A + f);
        }
        codes.put("key.keyboard.f11", 0x57);
        codes.put("key.keyboard.f12", 0x58);
        codes.put("key.keyboard.escape", 0x01);
        codes.put("key.keyboard.minus", 0x0C);
        codes.put("key.keyboard.equal", 0x0D);
        codes.put("key.keyboard.backspace", 0x0E);
        codes.put("key.keyboard.tab", 0x0F);
        codes.put("key.keyboard.left.bracket", 0x1A);
        codes.put("key.keyboard.right.bracket", 0x1B);
        codes.put("key.keyboard.enter", 0x1C);
        codes.put("key.keyboard.left.control", 0x1D);
        codes.put("key.keyboard.semicolon", 0x27);
        codes.put("key.keyboard.apostrophe", 0x28);
        codes.put("key.keyboard.grave.accent", 0x29);
        codes.put("key.keyboard.left.shift", 0x2A);
        codes.put("key.keyboard.backslash", 0x2B);
        codes.put("key.keyboard.comma", 0x33);
        codes.put("key.keyboard.period", 0x34);
        codes.put("key.keyboard.slash", 0x35);
        codes.put("key.keyboard.right.shift", 0x36);
        codes.put("key.keyboard.left.alt", 0x38);
        codes.put("key.keyboard.space", 0x39);
        codes.put("key.keyboard.caps.lock", 0x3A);
        return Map.copyOf(codes);
    }
}
