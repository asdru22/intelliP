package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.sound.OggVorbis;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;

/** {@code .ogg} files open in a sound player ({@link SoundPresenter}, one per tab), never edited. */
@Component
@Order(200)
public class SoundTabKind implements TabKind {

    private final SoundPresenter.Factory sounds;
    private final StatusSink status;

    public SoundTabKind(SoundPresenter.Factory sounds, StatusSink status) {
        this.sounds = sounds;
        this.status = status;
    }

    @Override
    public boolean accepts(Path file) {
        return OggVorbis.isSound(file);
    }

    @Override
    public OpenedTab open(EditorTabsView tabs, int index, Path file, boolean readOnly) throws IOException {
        SoundView player = tabs.addTab(index, TabKind.nameOf(file), null, SoundView.class);
        SoundPresenter sound;
        try {
            sound = sounds.create(player, status::show);
        } catch (IOException | RuntimeException e) {
            throw TabKind.failed(tabs, player, e);
        }
        sound.open(file);
        return new OpenedTab() {
            @Override
            public TabView view() {
                return player;
            }

            @Override
            public boolean edited() {
                return false;
            }

            @Override
            public void reloadIfChanged(Path current) {
                sound.reloadIfChanged(current);
            }

            @Override
            public void dispose() {
                sound.dispose();
            }
        };
    }
}
