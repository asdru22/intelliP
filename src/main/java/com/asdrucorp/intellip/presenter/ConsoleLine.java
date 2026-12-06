package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.gamelog.LogCategory;

import java.util.List;

/**
 * One log entry as the console shows it.
 *
 * @param time     the time of day, e.g. {@code 03:05:51}; empty if the log line had none
 * @param source   thread and level, e.g. {@code Server thread/ERROR}; empty if the log line had none
 * @param text     the message, followed by its detail lines on lines of their own ({@code \n}); stack frames are left out
 * @param category decides the color
 * @param links    the parts of {@code text} that open a file of the project, in order
 */
public record ConsoleLine(String time, String source, String text, LogCategory category, List<Link> links) {

    public ConsoleLine {
        links = List.copyOf(links);
    }

    /**
     * A reference to a data pack file of the open project.
     *
     * @param start    offset in {@link #text} where it starts
     * @param end      offset in {@link #text} where it ends (exclusive)
     * @param target   the id as written, e.g. {@code my_pack:load}
     * @param dataPath the file relative to a pack's {@code data/} folder, e.g. {@code my_pack/function/load.mcfunction}
     * @param line     the 1-based line to show, or 0 for the top
     */
    public record Link(int start, int end, String target, String dataPath, int line) {
    }
}
