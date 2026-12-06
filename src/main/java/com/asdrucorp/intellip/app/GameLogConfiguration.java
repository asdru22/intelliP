package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.gamelog.LogTailer;
import com.asdrucorp.intellip.gamelog.PollingLogTailer;
import com.asdrucorp.intellip.presenter.GameKeyboard;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Locale;

/** Wires the plain-Java game log model ({@code gamelog/}) and the game keyboard into Spring. */
@Configuration(proxyBeanMethods = false)
public class GameLogConfiguration {

    @Bean
    public LogTailer.Factory logTailers() {
        return PollingLogTailer::start;
    }

    /** Only Windows for now: other platforms get a port that reports itself unsupported. */
    @Bean
    public GameKeyboard gameKeyboard() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")
                ? new Win32GameKeyboard()
                : GameKeyboard.UNSUPPORTED;
    }
}
