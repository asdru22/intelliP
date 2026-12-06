package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.project.MinecraftWorld;

import java.util.List;

/**
 * The passive Project page of the Settings tab: the open project's Minecraft version, its packs' formats and the test
 * world its packs are linked into. Setters never notify the listener; the view reports each change the user makes.
 */
public interface ProjectSettingsView {

    /** The choice that stands for "no version of its own": the IDE's default. */
    String DEFAULT_VERSION = "";

    /**
     * One pack of the project.
     *
     * @param name   the pack's folder, relative to the project ({@code datapack})
     * @param kind   "Data pack" or "Resource pack"
     * @param format what its {@code pack.mcmeta} declares, e.g. "88.0", or "unknown"
     * @param note   what the chosen version expects when that differs ("26.4 uses 94.0"), or {@code null}
     */
    record Pack(String name, String kind, String format, String note) {
    }

    /**
     * One link of a pack into the test world.
     *
     * @param pack   the pack's folder name
     * @param target where the link goes
     * @param state  "linked", "not linked", "taken by another folder" …
     * @param linked whether the link exists
     */
    record Link(String pack, String target, String state, boolean linked) {
    }

    interface Listener {
        /** A version was picked; {@link #DEFAULT_VERSION} for the IDE's default. */
        void onVersionSelected(String versionId);

        void onIncludeSnapshotsChanged(boolean include);

        /** Update pack.mcmeta was pressed: write the chosen version's formats into every pack. */
        void onUpdatePackFormatsRequested();

        /** A test world was picked or browsed to (a folder path), or cleared ({@code ""}). */
        void onWorldSelected(String path);

        void onLinkRequested();

        void onUnlinkRequested();
    }

    void setListener(Listener listener);

    /** The open project's name, or {@code null} when no folder is open (the page then only says so). */
    void setProject(String name);

    /**
     * The versions to offer, newest first, after the default choice. {@code defaultLabel} names the default, e.g.
     * "Default (latest-release)"; {@code selected} is a listed id or {@link #DEFAULT_VERSION}.
     */
    void setVersions(List<String> versionIds, String selected, String defaultLabel, boolean includeSnapshots);

    /** The project's packs and their formats; {@code canUpdate} enables Update pack.mcmeta. */
    void setPacks(List<Pack> packs, boolean canUpdate);

    /** Worlds found in the game directory; {@code selected} is a folder path, or {@code ""} for none. */
    void setWorlds(List<MinecraftWorld> worlds, String selected);

    /** Where each pack's link goes in the chosen world, and which buttons work. */
    void setLinks(List<Link> links, boolean canLink, boolean canUnlink);

    /** A one-line status under the page (what the last action did), or {@code null} to clear it. */
    void setMessage(String message, boolean error);

    /** Shows a warning the user must acknowledge; blocks until closed. */
    void showWarning(String title, String message);

    /** Opens the Settings tab on this page. */
    void open();
}
