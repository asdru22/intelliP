package com.asdrucorp.intellip.update;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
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
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Releases of a GitHub repository ({@code GET /repos/<owner>/<repo>/releases/latest}, anonymous: 60 requests an hour
 * per address, plenty for one check a day). The installer is the asset named {@code intelliP-<major.minor.build>.exe}
 * (what the release workflow attaches); its checksum is the SHA-256 GitHub computes for every asset (the asset's
 * {@code digest}, {@code sha256:<hex>}).
 */
public final class GitHubReleases implements UpdateSource {

    private static final Pattern INSTALLER = Pattern.compile("intelliP-(\\d+\\.\\d+\\.\\d+)\\.exe", Pattern.CASE_INSENSITIVE);
    private static final Pattern DIGEST = Pattern.compile("sha256:([0-9a-fA-F]{64})", Pattern.CASE_INSENSITIVE);

    private final URI latest;
    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    /** @param repository {@code owner/name} */
    public GitHubReleases(String repository) {
        this.latest = URI.create("https://api.github.com/repos/" + repository + "/releases/latest");
    }

    @Override
    public Optional<Release> latest() throws IOException, InterruptedException {
        HttpRequest request = request(latest, Duration.ofSeconds(30))
                .header("Accept", "application/vnd.github+json")
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 404) {
            return Optional.empty();
        }
        if (response.statusCode() != 200) {
            throw new IOException("GitHub answered HTTP " + response.statusCode());
        }
        return parse(response.body());
    }

    /** The release in GitHub's JSON, if it has an installer; drafts and pre-releases are never offered. */
    static Optional<Release> parse(String json) {
        JsonObject release = JsonParser.parseString(json).getAsJsonObject();
        if (bool(release, "draft") || bool(release, "prerelease")) {
            return Optional.empty();
        }
        String installerName = null;
        AppVersion version = null;
        URI installer = null;
        long size = 0;
        String sha256 = null;
        for (JsonElement element : release.getAsJsonArray("assets")) {
            JsonObject asset = element.getAsJsonObject();
            Matcher matcher = INSTALLER.matcher(string(asset, "name"));
            Optional<AppVersion> parsed = matcher.matches() ? AppVersion.parse(matcher.group(1)) : Optional.empty();
            if (parsed.isPresent() && (version == null || parsed.get().isNewerThan(version))) {
                version = parsed.get();
                installerName = string(asset, "name");
                installer = URI.create(string(asset, "browser_download_url"));
                size = asset.has("size") ? asset.get("size").getAsLong() : 0;
                sha256 = sha256Digest(string(asset, "digest"));
            }
        }
        if (version == null) {
            return Optional.empty();
        }
        String tag = string(release, "tag_name");
        return Optional.of(new Release(version, tag, string(release, "name"), string(release, "body"),
                URI.create(string(release, "html_url")), installer, installerName, size, sha256));
    }

    @Override
    public Path download(Release release, Path directory, Progress progress) throws IOException, InterruptedException {
        if (release.sha256() == null) {
            throw new IOException("GitHub gives no checksum for " + release.installerName());
        }
        String expected = release.sha256();
        Files.createDirectories(directory);
        Path target = directory.resolve(release.installerName());
        if (Files.isRegularFile(target) && sha256(target).equalsIgnoreCase(expected)) {
            return target;
        }
        Path partial = directory.resolve(release.installerName() + ".part");
        HttpResponse<InputStream> response = http.send(request(release.installer(), Duration.ofMinutes(30)).build(),
                HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            throw new IOException("the download failed: HTTP " + response.statusCode());
        }
        long total = response.headers().firstValueAsLong("Content-Length").orElse(release.size());
        MessageDigest digest = sha256();
        try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(partial)) {
            byte[] buffer = new byte[64 * 1024];
            long done = 0;
            int read;
            while ((read = in.read(buffer)) > 0) {
                if (Thread.interrupted()) {
                    throw new InterruptedException();
                }
                out.write(buffer, 0, read);
                digest.update(buffer, 0, read);
                done += read;
                progress.downloaded(done, total);
            }
        } catch (IOException | InterruptedException e) {
            Files.deleteIfExists(partial);
            throw e;
        }
        String actual = HexFormat.of().formatHex(digest.digest());
        if (!actual.equalsIgnoreCase(expected)) {
            Files.deleteIfExists(partial);
            throw new IOException("the installer's checksum does not match (expected " + expected + ", got " + actual + ")");
        }
        Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
        return target;
    }

    /** The hex of GitHub's asset {@code digest} ({@code sha256:<hex>}); null for none or another algorithm. */
    static String sha256Digest(String digest) {
        Matcher matcher = DIGEST.matcher(digest == null ? "" : digest.strip());
        return matcher.matches() ? matcher.group(1).toLowerCase(Locale.ROOT) : null;
    }

    static String sha256(Path file) throws IOException {
        MessageDigest digest = sha256();
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpRequest.Builder request(URI uri, Duration timeout) {
        return HttpRequest.newBuilder(uri).timeout(timeout).header("User-Agent", "intelliP").GET();
    }

    private static String string(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    private static boolean bool(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsBoolean();
    }
}
