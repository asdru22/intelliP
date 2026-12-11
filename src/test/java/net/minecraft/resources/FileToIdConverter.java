/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.resources;

public final class FileToIdConverter {

    public FileToIdConverter() {
    }

    public FileToIdConverter(String folder, String extension) {
    }

    public static FileToIdConverter json(String folder) {
        return new FileToIdConverter();
    }
}
