package com.asdrucorp.intellip.project;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Links pack folders from the project into Minecraft (a world's {@code datapacks/}, the game's
 * {@code resourcepacks/}) so the game always sees the files being edited.
 *
 * <p>Only real symbolic links work: Minecraft rejects junctions in worlds ("Allowing Junctions is not supported")
 * whatever {@code allowed_symlinks.txt} says. Windows lets only administrators create symbolic links unless
 * Developer Mode is on, so when a direct attempt is refused the links are created by one elevated process, which
 * shows a single UAC prompt for all of them.
 */
public final class PackLinker {

    /** A link to create: {@code link} will point at the {@code target} folder. */
    public record Link(Path link, Path target) {
    }

    public enum Method {
        DIRECT("symbolic link"), ELEVATED("symbolic link, created as administrator");

        private final String label;

        Method(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Creates symbolic links with administrator rights. */
    @FunctionalInterface
    public interface Elevation {
        void createSymbolicLinks(List<Link> links) throws IOException, InterruptedException;
    }

    /** Creates one symbolic link without elevation ({@link Files#createSymbolicLink} in production). */
    @FunctionalInterface
    interface Direct {
        void createSymbolicLink(Path link, Path target) throws IOException;
    }

    private final boolean windows;
    private final Elevation elevation;
    private final Direct direct;

    public PackLinker() {
        this(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"), PackLinker::elevateWithUac);
    }

    public PackLinker(boolean windows, Elevation elevation) {
        this(windows, elevation, Files::createSymbolicLink);
    }

    PackLinker(boolean windows, Elevation elevation, Direct direct) {
        this.windows = windows;
        this.elevation = elevation;
        this.direct = direct;
    }

    /**
     * Creates every link, or none if any path is already taken. Returns {@link Method#ELEVATED} if Windows refused
     * a direct symbolic link and the links had to be created through UAC.
     */
    public Method link(List<Link> links) throws IOException, InterruptedException {
        List<Link> absolute = new ArrayList<>();
        for (Link link : links) {
            if (Files.exists(link.link(), LinkOption.NOFOLLOW_LINKS)) {
                throw new FileAlreadyExistsException(link.link().toString(), null, "already exists");
            }
            absolute.add(new Link(link.link().toAbsolutePath(), link.target().toAbsolutePath().normalize()));
        }
        for (Link link : absolute) {
            Files.createDirectories(link.link().getParent());
        }

        List<Link> remaining = new ArrayList<>(absolute);
        try {
            while (!remaining.isEmpty()) {
                direct.createSymbolicLink(remaining.getFirst().link(), remaining.getFirst().target());
                remaining.removeFirst();
            }
            return Method.DIRECT;
        } catch (IOException | UnsupportedOperationException e) {
            if (!windows) {
                throw e instanceof IOException io ? io : new IOException("Symbolic links are not supported here", e);
            }
        }
        try {
            elevation.createSymbolicLinks(remaining);
        } catch (IOException e) {
            throw new IOException(e.getMessage() + ". Windows only lets administrators create symbolic links"
                    + " unless Developer Mode is on (Settings > System > For developers), and Minecraft does not"
                    + " accept junctions", e);
        }
        return Method.ELEVATED;
    }

    /**
     * Minecraft (1.20+) refuses to load a world or pack folder that contains symbolic links unless their target is
     * listed in {@code <game dir>/allowed_symlinks.txt}. Adds {@code target} as a plain path line, which the game
     * matches as a path prefix. Returns false if the target was already listed.
     */
    public boolean allowSymlinkTarget(Path gameDirectory, Path target) throws IOException {
        Path file = gameDirectory.resolve("allowed_symlinks.txt");
        String entry = target.toAbsolutePath().normalize().toString();
        String existing = Files.isRegularFile(file) ? Files.readString(file) : "";
        List<String> lines = existing.lines().map(String::strip).toList();
        if (lines.contains(entry) || lines.contains("[prefix]" + entry)) {
            return false;
        }
        String separator = existing.isEmpty() || existing.endsWith("\n") ? "" : System.lineSeparator();
        Files.writeString(file, separator + entry + System.lineSeparator(),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        return true;
    }

    /** Runs the {@code New-Item -ItemType SymbolicLink} calls in one elevated PowerShell: one UAC prompt. */
    static void elevateWithUac(List<Link> links) throws IOException, InterruptedException {
        String elevated = links.stream()
                .map(link -> "New-Item -ItemType SymbolicLink -Path %s -Target %s -ErrorAction Stop | Out-Null"
                        .formatted(quote(link.link()), quote(link.target())))
                .collect(Collectors.joining("\n"));
        String script = """
                try {
                %s
                } catch { exit 1 }
                exit 0
                """.formatted(elevated);
        String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
        String launcher = """
                $p = Start-Process -FilePath powershell.exe -Verb RunAs -WindowStyle Hidden -Wait -PassThru `
                    -ArgumentList '-NoProfile','-NonInteractive','-EncodedCommand','%s'
                exit $p.ExitCode
                """.formatted(encoded);
        Process process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", launcher)
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), Charset.defaultCharset()).strip();
        if (!process.waitFor(3, TimeUnit.MINUTES)) {
            process.destroyForcibly();
            throw new IOException("The administrator prompt timed out");
        }
        if (process.exitValue() != 0) {
            throw new IOException(output.contains("canceled") ? "The administrator prompt was declined"
                    : "Creating the symbolic links as administrator failed");
        }
        for (Link link : links) {
            if (!Files.isSymbolicLink(link.link())) {
                throw new IOException("No symbolic link was created at " + link.link());
            }
        }
    }

    /** A PowerShell single-quoted string: only {@code '} needs escaping, by doubling it. */
    private static String quote(Path path) {
        return "'" + path.toString().replace("'", "''") + "'";
    }
}
