package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.project.MinecraftWorld;

import java.util.List;

/**
 * The passive New Project dialog. Setters replace what is shown without notifying the listener; the view
 * reports every user edit with the complete form.
 */
public interface NewProjectView {

    interface Listener {
        /** Any field changed (typed, picked, browsed). */
        void onFormChanged(NewProjectForm form);

        void onCreateRequested();

        void onCancelRequested();
    }

    void setListener(Listener listener);

    void setForm(NewProjectForm form);

    void setNamespace(String namespace);

    /** Replaces the version choices; {@code selected} may be null for none. */
    void setVersions(List<String> versionIds, String selected);

    /** Worlds found in the Minecraft game directory, offered as test worlds; {@code selected} is a folder path or null. */
    void setWorlds(List<MinecraftWorld> worlds, String selected);

    /** Short status next to the version, e.g. "Data pack 121.0 · resource pack 97.1". */
    void setPackFormatInfo(String text);

    /** Where the project will be created, e.g. "C:\…\Graph Thing". */
    void setProjectPathPreview(String text);

    /** One line per link that will be created; empty to hide. */
    void setLinkPreview(List<String> lines);

    /** The first problem with the form, or {@code null} if there is none. */
    void setValidationMessage(String message);

    void setCreateEnabled(boolean enabled);

    /** While busy, inputs are disabled and {@code message} is shown. */
    void setBusy(boolean busy, String message);

    void showError(String message);

    /** Shows the dialog. May block until it closes (modal). */
    void open();

    void close();
}
