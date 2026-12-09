package com.asdrucorp.intellip.minecraft;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.language.GameKnowledge;
import com.asdrucorp.intellip.language.Languages;
import com.asdrucorp.intellip.language.LanguagesProvider;
import com.asdrucorp.intellip.project.GameVersionSelector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.stream.Stream;

/**
 * Owns the active command grammar. It starts with the bundled fallback, then (if enabled) replaces it with
 * the grammar generated from the real Minecraft server jar, publishing {@link MinecraftDataChangedEvent}.
 *
 * <p>This class obtains the version's files (resolve, download, run the data generator, offline fallback to cached
 * reports), queues requests on its worker and publishes events. What the files teach is read by {@link VersionLoader}
 * into a {@link GameKnowledge}.
 *
 * <p>Cache layout: {@code <cacheDir>/<version>/server.jar}, {@code <cacheDir>/<version>/generated/reports/*.json},
 * {@code <cacheDir>/<version>/vanilla-data.txt}, {@code <cacheDir>/<version>/vanilla-json-schema.json}.
 */
@Service
public class MinecraftDataService implements LanguagesProvider, GameVersionSelector {

    /** The name of the single-thread executor bean version loads run on ({@code app/ExecutorConfiguration}). */
    public static final String WORKER = "minecraftDataExecutor";

    private static final Logger log = LoggerFactory.getLogger(MinecraftDataService.class);

    private final IntelliPProperties.Minecraft config;
    private final VersionManifestClient manifest;
    private final DataGeneratorRunner generator;
    private final ApplicationEventPublisher events;
    private final ExecutorService worker;
    private final VersionLoader loader;

    private volatile Languages current;
    /** The version resolved online for the load in progress; null when offline. */
    private volatile VersionManifestClient.VersionInfo resolved;
    /** The version asked for last ({@code latest-release}, {@code 26.3} …); null until the first {@link #select}. */
    private volatile String requested;
    /** The id of the version whose grammar is loaded; null for the bundled grammar. Touched by the worker only. */
    private String loaded;

    /** @param worker one thread, so version loads run one after another (bean {@link #WORKER}) */
    public MinecraftDataService(IntelliPProperties properties, VersionManifestClient manifest,
                                DataGeneratorRunner generator, ApplicationEventPublisher events,
                                @Qualifier(WORKER) ExecutorService worker) {
        this.config = properties.minecraft();
        this.manifest = manifest;
        this.generator = generator;
        this.events = events;
        this.worker = worker;
        this.loader = new VersionLoader(message -> status(message, true));
        this.current = VersionLoader.bundled();
    }

    /** The grammar in use right now. Never null. */
    @Override
    public Languages languages() {
        return current;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!config.autoGenerate()) {
            status("Using bundled grammar (data generation disabled)", false);
        }
    }

    /**
     * Loads the grammar of {@code versionId} ({@code null}: {@code intellip.minecraft.version}) on the worker. Requests
     * run one after another; one that a newer request replaced before it finished publishes nothing, and a version
     * already loaded is not loaded again.
     */
    @Override
    public void select(String versionId) {
        String version = versionId == null || versionId.isBlank() ? config.version() : versionId;
        requested = version;
        if (config.autoGenerate()) {
            worker.submit(() -> generateAndLoad(version));
        }
    }

    private void generateAndLoad(String requestedVersion) {
        if (!requestedVersion.equals(requested)) {
            return;
        }
        try {
            Path reports = obtainReports(requestedVersion);
            Path versionDir = reports.getParent().getParent();
            String version = versionDir.getFileName().toString();
            if (version.equals(loaded)) {
                status("Using the command grammar for Minecraft " + version, false);
                return;
            }
            downloadClientJar(versionDir);
            GameKnowledge game = loader.load(versionDir, reports);
            Languages generated = VersionLoader.languages(VersionLoader.readJson(reports.resolve("commands.json")),
                    game, "Minecraft " + version);
            if (!requestedVersion.equals(requested)) {
                log.info("Minecraft {} loaded, but another version was asked for meanwhile", version);
                return;
            }
            current = generated;
            loaded = version;
            events.publishEvent(new MinecraftDataChangedEvent(generated, version));
            events.publishEvent(new VanillaFilesChangedEvent(VanillaFiles.of(versionDir, version)));
            status("Loaded command grammar for Minecraft " + version, false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("Could not generate Minecraft data for {}, keeping the current grammar", requestedVersion, e);
            status("Cannot load Minecraft " + requestedVersion + ", using " + current.game().description() + ": "
                    + e.getMessage(), false);
        }
    }

    /**
     * Downloads the version's official client jar once, cached as {@code <version dir>/client.jar}: its assets and
     * client code describe resource packs. Nothing happens when turned off ({@code intellip.minecraft.client-jar}),
     * offline before the first download, or the download fails; resource pack support then guesses from folder names
     * alone.
     */
    private void downloadClientJar(Path versionDir) {
        Path jar = versionDir.resolve("client.jar");
        if (Files.isRegularFile(jar)) {
            return;
        }
        VersionManifestClient.VersionInfo version = resolved;
        if (!config.clientJar() || version == null || version.clientJar() == null
                || !version.id().equals(versionDir.getFileName().toString())) {
            return;
        }
        try {
            status("Downloading Minecraft " + version.id() + " client.jar (" + version.clientSize() / (1024 * 1024)
                    + " MB) for resource pack support…", true);
            manifest.downloadClientJar(version, jar);
        } catch (IOException e) {
            log.warn("Cannot download the client jar of {}: resource packs are read from folder names only",
                    version.id(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Returns the {@code reports} directory for {@code requestedVersion}, generating it if needed. Offline, the cached
     * reports of that version, else the newest cached ones.
     */
    private Path obtainReports(String requestedVersion) throws IOException, InterruptedException {
        Path cacheDir = config.resolvedCacheDir();
        VersionManifestClient.VersionInfo version;
        resolved = null;
        try {
            status("Resolving Minecraft version '" + requestedVersion + "'…", true);
            version = manifest.resolve(requestedVersion);
            resolved = version;
        } catch (IOException e) {
            Path exact = cacheDir.resolve(requestedVersion).resolve("generated").resolve("reports");
            Optional<Path> cached = Files.isRegularFile(exact.resolve("commands.json")) ? Optional.of(exact)
                    : newestCachedReports(cacheDir);
            if (cached.isPresent()) {
                log.info("Offline ({}), using cached reports {}", e.getMessage(), cached.get());
                return cached.get();
            }
            throw e;
        }

        Path versionDir = cacheDir.resolve(version.id());
        Path reports = versionDir.resolve("generated").resolve("reports");
        if (Files.isRegularFile(reports.resolve("commands.json"))) {
            return reports;
        }
        if (generator.javaFeatureVersion() < version.javaMajorVersion()) {
            throw new IOException("Minecraft " + version.id() + " needs Java " + version.javaMajorVersion()
                    + ", set intellip.minecraft.java-executable");
        }
        Path serverJar = versionDir.resolve("server.jar");
        if (!Files.isRegularFile(serverJar)) {
            status("Downloading Minecraft " + version.id() + " server.jar (" + version.serverSize() / (1024 * 1024) + " MB)…", true);
            manifest.downloadServerJar(version, serverJar);
        }
        status("Running the Minecraft " + version.id() + " data generator…", true);
        generator.generateReports(serverJar, versionDir.resolve("generated"), versionDir.resolve("work"));
        if (!Files.isRegularFile(reports.resolve("commands.json"))) {
            throw new IOException("Data generator produced no commands.json");
        }
        return reports;
    }

    private static Optional<Path> newestCachedReports(Path cacheDir) throws IOException {
        if (!Files.isDirectory(cacheDir)) {
            return Optional.empty();
        }
        try (Stream<Path> versions = Files.list(cacheDir)) {
            return versions.map(dir -> dir.resolve("generated").resolve("reports"))
                    .filter(dir -> Files.isRegularFile(dir.resolve("commands.json")))
                    .max(Comparator.comparing(MinecraftDataService::lastModified));
        }
    }

    private static long lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path.resolve("commands.json")).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    private void status(String message, boolean busy) {
        log.info(message);
        events.publishEvent(new MinecraftDataStatusEvent(message, busy));
    }
}
