package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.DataPackLayout;
import com.asdrucorp.intellip.language.ExtractFunction;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Extract Function: asks for the new function's folder, name and commands (the selected lines, in the open function's
 * folder by default), writes it in the open function's pack and puts a call to it where the lines were. The rules are
 * {@link ExtractFunction}'s; this is the glue between them, the tab and the disk.
 */
final class ExtractFunctionAction {

    /** The function a tab's file is: its id, and the {@code data/} folder of its pack. */
    private record OwnFunction(String id, Path dataFolder, DataPackLayout layout) {
        /** Where the function {@code functionId} of the same pack lives. */
        Optional<Path> file(String functionId) {
            return layout.path(functionId, DataPackLayout.FUNCTION).map(dataFolder::resolve);
        }
    }

    private final StatusSink status;
    /** The open project's folder: the new file is shown relative to it. */
    private final Supplier<Optional<Path>> root;

    ExtractFunctionAction(StatusSink status, Supplier<Optional<Path>> root) {
        this.status = status;
        this.root = root;
    }

    /** Whether the tab is a function file that may be changed. */
    boolean canRun(TextTab tab) {
        return !tab.readOnly() && ownFunction(tab).isPresent();
    }

    void run(TextTab tab, int selectionStart, int selectionEnd) {
        Optional<OwnFunction> found = ownFunction(tab);
        if (found.isEmpty() || tab.readOnly()) {
            return;
        }
        OwnFunction own = found.get();
        String text = tab.text();
        Optional<ExtractFunction.Proposal> proposal = ExtractFunction.propose(text, selectionStart, selectionEnd,
                own.id(), id -> own.file(id).map(Files::exists).orElse(false));
        if (proposal.isEmpty()) {
            status.show("Nothing to extract: select lines with commands");
            return;
        }
        ExtractFunction.Proposal lines = proposal.get();
        Optional<EditorView.Extraction> answer = tab.view().askExtraction(
                new EditorView.Extraction(lines.folder(), lines.name(), lines.commands()),
                extraction -> check(own, extraction));
        if (answer.isEmpty() || !text.equals(tab.text())) {
            return;
        }
        EditorView.Extraction extraction = answer.get();
        String problem = check(own, extraction).problem();
        if (problem != null) {
            status.show("Could not extract: " + problem);
            return;
        }
        String id = ExtractFunction.id(extraction.folder(), extraction.name());
        Path target = own.file(id).orElseThrow();
        try {
            Files.createDirectories(target.getParent());
            Files.writeString(target, ExtractFunction.content(extraction.commands()), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW);
        } catch (IOException | RuntimeException e) {
            status.show("Could not create " + target.getFileName() + ": " + e.getMessage());
            return;
        }
        tab.view().replaceRange(lines.start(), lines.end(), ExtractFunction.call(id, extraction.commands()));
        status.show("Extracted to " + id);
    }

    private EditorView.ExtractionCheck check(OwnFunction own, EditorView.Extraction extraction) {
        String problem = ExtractFunction.problem(extraction.folder(), extraction.name(), extraction.commands());
        if (problem != null) {
            return new EditorView.ExtractionCheck(problem, "");
        }
        String id = ExtractFunction.id(extraction.folder(), extraction.name());
        Optional<Path> target = own.file(id);
        if (target.isEmpty()) {
            return new EditorView.ExtractionCheck("Not a function id: " + id, "");
        }
        Path project = root.get().orElse(null);
        Path shown = project != null && target.get().startsWith(project) ? project.relativize(target.get()) : target.get();
        String file = shown.toString().replace('\\', '/');
        if (Files.exists(target.get())) {
            return new EditorView.ExtractionCheck("Function " + id + " already exists", file);
        }
        return new EditorView.ExtractionCheck(null, file);
    }

    private static Optional<OwnFunction> ownFunction(TextTab tab) {
        Path file = tab.file();
        if (file == null || tab.language() == null) {
            return Optional.empty();
        }
        DataPackLayout layout = tab.layout();
        Optional<String> dataPath = layout.dataPath(file.toString());
        Optional<DataPackLayout.ResourceFile> own = dataPath.flatMap(layout::locate)
                .filter(resource -> !resource.tag() && DataPackLayout.FUNCTION.equals(resource.kind().id()));
        if (own.isEmpty()) {
            return Optional.empty();
        }
        Path dataFolder = file;
        for (int i = dataPath.get().split("/").length; i > 0 && dataFolder != null; i--) {
            dataFolder = dataFolder.getParent();
        }
        return dataFolder == null ? Optional.empty() : Optional.of(new OwnFunction(own.get().id(), dataFolder, layout));
    }
}
