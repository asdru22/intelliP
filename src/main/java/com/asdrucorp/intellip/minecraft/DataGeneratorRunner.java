package com.asdrucorp.intellip.minecraft;

import com.asdrucorp.intellip.IntelliPProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs the vanilla data generator in a separate JVM:
 * {@code java -DbundlerMainClass=net.minecraft.data.Main -jar server.jar --reports --output <dir>}.
 * Requires a bundler-format server jar (Minecraft 1.18+). Minecraft classes are never loaded into the IDE's JVM.
 */
@Component
public class DataGeneratorRunner {

    private final IntelliPProperties.Minecraft config;

    public DataGeneratorRunner(IntelliPProperties properties) {
        this.config = properties.minecraft();
    }

    /** Generates reports into {@code outputDir}; the process log is written next to it. */
    public void generateReports(Path serverJar, Path outputDir, Path workDir) throws IOException, InterruptedException {
        Files.createDirectories(workDir);
        Path log = workDir.resolve("data-generator.log");
        List<String> command = List.of(javaExecutable(), "-DbundlerMainClass=net.minecraft.data.Main",
                "-jar", serverJar.toAbsolutePath().toString(),
                "--reports", "--output", outputDir.toAbsolutePath().toString());
        Process process = new ProcessBuilder(command)
                .directory(workDir.toFile())
                .redirectErrorStream(true)
                .redirectOutput(log.toFile())
                .start();
        if (!process.waitFor(config.generatorTimeout().toMillis(), TimeUnit.MILLISECONDS)) {
            process.destroyForcibly();
            throw new IOException("Data generator timed out after " + config.generatorTimeout() + " (log: " + log + ")");
        }
        if (process.exitValue() != 0) {
            throw new IOException("Data generator exited with code " + process.exitValue() + " (log: " + log + ")");
        }
    }

    public String javaExecutable() {
        if (!config.javaExecutable().isBlank()) {
            return config.javaExecutable();
        }
        // Never ProcessHandle.current().info().command(): in a jpackage install that is the app launcher
        // (intelliP.exe), so the generator would start another IDE, which starts another generator, and so on.
        Path java = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name", "").startsWith("Windows") ? "java.exe" : "java");
        return Files.isExecutable(java) ? java.toString() : "java";
    }

    /** Feature version of the configured Java, assumed to be the running JVM unless overridden. */
    public int javaFeatureVersion() {
        return config.javaExecutable().isBlank() ? Runtime.version().feature() : Integer.MAX_VALUE;
    }
}
