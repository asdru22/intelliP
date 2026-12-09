package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.pixelart.PixelArtFiles;
import com.asdrucorp.intellip.presenter.EditorEvents;
import com.asdrucorp.intellip.presenter.PixelEditorPresenter;
import com.asdrucorp.intellip.presenter.ReadOnlyFiles;
import com.asdrucorp.intellip.presenter.SoundPresenter;
import com.asdrucorp.intellip.presenter.StructurePresenter;
import com.asdrucorp.intellip.presenter.UiExecutor;
import com.asdrucorp.intellip.presenter.Workers;
import com.asdrucorp.intellip.sound.SoundOutput;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.Executor;

/**
 * Makes the presenters of the editor's image, sound and structure tabs, one per tab, so the tab kinds
 * ({@code ImageTabKind} …) and not {@code EditorPresenter} carry their dependencies; and what the editor area needs
 * besides: which files open read-only and where its events go.
 */
@Configuration(proxyBeanMethods = false)
public class TabPresenterConfiguration {

    @Bean
    public PixelEditorPresenter.Factory pixelEditorPresenters(PixelArtFiles files) {
        return PixelEditorPresenter.Factory.of(files);
    }

    /** Sounds decode on the background executor. */
    @Bean
    public SoundPresenter.Factory soundPresenters(SoundOutput output,
                                                  @Qualifier(Workers.BACKGROUND) Executor background, UiExecutor ui) {
        return SoundPresenter.Factory.of(output, background, ui);
    }

    /** Structures read and mesh on the background executor; textures decode like the pixel editor's PNGs. */
    @Bean
    public StructurePresenter.Factory structurePresenters(PixelArtFiles files,
                                                          @Qualifier(Workers.BACKGROUND) Executor background,
                                                          UiExecutor ui) {
        return StructurePresenter.Factory.of(files.codec(), background, ui);
    }

    /** Files below the Minecraft cache (vanilla files read out of the jars) open read-only. */
    @Bean
    public ReadOnlyFiles readOnlyFiles(IntelliPProperties properties) {
        return new ReadOnlyFiles(properties.minecraft().resolvedCacheDir());
    }

    /** The editor area's events are Spring application events, received with {@code @EventListener}. */
    @Bean
    public EditorEvents editorEvents(ApplicationEventPublisher publisher) {
        return publisher::publishEvent;
    }
}
