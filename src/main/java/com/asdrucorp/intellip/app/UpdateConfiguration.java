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

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Optional;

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

    /** Opens the installer through the shell, so Windows shows its UAC prompt (a plain process start would fail). */
    private static InstallerLauncher installerLauncher() {
        return installer -> {
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                throw new IOException("this system cannot open the installer");
            }
            Desktop.getDesktop().open(installer.toFile());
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
