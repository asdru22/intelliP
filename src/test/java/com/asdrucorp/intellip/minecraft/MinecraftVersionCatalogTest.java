package com.asdrucorp.intellip.minecraft;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.project.PackFormats;
import com.asdrucorp.intellip.project.PackVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** No network: pack formats come from cached files laid out like the real cache. */
class MinecraftVersionCatalogTest {

    private static final String VERSION_JSON = """
            {"id": "26.3", "pack_version": {"resource_major": 97, "resource_minor": 1,
             "data_major": 121, "data_minor": 0}}""";

    @TempDir
    Path cache;

    @Test
    void readsVersionJsonFromTheStartOfABundlerJar() throws IOException {
        byte[] jar = bundlerJar();
        assertThat(VersionManifestClient.versionJsonFromJar(new ByteArrayInputStream(jar)))
                .hasValueSatisfying(bytes -> assertThat(new String(bytes, StandardCharsets.UTF_8)).isEqualTo(VERSION_JSON));
    }

    @Test
    void readsPackFormatsFromACachedServerJarAndCachesVersionJson() throws Exception {
        Path versionDir = Files.createDirectories(cache.resolve("26.3"));
        Files.write(versionDir.resolve("server.jar"), bundlerJar());

        PackFormats formats = catalog().packFormats("26.3");

        assertThat(formats).isEqualTo(new PackFormats(new PackVersion(121, 0), new PackVersion(97, 1)));
        assertThat(versionDir.resolve("version.json")).hasContent(VERSION_JSON);
    }

    @Test
    void cachedVersionJsonWinsOverEverythingElse() throws Exception {
        Path versionDir = Files.createDirectories(cache.resolve("1.20.4"));
        Files.writeString(versionDir.resolve("version.json"), """
                {"id": "1.20.4", "pack_version": {"resource": 22, "data": 26}}
                """);

        assertThat(catalog().packFormats("1.20.4").data()).isEqualTo(PackVersion.of(26));
    }

    private MinecraftVersionCatalog catalog() {
        IntelliPProperties properties = new IntelliPProperties(
                new IntelliPProperties.Minecraft("latest-release", false, cache.toString(), "", Duration.ofMinutes(1), false),
                new IntelliPProperties.Ui("darcula", 18, false, ""),
                new IntelliPProperties.Projects("", "", false, ""),
                new IntelliPProperties.Explorer(List.of(), true),
                new IntelliPProperties.Console(false, "", 5000, false, Duration.ofMinutes(30)),
                new IntelliPProperties.Misode(false, "", "", "", true),
                new IntelliPProperties.Blockbench(false, ""),
                new IntelliPProperties.Updates(false, "", Duration.ofHours(24), ""));
        return new MinecraftVersionCatalog(new VersionManifestClient(), properties);
    }

    /** Same entry order as a real server jar: version.json first, the nested server jar later. */
    private static byte[] bundlerJar() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            put(zip, "version.json", VERSION_JSON.getBytes(StandardCharsets.UTF_8));
            put(zip, "META-INF/MANIFEST.MF", """
                    Manifest-Version: 1.0
                    """.getBytes(StandardCharsets.UTF_8));
            put(zip, "META-INF/versions/26.3/server-26.3.jar", new byte[4096]);
        }
        return bytes.toByteArray();
    }

    private static void put(ZipOutputStream zip, String name, byte[] content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content);
        zip.closeEntry();
    }
}
