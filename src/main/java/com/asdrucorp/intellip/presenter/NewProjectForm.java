package com.asdrucorp.intellip.presenter;

/**
 * What the user entered in the New Project dialog. Plain strings, exactly as typed.
 *
 * @param name             project folder name, also the link name in Minecraft
 * @param location         parent folder of the project
 * @param minecraftVersion selected version id, or blank while the list is loading
 * @param worldPath        test world folder, used only when {@code linkWorld} is set
 */
public record NewProjectForm(String name, String location, String namespace, String description,
                             String minecraftVersion, boolean includeSnapshots, boolean resourcePack, boolean git,
                             boolean linkWorld, String worldPath) {

    public NewProjectForm withNamespace(String value) {
        return new NewProjectForm(name, location, value, description, minecraftVersion, includeSnapshots,
                resourcePack, git, linkWorld, worldPath);
    }

    public NewProjectForm withMinecraftVersion(String value) {
        return new NewProjectForm(name, location, namespace, description, value, includeSnapshots,
                resourcePack, git, linkWorld, worldPath);
    }

    public NewProjectForm withWorldPath(String value) {
        return new NewProjectForm(name, location, namespace, description, minecraftVersion, includeSnapshots,
                resourcePack, git, linkWorld, value);
    }
}
