package com.asdrucorp.intellip.settings;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Every action the user can give a keyboard shortcut, with its default shortcuts. The stored id is the constant's
 * name, so never rename a constant. Actions of one {@link Scope} share where their keys are read: two of them on one
 * shortcut conflict, and so does any action with one of {@link Scope#MAIN_MENU}, whose keys work everywhere.
 */
public enum KeyAction {

    NEW_PROJECT(Scope.MAIN_MENU, "New Project…"),
    OPEN_FOLDER(Scope.MAIN_MENU, "Open Folder…"),
    SAVE(Scope.MAIN_MENU, "Save", "ctrl S"),
    SETTINGS(Scope.MAIN_MENU, "Settings…", "ctrl alt S"),
    PROJECT_SETTINGS(Scope.MAIN_MENU, "Project Settings…", "ctrl alt shift S"),
    NEW_ITEM(Scope.MAIN_MENU, "New Item…"),
    COPY_STRUCTURES(Scope.MAIN_MENU, "Copy Structures from World…"),
    EXIT(Scope.MAIN_MENU, "Exit", "ctrl Q"),
    FIND_IN_FILES(Scope.MAIN_MENU, "Find in Files…", "ctrl shift F"),
    GO_TO_FILE(Scope.MAIN_MENU, "Go to File…", "ctrl shift N"),
    FIND_USAGES(Scope.MAIN_MENU, "Find Usages", "alt F7"),
    TOGGLE_PROJECT(Scope.MAIN_MENU, "Project tool window", "alt 1"),
    TOGGLE_VANILLA(Scope.MAIN_MENU, "Vanilla Files tool window", "alt 2"),
    TOGGLE_STRUCTURE(Scope.MAIN_MENU, "Structure tool window", "alt 7"),
    TOGGLE_LOG(Scope.MAIN_MENU, "Minecraft Log tool window", "alt 4"),
    TOGGLE_GIT(Scope.MAIN_MENU, "Git tool window", "alt 9"),
    GIT_COMMIT(Scope.MAIN_MENU, "Commit…", "ctrl K"),
    GIT_PUSH(Scope.MAIN_MENU, "Push", "ctrl shift K"),
    GIT_PULL(Scope.MAIN_MENU, "Pull", "ctrl T"),
    CLOSE_TAB(Scope.MAIN_MENU, "Close Tab", "ctrl F4"),
    NEXT_TAB(Scope.MAIN_MENU, "Select Next Tab", "alt RIGHT"),
    PREVIOUS_TAB(Scope.MAIN_MENU, "Select Previous Tab", "alt LEFT"),

    FIND(Scope.EDITOR, "Find", "ctrl F"),
    REPLACE(Scope.EDITOR, "Replace", "ctrl R", "ctrl H"),
    FIND_NEXT(Scope.EDITOR, "Find Next", "F3"),
    FIND_PREVIOUS(Scope.EDITOR, "Find Previous", "shift F3"),
    EXTRACT_FUNCTION(Scope.EDITOR, "Extract Function…", "ctrl alt M"),
    REFORMAT(Scope.EDITOR, "Reformat File", "ctrl alt L"),
    COLLAPSE_FOLD(Scope.EDITOR, "Collapse", "ctrl MINUS", "ctrl SUBTRACT"),
    EXPAND_FOLD(Scope.EDITOR, "Expand", "ctrl EQUALS", "ctrl ADD"),
    COLLAPSE_ALL_FOLDS(Scope.EDITOR, "Collapse All", "ctrl shift MINUS", "ctrl shift SUBTRACT"),
    EXPAND_ALL_FOLDS(Scope.EDITOR, "Expand All", "ctrl shift EQUALS", "ctrl shift ADD"),

    TREE_RENAME(Scope.PROJECT_TREE, "Rename…", "F2"),
    TREE_DELETE(Scope.PROJECT_TREE, "Delete", "DELETE"),
    TREE_UNDO(Scope.PROJECT_TREE, "Undo Move or Rename", "ctrl Z"),
    TREE_REDO(Scope.PROJECT_TREE, "Redo Move or Rename", "ctrl Y", "ctrl shift Z"),
    COPY_PATH(Scope.PROJECT_TREE, "Copy Path", "ctrl shift C"),
    COPY_RELATIVE_PATH(Scope.PROJECT_TREE, "Copy Relative Path", "ctrl alt shift C"),

    PENCIL(Scope.IMAGE_EDITOR, "Pencil", "B"),
    ERASER(Scope.IMAGE_EDITOR, "Eraser", "E"),
    FILL(Scope.IMAGE_EDITOR, "Fill", "G"),
    EYEDROPPER(Scope.IMAGE_EDITOR, "Eyedropper", "I"),
    LINE(Scope.IMAGE_EDITOR, "Line", "L"),
    RECTANGLE_SELECT(Scope.IMAGE_EDITOR, "Rectangle select", "M"),
    MAGIC_WAND(Scope.IMAGE_EDITOR, "Magic wand", "W"),
    MOVE(Scope.IMAGE_EDITOR, "Move", "V"),
    SLICE(Scope.IMAGE_EDITOR, "Slice", "S"),
    SWAP_COLORS(Scope.IMAGE_EDITOR, "Swap colors", "X"),
    BRUSH_SMALLER(Scope.IMAGE_EDITOR, "Smaller brush", "OPEN_BRACKET"),
    BRUSH_LARGER(Scope.IMAGE_EDITOR, "Larger brush", "CLOSE_BRACKET"),
    DELETE_SELECTION(Scope.IMAGE_EDITOR, "Delete selection", "DELETE", "BACK_SPACE"),
    UNDO(Scope.IMAGE_EDITOR, "Undo", "ctrl Z"),
    REDO(Scope.IMAGE_EDITOR, "Redo", "ctrl Y", "ctrl shift Z"),
    SELECT_ALL(Scope.IMAGE_EDITOR, "Select all", "ctrl A"),
    DESELECT(Scope.IMAGE_EDITOR, "Deselect", "ctrl D", "ESCAPE"),
    COPY(Scope.IMAGE_EDITOR, "Copy", "ctrl C"),
    CUT(Scope.IMAGE_EDITOR, "Cut", "ctrl X"),
    PASTE(Scope.IMAGE_EDITOR, "Paste", "ctrl V"),

    PLAY_PAUSE(Scope.SOUND_PLAYER, "Play / pause", "SPACE");

    /** Where an action's keys are read. */
    public enum Scope {
        MAIN_MENU("Main menu"), EDITOR("Editor"), PROJECT_TREE("Project tree"), IMAGE_EDITOR("Image editor"),
        SOUND_PLAYER("Sound player");

        private final String label;

        Scope(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private final Scope scope;
    private final String label;
    private final List<Shortcut> defaults;

    KeyAction(Scope scope, String label, String... defaults) {
        this.scope = scope;
        this.label = label;
        this.defaults = Arrays.stream(defaults).map(text -> Shortcut.parse(text).orElseThrow()).toList();
    }

    public Scope scope() {
        return scope;
    }

    /** The action's name, as menus show it. */
    public String label() {
        return label;
    }

    public List<Shortcut> defaults() {
        return defaults;
    }

    /** Whether one shortcut on both actions would be ambiguous. */
    public boolean overlaps(KeyAction other) {
        return scope == other.scope || scope == Scope.MAIN_MENU || other.scope == Scope.MAIN_MENU;
    }

    /** The action stored under {@code id}, if this version knows it. */
    public static Optional<KeyAction> byId(String id) {
        return Arrays.stream(values()).filter(action -> action.name().equals(id)).findFirst();
    }
}
