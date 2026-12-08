package com.asdrucorp.intellip.presenter;

/**
 * Names of the executors presenters run background work on (beans of {@code app/ExecutorConfiguration}, shut down when
 * the application exits). Tests pass {@code Runnable::run} instead.
 */
public final class Workers {

    /** A virtual thread per task: independent jobs that may run side by side (log tailing, version lists, decoding). */
    public static final String BACKGROUND = "backgroundExecutor";
    /** One thread: git commands, one at a time. */
    public static final String GIT = "gitExecutor";
    /** One thread: project tree listings and file operations, so they never race each other. */
    public static final String PROJECT_FILES = "projectFilesExecutor";
    /** One thread: Find in Files and Go to File. */
    public static final String SEARCH = "searchExecutor";
    /** One thread: the sounds.json view's file listings and previews. */
    public static final String SOUNDS = "soundsExecutor";
    /** One thread: listing and extracting vanilla files. */
    public static final String VANILLA_FILES = "vanillaFilesExecutor";

    private Workers() {
    }
}
