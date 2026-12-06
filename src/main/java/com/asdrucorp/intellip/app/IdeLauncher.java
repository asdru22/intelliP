package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.presenter.MainPresenter;
import com.asdrucorp.intellip.presenter.SettingsPresenter;
import com.asdrucorp.intellip.ui.FlatLafThemes;
import com.asdrucorp.intellip.ui.MainFrame;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import javax.swing.SwingUtilities;

/**
 * Opens the IDE once Spring is ready. Views are lazy beans resolved here, on the EDT, after the look
 * and feel is installed, so no Swing component is ever created on the main thread.
 */
@Component
public class IdeLauncher {

    private final ObjectProvider<MainFrame> mainFrame;
    private final MainPresenter mainPresenter;
    private final SettingsPresenter settingsPresenter;

    public IdeLauncher(ObjectProvider<MainFrame> mainFrame, MainPresenter mainPresenter,
                       SettingsPresenter settingsPresenter) {
        this.mainFrame = mainFrame;
        this.mainPresenter = mainPresenter;
        this.settingsPresenter = settingsPresenter;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(0)
    public void launch() {
        SwingUtilities.invokeLater(() -> {
            FlatLafThemes.install(settingsPresenter.theme());
            mainPresenter.attach(mainFrame.getObject());
        });
    }
}
