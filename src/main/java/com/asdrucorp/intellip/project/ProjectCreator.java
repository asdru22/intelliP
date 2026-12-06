package com.asdrucorp.intellip.project;

import java.io.IOException;

/** Creates projects on disk. Blocking: call it off the UI thread. */
@FunctionalInterface
public interface ProjectCreator {

    /**
     * Writes the project and runs the optional steps. Throws only if the project itself could not be written;
     * failures of optional steps (git, links) are reported in {@link CreatedProject#warnings()}.
     */
    CreatedProject create(ProjectSpec spec) throws IOException, InterruptedException;
}
