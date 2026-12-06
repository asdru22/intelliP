package com.asdrucorp.intellip.presenter;

import java.util.List;

/**
 * The passive New Item dialog (Tools → New Item…). Setters replace what is shown without notifying the listener; the
 * view reports every user edit with the complete form.
 */
public interface NewItemView {

    /**
     * What the dialog holds.
     *
     * @param id          the item's id, {@code namespace:path}
     * @param baseItem    the vanilla item it is made of
     * @param translation its default ({@code en_us}) name
     * @param modifiers   loot functions the entry applies last, JSON values separated by commas
     *                    ({@code "ns:item/x"} in 26.x, {@code {"function": "minecraft:reference", "name": …}} before)
     */
    record Form(String id, String baseItem, String translation, String modifiers) {
    }

    interface Listener {
        /** Any field changed. */
        void onFormChanged(Form form);

        /** An item modifier was picked from the list of known ones: add it to the modifiers. */
        void onModifierChosen(String id);

        void onCreateRequested();

        void onCancelRequested();
    }

    void setListener(Listener listener);

    void setForm(Form form);

    /** The base items offered while typing (the game's items). */
    void setBaseItems(List<String> items);

    /** The item modifiers offered for adding (the project's and the game's), as ids. */
    void setModifiers(List<String> modifiers);

    /** The files that will be created or changed, relative to the project, one per line. */
    void setFiles(List<String> files);

    /** The first problem with the form, or {@code null} if there is none. */
    void setValidationMessage(String message);

    void setCreateEnabled(boolean enabled);

    /** Shows the dialog. May block until it closes (modal). */
    void open();

    void close();
}
