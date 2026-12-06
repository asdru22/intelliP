package com.asdrucorp.intellip.update;

import java.io.IOException;
import java.nio.file.Path;

/** Starts a downloaded installer as its own process, which outlives the IDE; a port so tests never run one. */
@FunctionalInterface
public interface InstallerLauncher {
    void launch(Path installer) throws IOException;
}
