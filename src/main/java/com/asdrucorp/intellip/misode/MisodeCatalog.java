package com.asdrucorp.intellip.misode;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Loads misode's generator list ({@code src/config.json} of its repository) once per run, on a background thread. The
 * file is cached; a cache younger than {@code maxAge} is used without asking the network, and an older one is used
 * when the network fails. Without either, there are no generators and the misode mode stays hidden.
 */
public final class MisodeCatalog implements MisodeGeneratorSource {

    /** Fetches a URL's body. */
    @FunctionalInterface
    public interface Fetcher {
        byte[] fetch(URI uri) throws IOException, InterruptedException;
    }

    private static final Logger log = LoggerFactory.getLogger(MisodeCatalog.class);

    private final URI configUrl;
    private final Path cacheFile;
    private final Duration maxAge;
    private final Fetcher fetcher;
    private final Clock clock;
    private CompletableFuture<MisodeGenerators> loaded;

    public MisodeCatalog(URI configUrl, Path cacheFile, Duration maxAge, Fetcher fetcher, Clock clock) {
        this.configUrl = configUrl;
        this.cacheFile = cacheFile;
        this.maxAge = maxAge;
        this.fetcher = fetcher;
        this.clock = clock;
    }

    /** A catalog that fetches over HTTPS. */
    public static MisodeCatalog overHttp(URI configUrl, Path cacheFile) {
        HttpClient http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        Fetcher fetcher = uri -> {
            HttpResponse<byte[]> response = http.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20)).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode() + " for " + uri);
            }
            return response.body();
        };
        return new MisodeCatalog(configUrl, cacheFile, Duration.ofDays(1), fetcher, Clock.systemUTC());
    }

    @Override
    public synchronized CompletableFuture<MisodeGenerators> generators() {
        if (loaded == null) {
            loaded = CompletableFuture.supplyAsync(this::load,
                    command -> Thread.ofPlatform().name("misode-catalog").daemon(true).start(command));
        }
        return loaded;
    }

    /** Blocking: the cached or fetched generator list, or {@link MisodeGenerators#EMPTY}. */
    MisodeGenerators load() {
        try {
            if (Files.isRegularFile(cacheFile)
                    && Files.getLastModifiedTime(cacheFile).toInstant().plus(maxAge).isAfter(clock.instant())) {
                return read(Files.readString(cacheFile, StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException e) {
            log.debug("Ignoring unreadable misode config cache {}", cacheFile, e);
        }
        try {
            String body = new String(fetcher.fetch(configUrl), StandardCharsets.UTF_8);
            MisodeGenerators generators = read(body);
            Files.createDirectories(cacheFile.getParent());
            Path temp = Files.createTempFile(cacheFile.getParent(), "config", ".tmp");
            Files.writeString(temp, body, StandardCharsets.UTF_8);
            Files.move(temp, cacheFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return generators;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException e) {
            log.info("Could not fetch misode's generator list ({}), trying the cache", e.getMessage());
        }
        try {
            if (Files.isRegularFile(cacheFile)) {
                return read(Files.readString(cacheFile, StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Could not read misode config cache {}", cacheFile, e);
        }
        return MisodeGenerators.EMPTY;
    }

    private static MisodeGenerators read(String body) {
        JsonObject config = JsonParser.parseString(body).getAsJsonObject();
        return MisodeGenerators.fromConfig(config);
    }
}
