package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.update.AppVersion;
import com.asdrucorp.intellip.update.Release;
import com.asdrucorp.intellip.update.UpdateSource;
import com.asdrucorp.intellip.update.UpdateState;
import com.asdrucorp.intellip.update.UpdateStateStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class UpdatePresenterTest {

    private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");

    static final class FakeView implements UpdateView {
        Listener listener;
        Boolean checkOnStartup;
        Choice answer = Choice.LATER;
        final List<Offer> offers = new ArrayList<>();
        final List<String> messages = new ArrayList<>();
        final List<String> statuses = new ArrayList<>();

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void setCheckOnStartup(boolean check) {
            checkOnStartup = check;
        }

        @Override
        public Choice askUpdate(Offer offer) {
            offers.add(offer);
            return answer;
        }

        @Override
        public void showMessage(String title, String message) {
            messages.add(message);
        }

        @Override
        public void setStatus(String message, boolean busy) {
            statuses.add(message);
        }
    }

    static final class FakeSource implements UpdateSource {
        Release latest;
        IOException failure;
        int checks;
        final List<Release> downloads = new ArrayList<>();

        @Override
        public Optional<Release> latest() throws IOException {
            checks++;
            if (failure != null) {
                throw failure;
            }
            return Optional.ofNullable(latest);
        }

        @Override
        public Path download(Release release, Path directory, Progress progress) throws IOException {
            if (failure != null) {
                throw failure;
            }
            downloads.add(release);
            progress.downloaded(50, 100);
            progress.downloaded(100, 100);
            return directory.resolve(release.installerName());
        }
    }

    @TempDir
    Path dir;
    final FakeView view = new FakeView();
    final FakeSource source = new FakeSource();
    final List<Path> launched = new ArrayList<>();
    int exits;

    private static Release release(String version) {
        return new Release(AppVersion.parse(version).orElseThrow(), "v" + version, "Release " + version, "notes",
                URI.create("https://github.com/o/r/releases/v" + version),
                URI.create("https://x/intelliP-" + version + ".exe"), "intelliP-" + version + ".exe", 100,
                URI.create("https://x/intelliP-" + version + ".exe.sha256"));
    }

    private UpdateStateStore store() {
        return new UpdateStateStore(dir.resolve("state.json"));
    }

    private UpdatePresenter presenter(String current) {
        UpdatePresenter presenter = new UpdatePresenter(source, launched::add, store(),
                current == null ? null : AppVersion.parse(current).orElseThrow(), dir, Duration.ofHours(24),
                Clock.fixed(NOW, ZoneOffset.UTC), Runnable::run, Runnable::run);
        presenter.attach(view, () -> exits++);
        return presenter;
    }

    @Test
    void attachShowsTheStartupToggle() {
        store().save(UpdateState.DEFAULT.withCheckOnStartup(false));
        presenter("0.1.1");
        assertThat(view.checkOnStartup).isFalse();
    }

    @Test
    void newerReleaseIsOfferedAndInstalled() {
        source.latest = release("0.1.5");
        view.answer = UpdateView.Choice.UPDATE;

        presenter("0.1.1").startupCheck();

        assertThat(view.offers).containsExactly(new UpdateView.Offer("0.1.1", "0.1.5", "Release 0.1.5", "notes"));
        assertThat(source.downloads).containsExactly(source.latest);
        assertThat(view.statuses).contains("Downloading intelliP 0.1.5… 50%", "Downloading intelliP 0.1.5… 100%");
        assertThat(launched).containsExactly(dir.resolve("intelliP-0.1.5.exe"));
        assertThat(exits).isEqualTo(1);
        assertThat(store().load().lastCheck()).isEqualTo(NOW);
    }

    @Test
    void sameOrOlderReleaseIsNotOffered() {
        source.latest = release("0.1.1");
        UpdatePresenter presenter = presenter("0.1.1");

        presenter.startupCheck();
        assertThat(view.offers).isEmpty();
        assertThat(view.messages).isEmpty();

        presenter.onCheckForUpdatesRequested();
        assertThat(view.messages).containsExactly("intelliP 0.1.1 is up to date.");
    }

    @Test
    void startupCheckRunsAtMostOncePerInterval() {
        store().save(UpdateState.DEFAULT.withLastCheck(NOW.minus(Duration.ofHours(2))));
        source.latest = release("0.1.5");

        UpdatePresenter presenter = presenter("0.1.1");
        presenter.startupCheck();
        assertThat(source.checks).isZero();

        presenter.onCheckForUpdatesRequested();
        assertThat(source.checks).isEqualTo(1);
        assertThat(view.offers).hasSize(1);
    }

    @Test
    void startupCheckCanBeTurnedOff() {
        source.latest = release("0.1.5");
        UpdatePresenter presenter = presenter("0.1.1");

        view.listener.onCheckOnStartupChanged(false);
        presenter.startupCheck();

        assertThat(source.checks).isZero();
        assertThat(store().load().checkOnStartup()).isFalse();
    }

    @Test
    void skippedVersionIsOfferedOnlyWhenAsked() {
        source.latest = release("0.1.5");
        view.answer = UpdateView.Choice.SKIP;
        presenter("0.1.1").startupCheck();
        assertThat(store().load().skipped()).isEqualTo("0.1.5");

        store().save(store().load().withLastCheck(null));
        UpdatePresenter again = presenter("0.1.1");
        again.startupCheck();
        assertThat(view.offers).hasSize(1);

        again.onCheckForUpdatesRequested();
        assertThat(view.offers).hasSize(2);

        source.latest = release("0.1.6");
        store().save(store().load().withLastCheck(null));
        presenter("0.1.1").startupCheck();
        assertThat(view.offers).hasSize(3);
        assertThat(launched).isEmpty();
    }

    @Test
    void laterInstallsNothing() {
        source.latest = release("0.1.5");
        presenter("0.1.1").onCheckForUpdatesRequested();

        assertThat(view.offers).hasSize(1);
        assertThat(source.downloads).isEmpty();
        assertThat(exits).isZero();
    }

    @Test
    void notInstalledNeverChecksOnStartupAndOnlyReportsTheLatest() {
        source.latest = release("0.1.5");
        UpdatePresenter presenter = presenter(null);

        presenter.startupCheck();
        assertThat(source.checks).isZero();

        presenter.onCheckForUpdatesRequested();
        assertThat(view.offers).isEmpty();
        assertThat(view.messages).singleElement().asString().contains("cannot update itself", "0.1.5");
    }

    @Test
    void failuresAreReportedOnlyWhenAsked() {
        source.failure = new IOException("offline");
        UpdatePresenter presenter = presenter("0.1.1");

        presenter.startupCheck();
        assertThat(view.messages).isEmpty();

        presenter.onCheckForUpdatesRequested();
        assertThat(view.messages).containsExactly("Cannot check for updates: offline");
    }

    @Test
    void failedDownloadKeepsTheIdeOpen() {
        view.answer = UpdateView.Choice.UPDATE;
        UpdateSource failing = new UpdateSource() {
            @Override
            public Optional<Release> latest() {
                return Optional.of(release("0.1.5"));
            }

            @Override
            public Path download(Release release, Path directory, Progress progress) throws IOException {
                throw new IOException("checksum does not match");
            }
        };
        UpdatePresenter withFailing = new UpdatePresenter(failing, launched::add, store(),
                AppVersion.parse("0.1.1").orElseThrow(), dir, Duration.ofHours(24), Clock.fixed(NOW, ZoneOffset.UTC),
                Runnable::run, Runnable::run);
        withFailing.attach(view, () -> exits++);

        withFailing.onCheckForUpdatesRequested();

        assertThat(view.messages).containsExactly("Cannot download intelliP 0.1.5: checksum does not match");
        assertThat(launched).isEmpty();
        assertThat(exits).isZero();
    }
}
