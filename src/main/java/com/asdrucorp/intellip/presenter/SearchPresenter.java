package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.project.ProjectSearch;
import com.asdrucorp.intellip.project.Workspace;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.regex.PatternSyntaxException;

/**
 * Drives the search window: text in the project's files with replace ({@code Ctrl+Shift+F}), and files by name
 * ({@code Ctrl+Shift+N}). Searching runs off the UI thread after a short quiet period, and a newer query makes older
 * results be dropped. Open tabs are searched as they are in the editor, not as saved, and replaced through the editor.
 */
@Component
public class SearchPresenter implements SearchView.Listener {

    /** What the search needs from the rest of the IDE. Called on the UI thread. */
    public interface Host {
        /** The files open in editor tabs. */
        List<Path> openFiles();
    }

    static final int MAX_MATCHES = 1000;
    static final int MAX_FILES = 200;

    private final ProjectSearch search;
    /** The open project, which is what is searched. */
    private final Workspace workspace;
    /** Opens the result picked. */
    private final Navigator navigator;
    private final UiExecutor ui;
    /** Short messages for the status bar. */
    private final StatusSink status;
    private final Executor background;
    private final Debouncer debouncer;

    private SearchView view;
    /** Open files are searched and replaced through their tabs. */
    private OpenDocuments documents;
    private Host host;
    private final Latest generation = new Latest();

    @Autowired
    public SearchPresenter(ProjectSearch search, Workspace workspace, Navigator navigator, UiExecutor ui,
                           StatusSink status, @Qualifier(Workers.SEARCH) Executor background) {
        this(search, workspace, navigator, ui, status, background,
                Debouncer.delayed(Duration.ofMillis(250), "project-search-debounce"));
    }

    SearchPresenter(ProjectSearch search, Workspace workspace, Navigator navigator, UiExecutor ui, StatusSink status,
                    Executor background, Debouncer debouncer) {
        this.search = search;
        this.workspace = workspace;
        this.navigator = navigator;
        this.ui = ui;
        this.status = status;
        this.background = background;
        this.debouncer = debouncer;
    }

    /** Binds the view. Must be called on the UI thread. */
    public void attach(SearchView view, OpenDocuments documents, Host host) {
        this.view = view;
        this.documents = documents;
        this.host = host;
        view.setListener(this);
    }

    /** Opens the search window in {@code mode}. */
    public void open(SearchView.Mode mode) {
        if (workspace.root().isEmpty()) {
            status.show("Open a folder to search it");
            return;
        }
        view.show(mode);
    }

    /** Shows the mentions of a symbol: {@code results} as they are, titled {@code title}. Must be called on the UI thread. */
    public void showUsages(String title, List<SearchView.Result> results) {
        generation.invalidate();
        String summary = results.isEmpty() ? "No usages" : results.size() + (results.size() == 1 ? " usage" : " usages");
        view.showUsages(title, results, summary);
    }

    @Override
    public void onQueryChanged(SearchView.Mode mode, ProjectSearch.Query query) {
        if (mode == SearchView.Mode.USAGES) {
            return;
        }
        int mine = generation.next();
        Optional<Path> root = workspace.root();
        if (root.isEmpty() || query.isEmpty()) {
            view.showResults(List.of(), root.isEmpty() ? "Open a folder to search it" : "");
            return;
        }
        Map<Path, String> open = mode == SearchView.Mode.TEXT ? openTexts() : Map.of();
        debouncer.submit(() -> background.execute(() -> run(mine, mode, root.get(), query, open)));
    }

    private void run(int mine, SearchView.Mode mode, Path root, ProjectSearch.Query query, Map<Path, String> open) {
        List<SearchView.Result> results;
        String summary;
        try {
            if (mode == SearchView.Mode.FILES) {
                List<Path> files = search.findFiles(root, query.text(), MAX_FILES);
                results = files.stream().map(file -> fileResult(root, file)).toList();
                summary = results.isEmpty() ? "No files found" : results.size() + (results.size() == 1 ? " file" : " files");
            } else {
                List<ProjectSearch.Match> matches = search.find(root, query, file -> Optional.ofNullable(open.get(file)), MAX_MATCHES,
                        () -> !generation.isCurrent(mine));
                results = matches.stream().map(match -> textResult(root, match)).toList();
                long files = matches.stream().map(ProjectSearch.Match::file).distinct().count();
                summary = matches.isEmpty() ? "No matches"
                        : matches.size() + (matches.size() == 1 ? " match" : " matches") + " in " + files
                        + (files == 1 ? " file" : " files") + (matches.size() >= MAX_MATCHES ? " (first " + MAX_MATCHES + ")" : "");
            }
        } catch (PatternSyntaxException e) {
            results = List.of();
            summary = "Invalid regular expression: " + e.getDescription();
        } catch (IOException | RuntimeException e) {
            results = List.of();
            summary = "Search failed: " + e.getMessage();
        }
        if (!generation.isCurrent(mine)) {
            return;
        }
        List<SearchView.Result> shown = results;
        String message = summary;
        ui.execute(() -> {
            if (generation.isCurrent(mine)) {
                view.showResults(shown, message);
            }
        });
    }

    private static SearchView.Result fileResult(Path root, Path file) {
        Path parent = root.relativize(file).getParent();
        return new SearchView.Result(file, parent == null ? "" : parent.toString().replace('\\', '/'), 0,
                file.getFileName().toString(), 0, 0);
    }

    /** A line of text, trimmed of its indentation, with the match's offsets moved along. */
    private static SearchView.Result textResult(Path root, ProjectSearch.Match match) {
        String line = match.lineText();
        int indent = 0;
        while (indent < match.start() && Character.isWhitespace(line.charAt(indent))) {
            indent++;
        }
        return new SearchView.Result(match.file(), root.relativize(match.file()).toString().replace('\\', '/'), match.line(),
                line.substring(indent), match.start() - indent, match.end() - indent);
    }

    private Map<Path, String> openTexts() {
        Map<Path, String> open = new HashMap<>();
        for (Path file : host.openFiles()) {
            documents.text(file).ifPresent(text -> open.put(file, text));
        }
        return open;
    }

    @Override
    public void onResultActivated(SearchView.Mode mode, SearchView.Result result) {
        if (mode == SearchView.Mode.FILES) {
            view.close();
        }
        navigator.open(result.file(), result.line());
    }

    @Override
    public void onReplaceRequested(ProjectSearch.Query query, String replacement) {
        Optional<Path> root = workspace.root();
        if (root.isEmpty() || query.isEmpty()) {
            return;
        }
        Map<Path, String> open = openTexts();
        background.execute(() -> {
            try {
                // Per file, the number of matches; only those files change.
                Map<Path, Integer> counts = new LinkedHashMap<>();
                for (ProjectSearch.Match match : search.find(root.get(), query, file -> Optional.ofNullable(open.get(file)), Integer.MAX_VALUE)) {
                    counts.merge(match.file(), 1, Integer::sum);
                }
                ui.execute(() -> confirmAndReplace(query, replacement, counts, open));
            } catch (PatternSyntaxException e) {
                ui.execute(() -> status.show("Invalid regular expression: " + e.getDescription()));
            } catch (IOException | RuntimeException e) {
                ui.execute(() -> status.show("Replace failed: " + e.getMessage()));
            }
        });
    }

    private void confirmAndReplace(ProjectSearch.Query query, String replacement, Map<Path, Integer> counts,
                                   Map<Path, String> open) {
        if (counts.isEmpty()) {
            status.show("Nothing to replace");
            return;
        }
        int total = counts.values().stream().mapToInt(Integer::intValue).sum();
        String what = total + (total == 1 ? " match" : " matches") + " in " + counts.size()
                + (counts.size() == 1 ? " file" : " files");
        String question = """
                Replace %s of "%s" with "%s"?

                This changes the files on disk and cannot be undone for files that are not open.\
                """.formatted(what, query.text(), replacement);
        if (!view.confirm("Replace in project", question, "Replace")) {
            return;
        }
        background.execute(() -> {
            Map<Path, String> edited = new LinkedHashMap<>();
            List<String> failed = new ArrayList<>();
            for (Path file : counts.keySet()) {
                try {
                    Optional<String> before = Optional.ofNullable(open.get(file)).or(() -> ProjectSearch.text(file));
                    if (before.isEmpty()) {
                        failed.add(file.getFileName().toString());
                        continue;
                    }
                    String after = ProjectSearch.replaceAll(before.get(), query, replacement);
                    if (open.containsKey(file)) {
                        edited.put(file, after);
                    } else {
                        Files.writeString(file, after, StandardCharsets.UTF_8);
                    }
                } catch (IOException | RuntimeException e) {
                    failed.add(file.getFileName().toString());
                }
            }
            ui.execute(() -> finishReplace(query, total, counts.size(), edited, failed));
        });
    }

    private void finishReplace(ProjectSearch.Query query, int total, int files, Map<Path, String> edited, List<String> failed) {
        for (Map.Entry<Path, String> edit : edited.entrySet()) {
            if (!documents.replaceText(edit.getKey(), edit.getValue())) {
                failed.add(edit.getKey().getFileName().toString());
            }
        }
        String done = "Replaced " + total + (total == 1 ? " match" : " matches") + " in " + files + (files == 1 ? " file" : " files");
        status.show(failed.isEmpty() ? done : done + ". Could not change: " + String.join(", ", failed));
        onQueryChanged(SearchView.Mode.TEXT, query);
    }
}
