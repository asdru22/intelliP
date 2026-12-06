package com.asdrucorp.intellip.minecraft;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Talks to Mojang's public launcher metadata (piston-meta) to resolve versions and download server jars. */
@Component
public class VersionManifestClient {

    static final URI MANIFEST = URI.create("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json");

    /**
     * What the IDE needs to know about one game version.
     *
     * @param clientJar the official client jar, or null when the version has none; its assets and client code describe
     *                  resource packs
     */
    public record VersionInfo(String id, URI serverJar, String serverSha1, long serverSize, int javaMajorVersion,
                              URI clientJar, String clientSha1, long clientSize) {

    }

    /** One entry of the version manifest. {@code type} is {@code release}, {@code snapshot}, {@code old_beta} … */
    public record ManifestEntry(String id, String type, Instant releaseTime, URI url) {
    }

    /** The version manifest, newest version first. */
    public record Manifest(String latestRelease, String latestSnapshot, List<ManifestEntry> versions) {

        public Optional<ManifestEntry> find(String id) {
            return versions.stream().filter(entry -> entry.id().equals(id)).findFirst();
        }
    }

    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    /** Fetches the version manifest. */
    public Manifest manifest() throws IOException, InterruptedException {
        JsonObject json = getJson(MANIFEST);
        JsonObject latest = json.getAsJsonObject("latest");
        List<ManifestEntry> versions = new ArrayList<>();
        for (JsonElement element : json.getAsJsonArray("versions")) {
            JsonObject version = element.getAsJsonObject();
            versions.add(new ManifestEntry(version.get("id").getAsString(), version.get("type").getAsString(),
                    Instant.parse(version.get("releaseTime").getAsString()),
                    URI.create(version.get("url").getAsString())));
        }
        return new Manifest(latest.get("release").getAsString(), latest.get("snapshot").getAsString(), versions);
    }

    /** Resolves {@code latest-release}, {@code latest-snapshot} or an explicit version id. */
    public VersionInfo resolve(String requested) throws IOException, InterruptedException {
        Manifest manifest = manifest();
        String id = switch (requested) {
            case "latest-release", "release" -> manifest.latestRelease();
            case "latest-snapshot", "snapshot" -> manifest.latestSnapshot();
            default -> requested;
        };
        ManifestEntry entry = manifest.find(id).orElseThrow(() -> new IOException("Unknown Minecraft version '" + id + "'"));
        return version(entry);
    }

    /** Fetches the version JSON of one manifest entry. */
    public VersionInfo version(ManifestEntry entry) throws IOException, InterruptedException {
        return readVersion(entry.id(), getJson(entry.url()));
    }

    /**
     * Reads the game's own {@code version.json} (pack formats, protocol, Java version) from the server jar
     * without downloading all of it: the entry is at the start of the jar, so the download stops right after it.
     */
    public byte[] readVersionJson(VersionInfo version) throws IOException, InterruptedException {
        HttpResponse<InputStream> response = http.send(request(version.serverJar()), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) {
                throw new IOException("Server jar download failed: HTTP " + response.statusCode());
            }
            return versionJsonFromJar(body)
                    .orElseThrow(() -> new IOException("The " + version.id() + " server jar has no version.json"));
        }
    }

    /**
     * Returns {@code version.json} from a jar stream. Stops at the first large bundled entry
     * ({@code META-INF/versions/}, {@code META-INF/libraries/}) because {@code version.json} always comes before them.
     */
    public static Optional<byte[]> versionJsonFromJar(InputStream jar) throws IOException {
        ZipInputStream zip = new ZipInputStream(jar);
        ZipEntry entry;
        while ((entry = zip.getNextEntry()) != null) {
            if (entry.getName().equals("version.json")) {
                return Optional.of(zip.readAllBytes());
            }
            if (entry.getName().startsWith("META-INF/versions/") && !entry.isDirectory()
                    || entry.getName().startsWith("META-INF/libraries/") && !entry.isDirectory()) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    private static VersionInfo readVersion(String id, JsonObject json) throws IOException {
        JsonObject downloads = json.getAsJsonObject("downloads");
        if (downloads == null || !downloads.has("server")) {
            throw new IOException("Version " + id + " has no server jar download");
        }
        JsonObject server = downloads.getAsJsonObject("server");
        int java = json.has("javaVersion") ? json.getAsJsonObject("javaVersion").get("majorVersion").getAsInt() : 8;
        JsonObject client = downloads.has("client") ? downloads.getAsJsonObject("client") : null;
        return new VersionInfo(id, URI.create(server.get("url").getAsString()), server.get("sha1").getAsString(),
                server.get("size").getAsLong(), java,
                client == null ? null : URI.create(client.get("url").getAsString()),
                client == null ? null : client.get("sha1").getAsString(),
                client == null ? 0 : client.get("size").getAsLong());
    }

    /** Downloads the server jar to {@code target}, verifying its sha1. */
    public void downloadServerJar(VersionInfo version, Path target) throws IOException, InterruptedException {
        download(version.serverJar(), version.serverSha1(), target, "Server jar");
    }

    /** Downloads the client jar to {@code target}, verifying its sha1. */
    public void downloadClientJar(VersionInfo version, Path target) throws IOException, InterruptedException {
        if (version.clientJar() == null) {
            throw new IOException("Version " + version.id() + " has no client jar download");
        }
        download(version.clientJar(), version.clientSha1(), target, "Client jar");
    }

    private void download(URI uri, String sha1, Path target, String label) throws IOException, InterruptedException {
        Files.createDirectories(target.getParent());
        Path partial = target.resolveSibling(target.getFileName() + ".part");
        HttpResponse<InputStream> response = http.send(request(uri), HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            throw new IOException(label + " download failed: HTTP " + response.statusCode());
        }
        try (InputStream body = response.body()) {
            Files.copy(body, partial, StandardCopyOption.REPLACE_EXISTING);
        }
        String actual = sha1(partial);
        if (!actual.equalsIgnoreCase(sha1)) {
            Files.deleteIfExists(partial);
            throw new IOException(label + " checksum mismatch (expected " + sha1 + ", got " + actual + ")");
        }
        Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
    }

    private JsonObject getJson(URI uri) throws IOException, InterruptedException {
        HttpResponse<String> response = http.send(request(uri), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("GET " + uri + " failed: HTTP " + response.statusCode());
        }
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private static HttpRequest request(URI uri) {
        return HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(5)).header("User-Agent", "intelliP").GET().build();
    }

    static String sha1(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
