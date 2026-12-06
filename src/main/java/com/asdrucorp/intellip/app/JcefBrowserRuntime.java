package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.presenter.BrowserRuntime;
import jakarta.annotation.PreDestroy;
import me.friwi.jcefmaven.CefAppBuilder;
import me.friwi.jcefmaven.EnumProgress;
import me.friwi.jcefmaven.MavenCefAppHandlerAdapter;
import org.cef.CefApp;
import org.cef.CefSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/**
 * The embedded Chromium (JCEF, through jcefmaven). Nothing is downloaded until a view first needs a browser: then the
 * native bundle for this platform (about 150 MB) is fetched into {@code intellip.misode.browser-dir} and started, once
 * per run, on a background thread. The browser profile (misode's settings and drafts) lives there too.
 */
@Component
public class JcefBrowserRuntime implements BrowserRuntime {

    private static final Logger log = LoggerFactory.getLogger(JcefBrowserRuntime.class);

    private final Path installDir;
    private volatile Progress progress = (stage, percent) -> { };
    private CompletableFuture<Void> started;
    private volatile CefApp app;

    public JcefBrowserRuntime(IntelliPProperties properties) {
        this.installDir = properties.misode().resolvedBrowserDir();
    }

    @Override
    public synchronized CompletableFuture<Void> start(Progress listener) {
        this.progress = listener;
        if (started == null) {
            started = new CompletableFuture<>();
            Thread.ofPlatform().name("browser-engine").daemon(true).start(this::build);
        }
        return started;
    }

    private void build() {
        try {
            CefAppBuilder builder = new CefAppBuilder();
            builder.setInstallDir(installDir.resolve("bundle").toFile());
            builder.setProgressHandler(this::report);
            CefSettings settings = builder.getCefSettings();
            settings.windowless_rendering_enabled = false;
            settings.root_cache_path = installDir.resolve("profile").toString();
            settings.cache_path = installDir.resolve("profile").resolve("default").toString();
            settings.persist_session_cookies = true;
            settings.log_severity = CefSettings.LogSeverity.LOGSEVERITY_WARNING;
            settings.log_file = installDir.resolve("cef.log").toString();
            builder.setAppHandler(new MavenCefAppHandlerAdapter() {
            });
            app = builder.build();
            log.info("Browser engine started: {}", app.getVersion());
            started.complete(null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            started.completeExceptionally(e);
        } catch (Throwable e) {
            log.warn("Could not start the browser engine", e);
            started.completeExceptionally(e);
        }
    }

    private void report(EnumProgress state, float percent) {
        Stage stage = switch (state) {
            case LOCATING -> Stage.LOCATING;
            case DOWNLOADING -> Stage.DOWNLOADING;
            case EXTRACTING -> Stage.EXTRACTING;
            case INSTALL -> Stage.INSTALLING;
            case INITIALIZING, INITIALIZED -> Stage.STARTING;
        };
        progress.update(stage, percent == EnumProgress.NO_ESTIMATION ? -1 : percent);
    }

    @PreDestroy
    public void dispose() {
        CefApp running = app;
        if (running != null) {
            running.dispose();
        }
    }
}
