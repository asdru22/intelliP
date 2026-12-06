package com.asdrucorp.intellip.ui;

import com.asdrucorp.intellip.settings.KeyAction;
import com.asdrucorp.intellip.settings.Keymap;
import com.asdrucorp.intellip.settings.Shortcut;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * Puts the keymap's shortcuts on the views' keys. A view binds each {@link KeyAction} once, with what it does; when the
 * keymap changes ({@link #apply}, from {@code MainFrame.applyKeymap}), every bound component gets the new keys. The
 * keymap itself comes from the settings presenter: this class only translates it into Swing input maps. EDT only.
 */
public final class KeyBindings {

    /** One action bound on one component. {@code skip} leading shortcuts are left out (a menu accelerator has them). */
    private record Binding(int condition, KeyAction action, String key, int skip) {
    }

    private static final Map<JComponent, List<Binding>> BOUND = new WeakHashMap<>();
    private static final Map<Integer, String> KEY_NAMES = keyNames();
    private static Keymap keymap = Keymap.DEFAULT;

    private KeyBindings() {
    }

    /** Binds {@code action}'s shortcuts on {@code component}'s input map for {@code condition}, now and after changes. */
    public static void bind(JComponent component, int condition, KeyAction action, Runnable handler) {
        bind(component, condition, action, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                handler.run();
            }
        });
    }

    public static void bind(JComponent component, int condition, KeyAction action, Action handler) {
        bind(component, condition, action, handler, 0);
    }

    /** Like {@link #bind}, without the first shortcut: for the keys a menu item's single accelerator cannot hold. */
    public static void bindAllButFirst(JComponent component, int condition, KeyAction action, Runnable handler) {
        bind(component, condition, action, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                handler.run();
            }
        }, 1);
    }

    private static void bind(JComponent component, int condition, KeyAction action, Action handler, int skip) {
        Binding binding = new Binding(condition, action, "intellip." + action.name() + (skip > 0 ? ".more" : ""), skip);
        component.getActionMap().put(binding.key(), handler);
        List<Binding> bindings = BOUND.computeIfAbsent(component, _ -> new ArrayList<>());
        bindings.removeIf(old -> old.key().equals(binding.key()) && old.condition() == condition);
        bindings.add(binding);
        put(component, binding);
    }

    /** Gives every bound component the keys of {@code changed}. */
    public static void apply(Keymap changed) {
        keymap = Objects.requireNonNull(changed);
        BOUND.forEach((component, bindings) -> bindings.forEach(binding -> put(component, binding)));
    }

    private static void put(JComponent component, Binding binding) {
        InputMap map = component.getInputMap(binding.condition());
        KeyStroke[] keys = map.keys();
        if (keys != null) {
            for (KeyStroke key : keys) {
                if (binding.key().equals(map.get(key))) {
                    map.remove(key);
                }
            }
        }
        List<Shortcut> shortcuts = keymap.shortcuts(binding.action());
        for (Shortcut shortcut : shortcuts.subList(Math.min(binding.skip(), shortcuts.size()), shortcuts.size())) {
            KeyStroke stroke = stroke(shortcut);
            if (stroke != null) {
                map.put(stroke, binding.key());
            }
        }
    }

    /** The action's first shortcut, for a menu item's accelerator; null when it has none. */
    public static KeyStroke stroke(KeyAction action) {
        return keymap.shortcuts(action).stream().map(KeyBindings::stroke).filter(Objects::nonNull).findFirst().orElse(null);
    }

    /** {@code text (Ctrl+Alt+S)}, or {@code text} when the action has no shortcut: for tooltips. */
    public static String withShortcut(String text, KeyAction action) {
        List<Shortcut> shortcuts = keymap.shortcuts(action);
        return shortcuts.isEmpty() ? text : text + " (" + shortcuts.getFirst().display() + ")";
    }

    /** The Swing key stroke of {@code shortcut}; null for a key this JDK does not know. */
    public static KeyStroke stroke(Shortcut shortcut) {
        return KeyStroke.getKeyStroke(shortcut.toString());
    }

    /** The shortcut a key press makes, or empty while only modifiers are held. */
    public static Optional<Shortcut> shortcut(KeyEvent event) {
        String name = KEY_NAMES.get(event.getKeyCode());
        if (name == null) {
            return Optional.empty();
        }
        int modifiers = event.getModifiersEx();
        return Optional.of(new Shortcut((modifiers & InputEvent.CTRL_DOWN_MASK) != 0,
                (modifiers & InputEvent.ALT_DOWN_MASK) != 0, (modifiers & InputEvent.SHIFT_DOWN_MASK) != 0,
                (modifiers & InputEvent.META_DOWN_MASK) != 0, name));
    }

    /** Key code to {@code VK_} name without the prefix, for every key but the modifiers. */
    private static Map<Integer, String> keyNames() {
        Map<Integer, String> names = new HashMap<>();
        for (Field field : KeyEvent.class.getFields()) {
            if (field.getName().startsWith("VK_") && Modifier.isStatic(field.getModifiers()) && field.getType() == int.class) {
                try {
                    names.putIfAbsent(field.getInt(null), field.getName().substring(3));
                } catch (IllegalAccessException e) {
                    // Public constants are always readable.
                }
            }
        }
        for (int modifier : new int[]{KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT, KeyEvent.VK_ALT, KeyEvent.VK_META,
                KeyEvent.VK_ALT_GRAPH, KeyEvent.VK_WINDOWS, KeyEvent.VK_CONTEXT_MENU, KeyEvent.VK_UNDEFINED,
                KeyEvent.VK_CAPS_LOCK, KeyEvent.VK_NUM_LOCK}) {
            names.remove(modifier);
        }
        return names;
    }
}
