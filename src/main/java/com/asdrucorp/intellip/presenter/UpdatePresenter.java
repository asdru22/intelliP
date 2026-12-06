package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.update.AppVersion;
import com.asdrucorp.intellip.update.InstallerLauncher;
import com.asdrucorp.intellip.update.Release;
import com.asdrucorp.intellip.update.UpdateSource;
import com.asdrucorp.intellip.update.UpdateState;
import com.asdrucorp.intellip.update.UpdateStateStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.Executor;

/**
 * Looks for a newer release and installs it: on startup (at most once per {@code checkInterval}, unless turned off)
 * and from Help → Check for Updates…. A newer release is offered (Update / Later / Skip This Version); Update downloads
 * its installer, checks the published SHA-256, starts it and closes the IDE, so the installer can replace the files.
 * Only an installed IDE knows its version ({@code jpackage.app-version}); run from source it only tells the latest one.
 */
public class UpdatePresenter implements UpdateView.Listener {

    private static final Logger log = LoggerFactory.getLogger(UpdatePresenter.class);
    static final String TITLE = "Check for Updates";

    /** What the updater needs from the rest of the IDE. */
    public interface Host {
        /** Saves what is open and closes the IDE, so the installer can replace its files. */
        void exitForUpdate();
    }

    private final UpdateSource source;
    private final InstallerLauncher launcher;
    private final UpdateStateStore store;
    /** The installed version; null when not running from an installer (from source, the fat jar). */
    private final AppVersion current;
    private final Path downloads;
    private final Duration checkInterval;
    private final Clock clock;
    private final Executor background;
    private final UiExecutor ui;

    private UpdateView view;
    private Host host;
    private UpdateState state;
    /** A check or download is running: another request is ignored. */
    private boolean working;

    public UpdatePresenter(UpdateSource source, InstallerLauncher launcher, UpdateStateStore store, AppVersion current,
                           Path downloads, Duration checkInterval, Clock clock, Executor background, UiExecutor ui) {
        this.source = source;
        this.launcher = launcher;
        this.store = store;
        this.current = current;
        this.downloads = downloads;
        this.checkInterval = checkInterval;
        this.clock = clock;
        this.background = background;
        this.ui = ui;
    }

    /** Binds the view. Must be called on the UI thread. */
    public void attach(UpdateView view, Host host) {
        this.view = view;
        this.host = host;
        this.state = store.load();
        view.setListener(this);
        view.setCheckOnStartup(state.checkOnStartup());
    }

    /** The startup check: only for an installed IDE, when turned on and the last check is old enough. */
    public void startupCheck() {
        if (current == null || !state.checkOnStartup()) {
            return;
        }
        Instant last = state.lastCheck();
        if (last != null && last.plus(checkInterval).isAfter(clock.instant())) {
            return;
        }
        check(false);
    }

    @Override
    public void onCheckForUpdatesRequested() {
        check(true);
    }

    @Override
    public void onCheckOnStartupChanged(boolean check) {
        state = state.withCheckOnStartup(check);
        store.save(state);
    }

    private void check(boolean manual) {
        if (working) {
            return;
        }
        working = true;
        if (manual) {
            view.setStatus("Checking for updates…", true);
        }
        background.execute(() -> {
            try {
                Optional<Release> latest = source.latest();
                ui.execute(() -> checked(latest, manual));
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                log.info("Cannot check for updates", e);
                ui.execute(() -> {
                    working = false;
                    if (manual) {
                        view.setStatus("", false);
                        view.showMessage(TITLE, "Cannot check for updates: " + message(e));
                    }
                });
            }
        });
    }

    private void checked(Optional<Release> latest, boolean manual) {
        working = false;
        state = state.withLastCheck(clock.instant());
        store.save(state);
        if (manual) {
            view.setStatus("", false);
        }
        if (current == null) {
            if (manual) {
                view.showMessage(TITLE, "This intelliP was not installed with the installer, so it cannot update itself."
                        + latest.map(release -> "\nThe latest release is " + release.version() + ": " + release.page())
                        .orElse(""));
            }
            return;
        }
        if (latest.isEmpty() || !latest.get().version().isNewerThan(current)) {
            if (manual) {
                view.showMessage(TITLE, "intelliP " + current + " is up to date.");
            }
            return;
        }
        Release release = latest.get();
        if (!manual && release.version().toString().equals(state.skipped())) {
            return;
        }
        UpdateView.Choice choice = view.askUpdate(new UpdateView.Offer(current.toString(), release.version().toString(),
                release.name(), release.notes()));
        switch (choice) {
            case UPDATE -> download(release);
            case SKIP -> {
                state = state.withSkipped(release.version().toString());
                store.save(state);
            }
            case LATER -> {
            }
        }
    }

    private void download(Release release) {
        working = true;
        String label = "Downloading intelliP " + release.version() + "…";
        view.setStatus(label, true);
        background.execute(() -> {
            int[] shown = {-1};
            try {
                Path installer = source.download(release, downloads, (bytes, total) -> {
                    int percent = total > 0 ? (int) Math.min(100, bytes * 100 / total) : -1;
                    if (percent != shown[0]) {
                        shown[0] = percent;
                        String text = percent < 0 ? label : label + " " + percent + "%";
                        ui.execute(() -> view.setStatus(text, true));
                    }
                });
                ui.execute(() -> install(release, installer));
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                log.warn("Cannot download intelliP {}", release.version(), e);
                ui.execute(() -> {
                    working = false;
                    view.setStatus("", false);
                    view.showMessage(TITLE, "Cannot download intelliP " + release.version() + ": " + message(e));
                });
            }
        });
    }

    private void install(Release release, Path installer) {
        working = false;
        try {
            launcher.launch(installer);
        } catch (Exception e) {
            log.warn("Cannot start the installer {}", installer, e);
            view.setStatus("", false);
            view.showMessage(TITLE, "Cannot start the installer " + installer + ": " + message(e));
            return;
        }
        view.setStatus("Installing intelliP " + release.version() + "…", false);
        host.exitForUpdate();
    }

    private static String message(Exception e) {
        return e.getMessage() == null || e.getMessage().isBlank() ? e.getClass().getSimpleName() : e.getMessage();
    }
}
