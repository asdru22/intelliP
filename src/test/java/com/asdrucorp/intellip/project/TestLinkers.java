package com.asdrucorp.intellip.project;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.List;

/** Linkers for tests: never show a UAC prompt. */
public final class TestLinkers {

    private TestLinkers() {
    }

    /**
     * Symbolic links where the test machine allows them. Where Windows refuses (no Developer Mode), the "elevated"
     * step creates junctions instead, which Minecraft would reject but which let tests check the files through
     * the link.
     */
    public static PackLinker withoutUac() {
        return new PackLinker(System.getProperty("os.name", "").toLowerCase().contains("win"), TestLinkers::junctions);
    }

    private static void junctions(List<PackLinker.Link> links) throws IOException, InterruptedException {
        for (PackLinker.Link link : links) {
            Process process = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.link().toString(),
                    link.target().toString()).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), Charset.defaultCharset());
            if (process.waitFor() != 0 || !Files.isDirectory(link.link())) {
                throw new IOException("test junction failed: " + output);
            }
        }
    }
}
