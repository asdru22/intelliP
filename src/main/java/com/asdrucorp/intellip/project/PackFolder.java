package com.asdrucorp.intellip.project;

import java.nio.file.Path;

/** A pack inside a project folder: a sub folder with a {@code pack.mcmeta}. */
public record PackFolder(Path path, Kind kind) {

    public enum Kind {
        DATA("Data pack"), RESOURCE("Resource pack");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public String name() {
        return path.getFileName().toString();
    }
}
