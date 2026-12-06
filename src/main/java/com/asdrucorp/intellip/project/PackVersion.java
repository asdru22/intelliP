package com.asdrucorp.intellip.project;

/**
 * A pack format number. Since Minecraft 1.21.9 formats have a minor part ({@code 88.0}); older versions
 * use a single integer, represented here with {@code minor = 0}.
 */
public record PackVersion(int major, int minor) {

    public PackVersion {
        if (major < 0 || minor < 0) {
            throw new IllegalArgumentException("Pack format must not be negative: " + major + "." + minor);
        }
    }

    public static PackVersion of(int major) {
        return new PackVersion(major, 0);
    }

    @Override
    public String toString() {
        return major + "." + minor;
    }
}
