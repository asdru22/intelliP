package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.GameData;
import com.asdrucorp.intellip.project.ProjectSettingsStore;
import com.asdrucorp.intellip.project.Workspace;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** A {@link Workspace} whose root, packs and game data the test sets directly; settings read and write the real files. */
class FakeWorkspace extends Workspace {
    Path root;
    final List<Path> dataPacks = new ArrayList<>();
    final List<Path> resourcePacks = new ArrayList<>();
    GameData game;

    FakeWorkspace() {
        super(new ProjectSettingsStore(), () -> null, event -> { });
    }

    FakeWorkspace(Path root) {
        this();
        this.root = root;
    }

    @Override
    public Optional<Path> root() {
        return Optional.ofNullable(root);
    }

    @Override
    public List<Path> dataPacks() {
        return dataPacks;
    }

    @Override
    public List<Path> resourcePacks() {
        return resourcePacks;
    }

    @Override
    public GameData game() {
        return game;
    }
}
