package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.presenter.UiExecutor;
import com.asdrucorp.intellip.presenter.UpdatePresenter;
import com.asdrucorp.intellip.update.AppVersion;
import com.asdrucorp.intellip.update.GitHubReleases;
import com.asdrucorp.intellip.update.InstallerLauncher;
import com.asdrucorp.intellip.update.Release;
import com.asdrucorp.intellip.update.UpdateSource;
import com.asdrucorp.intellip.update.UpdateStateStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Wires the updater ({@code update/}). The installed version is what jpackage's launcher passes as
 * {@code jpackage.app-version}; run from source or as the fat jar there is none, and the updater only reports the
 * latest release.
 */
@Configuration(proxyBeanMethods = false)
public class UpdateConfiguration {

    @Bean
    public UpdatePresenter updatePresenter(IntelliPProperties properties, UiExecutor ui) {
        IntelliPProperties.Updates updates = properties.updates();
        UpdateSource source = updates.enabled() ? new GitHubReleases(updates.repository()) : disabled();
        AppVersion current = updates.enabled()
                ? AppVersion.parse(System.getProperty("jpackage.app-version")).orElse(null)
                : null;
        Path directory = updates.resolvedDirectory();
        return new UpdatePresenter(source, installerLauncher(), new UpdateStateStore(directory.resolve("state.json")),
                current, directory, updates.checkInterval(), Clock.systemUTC(),
                task -> Thread.ofVirtual().name("updates").start(task), ui);
    }

    /**
     * Starts the installer through PowerShell's {@code Start-Process}, which goes through the Windows shell
     * ({@code ShellExecute}), so an installer that asks for elevation gets its UAC prompt. {@code Desktop.open} refuses
     * executables ("Unsupported URI content"). The path travels in an environment variable, never through command line
     * quoting. The installer is its own process and keeps running after the IDE exits.
     */
    private static InstallerLauncher installerLauncher() {
        return installer -> {
            ProcessBuilder builder = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
                    "$ErrorActionPreference = 'Stop'; Start-Process -FilePath $env:INTELLIP_INSTALLER")
                    .redirectErrorStream(true);
            builder.environment().put("INTELLIP_INSTALLER", installer.toAbsolutePath().toString());
            Process process = builder.start();
            String output;
            try (var in = process.getInputStream()) {
                output = new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
            }
            try {
                if (!process.waitFor(30, TimeUnit.SECONDS)) {
                    process.destroy();
                    throw new IOException("starting the installer timed out");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted while starting the installer", e);
            }
            if (process.exitValue() != 0) {
                throw new IOException(output.isEmpty() ? "PowerShell exited with " + process.exitValue() : output);
            }
        };
    }

    private static UpdateSource disabled() {
        return new UpdateSource() {
            @Override
            public Optional<Release> latest() throws IOException {
                throw new IOException("updates are turned off (intellip.updates.enabled)");
            }

            @Override
            public Path download(Release release, Path directory, Progress progress)
                    throws IOException {
                throw new IOException("updates are turned off (intellip.updates.enabled)");
            }
        };
    }
}
