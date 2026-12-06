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
     */
    record Form(String id, String baseItem, String translation) {
    }

    interface Listener {
        /** Any field changed. */
        void onFormChanged(Form form);

        void onCreateRequested();

        void onCancelRequested();
    }

    void setListener(Listener listener);

    void setForm(Form form);

    /** The base items offered while typing (the game's items). */
    void setBaseItems(List<String> items);

    /** The files that will be created or changed, relative to the project, one per line. */
    void setFiles(List<String> files);

    /** The first problem with the form, or {@code null} if there is none. */
    void setValidationMessage(String message);

    void setCreateEnabled(boolean enabled);

    /** Shows the dialog. May block until it closes (modal). */
    void open();

    void close();
}
