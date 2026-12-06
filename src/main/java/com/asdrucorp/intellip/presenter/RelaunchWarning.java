package com.asdrucorp.intellip.presenter;

/**
 * The warning shown after packs are newly linked into a test world: Minecraft reads {@code allowed_symlinks.txt} only
 * when it starts, so a running game refuses the links until relaunched.
 */
final class RelaunchWarning {

    static final String TITLE = "Relaunch Minecraft";

    static final String MESSAGE = """
            The packs are linked into the test world with symbolic links.
            Minecraft reads allowed_symlinks.txt only when it starts: if it is running, close and relaunch it,
            or the world will refuse the linked packs.""";

    private RelaunchWarning() {
    }
}
