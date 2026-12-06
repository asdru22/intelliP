package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.presenter.UiExecutor;
import org.springframework.stereotype.Component;

import javax.swing.SwingUtilities;

/** Runs presenter callbacks on the Swing event dispatch thread. */
@Component
public class SwingUiExecutor implements UiExecutor {

    @Override
    public void execute(Runnable task) {
        if (SwingUtilities.isEventDispatchThread()) {
            task.run();
        } else {
            SwingUtilities.invokeLater(task);
        }
    }
}
